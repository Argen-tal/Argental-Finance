package com.argental.finance.data.repository

import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.accounting.RecurrenceScheduler
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class RecurringScheduleDraft(
    val title: String,
    val flowType: FlowType,
    val amountMinorUnits: Long,
    val sourceAccountId: String,
    val destinationAccountId: String? = null,
    val categoryId: String? = null,
    val frequency: RecurrenceFrequency,
    val nextDueEpochDay: Long,
    val note: String = ""
)

data class ConfirmedRecurringPayment(
    val transaction: TransactionEntity,
    val updatedSchedule: RecurringScheduleEntity
)

sealed interface RecurringScheduleError {
    val message: String

    data object BlankTitle : RecurringScheduleError {
        override val message: String = "Commitment name cannot be blank."
    }

    data object NonPositiveAmount : RecurringScheduleError {
        override val message: String = "Amount must be greater than zero."
    }

    data object UnsupportedFlowType : RecurringScheduleError {
        override val message: String =
            "Recurring commitments cannot use reconciliation adjustment flow."
    }

    data class ScheduleNotFound(val scheduleId: String) : RecurringScheduleError {
        override val message: String = "Recurring schedule not found."
    }

    data object SchedulePaused : RecurringScheduleError {
        override val message: String =
            "Paused commitments cannot be confirmed. Resume the schedule first."
    }

    data object ScheduleInactive : RecurringScheduleError {
        override val message: String =
            "Inactive commitments cannot be modified, resumed, or confirmed."
    }

    data object ScheduleNotPaused : RecurringScheduleError {
        override val message: String = "Only paused commitments can be resumed."
    }

    data object ScheduleNotInactive : RecurringScheduleError {
        override val message: String = "Only inactive commitments can be reactivated."
    }

    data object ScheduleMustBeInactiveToDelete : RecurringScheduleError {
        override val message: String =
            "Only inactive commitments can be permanently deleted. Deactivate the commitment first."
    }

    data class ScheduleHasConfirmedPayments(
        val scheduleTitle: String,
        val paymentCount: Int
    ) : RecurringScheduleError {
        override val message: String =
            "\"$scheduleTitle\" has $paymentCount confirmed payment(s) and cannot be permanently deleted. Historical payment records must be preserved."
    }

    data object OccurrenceAlreadyConfirmed : RecurringScheduleError {
        override val message: String =
            "This scheduled occurrence has already been confirmed and advanced."
    }

    data class ValidationError(override val message: String) : RecurringScheduleError

    data class AccountingFailure(val error: AccountingError) : RecurringScheduleError {
        override val message: String = error.message
    }
}

sealed interface RecurringScheduleResult<out T> {
    data class Success<T>(val value: T) : RecurringScheduleResult<T>
    data class Failure(val error: RecurringScheduleError) : RecurringScheduleResult<Nothing>
}

@Singleton
class RecurringScheduleRepository @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val recurringScheduleDao: RecurringScheduleDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val ledgerEntryDao: LedgerEntryDao,
    private val timeProvider: TimeProvider
) {

    fun observeAllSchedules(): Flow<List<RecurringScheduleEntity>> =
        recurringScheduleDao.observeAllSchedules()

    fun observeActiveSchedules(): Flow<List<RecurringScheduleEntity>> =
        recurringScheduleDao.observeActiveSchedules()

    fun observeConfirmedPayments(): Flow<List<TransactionEntity>> =
        transactionDao.observeAllTransactions().map { transactions ->
            transactions
                .filter {
                    it.recurringScheduleId != null ||
                        it.origin == TransactionOrigin.RECURRING_CONFIRMED
                }
                .sortedWith(
                    compareByDescending<TransactionEntity> { it.occurredDateEpochDay }
                        .thenByDescending { it.createdAtEpochMillis }
                )
        }

    suspend fun createSchedule(
        draft: RecurringScheduleDraft
    ): RecurringScheduleResult<RecurringScheduleEntity> {
        return executeAtomic {
            val validated = validateDraft(draft)
            val anchorDay = RecurrenceScheduler.anchorDayFromEpochDay(validated.nextDueEpochDay)
            val entity = RecurringScheduleEntity(
                id = UUID.randomUUID().toString(),
                title = validated.title,
                flowType = validated.flowType,
                amountMinorUnits = validated.amountMinorUnits,
                sourceAccountId = validated.sourceAccountId,
                destinationAccountId = validated.destinationAccountId,
                categoryId = validated.categoryId,
                frequency = validated.frequency,
                nextDueEpochDay = validated.nextDueEpochDay,
                lastConfirmedEpochDay = null,
                isActive = true,
                note = validated.note,
                anchorDayOfMonth = anchorDay,
                status = RecurringScheduleStatus.ACTIVE,
                lastConfirmedDueEpochDay = null
            )
            recurringScheduleDao.insertSchedule(entity)
            entity
        }
    }

    suspend fun updateSchedule(
        scheduleId: String,
        draft: RecurringScheduleDraft
    ): RecurringScheduleResult<RecurringScheduleEntity> {
        return executeAtomic {
            val existing = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))

            val existingStatus = RecurrenceScheduler.resolveEffectiveStatus(existing)
            if (existingStatus == RecurringScheduleStatus.INACTIVE) {
                abort(RecurringScheduleError.ScheduleInactive)
            }

            val validated = validateDraft(draft)
            val updatedAnchorDay = if (validated.nextDueEpochDay != existing.nextDueEpochDay) {
                RecurrenceScheduler.anchorDayFromEpochDay(validated.nextDueEpochDay)
            } else {
                existing.anchorDayOfMonth.coerceIn(1, 31)
            }

            // Editing a schedule updates future expectations only; historical confirmed transactions remain untouched.
            val updated = existing.copy(
                title = validated.title,
                flowType = validated.flowType,
                amountMinorUnits = validated.amountMinorUnits,
                sourceAccountId = validated.sourceAccountId,
                destinationAccountId = validated.destinationAccountId,
                categoryId = validated.categoryId,
                frequency = validated.frequency,
                nextDueEpochDay = validated.nextDueEpochDay,
                note = validated.note,
                anchorDayOfMonth = updatedAnchorDay,
                status = existingStatus,
                isActive = existingStatus == RecurringScheduleStatus.ACTIVE
            )
            recurringScheduleDao.updateSchedule(updated)
            updated
        }
    }

    suspend fun pauseSchedule(scheduleId: String): RecurringScheduleResult<RecurringScheduleEntity> {
        return executeAtomic {
            val existing = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))
            val currentStatus = RecurrenceScheduler.resolveEffectiveStatus(existing)
            if (currentStatus == RecurringScheduleStatus.INACTIVE) {
                abort(RecurringScheduleError.ScheduleInactive)
            }
            if (currentStatus == RecurringScheduleStatus.PAUSED) {
                return@executeAtomic existing
            }
            val updated = existing.copy(
                isActive = false,
                status = RecurringScheduleStatus.PAUSED
            )
            recurringScheduleDao.updateSchedule(updated)
            updated
        }
    }

    suspend fun resumeSchedule(scheduleId: String): RecurringScheduleResult<RecurringScheduleEntity> {
        return executeAtomic {
            val existing = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))
            val currentStatus = RecurrenceScheduler.resolveEffectiveStatus(existing)
            if (currentStatus == RecurringScheduleStatus.INACTIVE) {
                abort(RecurringScheduleError.ScheduleInactive)
            }
            if (currentStatus != RecurringScheduleStatus.PAUSED) {
                abort(RecurringScheduleError.ScheduleNotPaused)
            }
            val updated = existing.copy(
                isActive = true,
                status = RecurringScheduleStatus.ACTIVE
            )
            recurringScheduleDao.updateSchedule(updated)
            updated
        }
    }

    suspend fun deactivateSchedule(
        scheduleId: String
    ): RecurringScheduleResult<RecurringScheduleEntity> {
        return executeAtomic {
            val existing = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))
            val currentStatus = RecurrenceScheduler.resolveEffectiveStatus(existing)
            if (currentStatus == RecurringScheduleStatus.INACTIVE) {
                return@executeAtomic existing
            }
            // Deactivating preserves all historical confirmed transactions linked via recurringScheduleId.
            val updated = existing.copy(
                isActive = false,
                status = RecurringScheduleStatus.INACTIVE
            )
            recurringScheduleDao.updateSchedule(updated)
            updated
        }
    }

    suspend fun reactivateSchedule(
        scheduleId: String
    ): RecurringScheduleResult<RecurringScheduleEntity> {
        return executeAtomic {
            val existing = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))
            val currentStatus = RecurrenceScheduler.resolveEffectiveStatus(existing)
            if (currentStatus != RecurringScheduleStatus.INACTIVE) {
                abort(RecurringScheduleError.ScheduleNotInactive)
            }
            // Reactivation restores active status while preserving due dates, anchor day, and payment history.
            val updated = existing.copy(
                isActive = true,
                status = RecurringScheduleStatus.ACTIVE
            )
            recurringScheduleDao.updateSchedule(updated)
            updated
        }
    }

    suspend fun deleteInactiveSchedule(scheduleId: String): RecurringScheduleResult<Unit> {
        return executeAtomic {
            val existing = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))
            val currentStatus = RecurrenceScheduler.resolveEffectiveStatus(existing)
            if (currentStatus != RecurringScheduleStatus.INACTIVE) {
                abort(RecurringScheduleError.ScheduleMustBeInactiveToDelete)
            }
            val confirmedPaymentCount =
                transactionDao.countTransactionsForRecurringSchedule(scheduleId)
            if (confirmedPaymentCount > 0) {
                abort(
                    RecurringScheduleError.ScheduleHasConfirmedPayments(
                        scheduleTitle = existing.title,
                        paymentCount = confirmedPaymentCount
                    )
                )
            }
            recurringScheduleDao.deleteScheduleById(scheduleId)
        }
    }

    suspend fun confirmPayment(
        scheduleId: String,
        expectedDueEpochDay: Long,
        actualAmountMinorUnits: Long,
        actualPaymentEpochDay: Long,
        noteOverride: String? = null
    ): RecurringScheduleResult<ConfirmedRecurringPayment> {
        if (actualAmountMinorUnits <= 0L) {
            return RecurringScheduleResult.Failure(RecurringScheduleError.NonPositiveAmount)
        }

        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val schedule = recurringScheduleDao.getScheduleById(scheduleId)
                ?: abort(RecurringScheduleError.ScheduleNotFound(scheduleId))

            when (RecurrenceScheduler.resolveEffectiveStatus(schedule)) {
                RecurringScheduleStatus.PAUSED -> abort(RecurringScheduleError.SchedulePaused)
                RecurringScheduleStatus.INACTIVE -> abort(RecurringScheduleError.ScheduleInactive)
                RecurringScheduleStatus.ACTIVE -> Unit
            }

            if (schedule.nextDueEpochDay != expectedDueEpochDay ||
                schedule.lastConfirmedDueEpochDay == expectedDueEpochDay
            ) {
                abort(RecurringScheduleError.OccurrenceAlreadyConfirmed)
            }

            val sourceAccount = accountDao.getAccountById(schedule.sourceAccountId)
                ?: abort(
                    RecurringScheduleError.AccountingFailure(
                        AccountingError.AccountNotFound(schedule.sourceAccountId)
                    )
                )
            val destinationAccount = schedule.destinationAccountId?.let { destId ->
                accountDao.getAccountById(destId) ?: abort(
                    RecurringScheduleError.AccountingFailure(AccountingError.AccountNotFound(destId))
                )
            }
            val category = schedule.categoryId?.let { catId ->
                categoryDao.getCategoryById(catId) ?: abort(
                    RecurringScheduleError.AccountingFailure(AccountingError.CategoryNotFound(catId))
                )
            }

            val effectiveNote = (noteOverride ?: schedule.note)
                .trim()
                .ifBlank { schedule.title.trim() }

            val draft = TransactionDraft(
                flowType = schedule.flowType,
                amountMinorUnits = actualAmountMinorUnits,
                sourceAccountId = schedule.sourceAccountId,
                destinationAccountId = schedule.destinationAccountId,
                categoryId = schedule.categoryId,
                occurredDateEpochDay = actualPaymentEpochDay,
                note = effectiveNote,
                origin = TransactionOrigin.RECURRING_CONFIRMED,
                linkedGroupId = null,
                recurringScheduleId = schedule.id
            )

            val planned = when (
                val planResult = LedgerPostingPlanner.planSingleTransaction(
                    transactionId = UUID.randomUUID().toString(),
                    draft = draft,
                    sourceAccount = sourceAccount,
                    destinationAccount = destinationAccount,
                    category = category,
                    nowEpochMillis = now
                )
            ) {
                is AccountingResult.Success -> planResult.value
                is AccountingResult.Failure ->
                    abort(RecurringScheduleError.AccountingFailure(planResult.error))
            }

            transactionDao.insertTransaction(planned.transaction)
            ledgerEntryDao.insertEntries(planned.ledgerEntries)
            for ((accountId, delta) in planned.accountBalanceDeltas) {
                if (delta != 0L) {
                    accountDao.applyBalanceDelta(accountId, delta, now)
                }
            }

            val nextDue = RecurrenceScheduler.nextDueEpochDay(
                currentDueEpochDay = schedule.nextDueEpochDay,
                frequency = schedule.frequency,
                anchorDayOfMonth = schedule.anchorDayOfMonth
            )

            val updatedSchedule = schedule.copy(
                nextDueEpochDay = nextDue,
                lastConfirmedEpochDay = actualPaymentEpochDay,
                lastConfirmedDueEpochDay = expectedDueEpochDay,
                isActive = true,
                status = RecurringScheduleStatus.ACTIVE
            )
            recurringScheduleDao.updateSchedule(updatedSchedule)

            ConfirmedRecurringPayment(
                transaction = planned.transaction,
                updatedSchedule = updatedSchedule
            )
        }
    }

    private suspend fun validateDraft(draft: RecurringScheduleDraft): ValidatedDraft {
        val trimmedTitle = draft.title.trim()
        if (trimmedTitle.isEmpty()) {
            abort(RecurringScheduleError.BlankTitle)
        }
        if (draft.amountMinorUnits <= 0L) {
            abort(RecurringScheduleError.NonPositiveAmount)
        }
        if (draft.flowType == FlowType.RECONCILIATION_ADJUSTMENT) {
            abort(RecurringScheduleError.UnsupportedFlowType)
        }

        val sourceAccount = loadActiveAccount(draft.sourceAccountId)
        val destinationAccount = draft.destinationAccountId?.let { loadActiveAccount(it) }
        val category = draft.categoryId?.let { loadActiveCategory(it) }

        when (draft.flowType) {
            FlowType.EXPENSE -> {
                if (destinationAccount != null) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.UnexpectedDestinationAccount
                        )
                    )
                }
                if (sourceAccount.type == AccountType.DEBT_LIABILITY) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.InvalidAccountForFlowType(
                                "Expenses can be paid from Cash, Bank, Mobile Money, or Credit accounts."
                            )
                        )
                    )
                }
                val validCategory = category ?: abort(
                    RecurringScheduleError.AccountingFailure(AccountingError.CategoryRequired)
                )
                if (validCategory.flowType != FlowType.EXPENSE) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.CategoryFlowMismatch(
                                expectedFlowType = FlowType.EXPENSE,
                                actualFlowType = validCategory.flowType
                            )
                        )
                    )
                }
            }

            FlowType.INCOME -> {
                if (destinationAccount != null) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.UnexpectedDestinationAccount
                        )
                    )
                }
                if (!sourceAccount.type.isAsset) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.InvalidAccountForFlowType(
                                "Income must be received into an asset account (Cash, Bank, or Mobile Money)."
                            )
                        )
                    )
                }
                val validCategory = category ?: abort(
                    RecurringScheduleError.AccountingFailure(AccountingError.CategoryRequired)
                )
                if (validCategory.flowType != FlowType.INCOME) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.CategoryFlowMismatch(
                                expectedFlowType = FlowType.INCOME,
                                actualFlowType = validCategory.flowType
                            )
                        )
                    )
                }
            }

            FlowType.INTERNAL_TRANSFER -> {
                if (category != null) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.UnexpectedCategory
                        )
                    )
                }
                val dest = destinationAccount ?: abort(
                    RecurringScheduleError.AccountingFailure(
                        AccountingError.DestinationAccountRequired
                    )
                )
                if (sourceAccount.id == dest.id) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.SameTransferAccounts
                        )
                    )
                }
                if (!sourceAccount.type.isLiquidCash || !dest.type.isLiquidCash) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.InvalidAccountForFlowType(
                                "Internal transfers only move money between liquid accounts."
                            )
                        )
                    )
                }
            }

            FlowType.DEBT_PRINCIPAL_REPAYMENT -> {
                if (category != null) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.UnexpectedCategory
                        )
                    )
                }
                val liability = destinationAccount ?: abort(
                    RecurringScheduleError.AccountingFailure(
                        AccountingError.DestinationAccountRequired
                    )
                )
                if (sourceAccount.id == liability.id) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.SameTransferAccounts
                        )
                    )
                }
                if (!sourceAccount.type.isAsset) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.InvalidAccountForFlowType(
                                "Debt principal repayment must be paid from an asset account."
                            )
                        )
                    )
                }
                if (!liability.type.isLiability) {
                    abort(
                        RecurringScheduleError.AccountingFailure(
                            AccountingError.InvalidAccountForFlowType(
                                "Debt principal repayment destination must be a Credit or Debt/Liability account."
                            )
                        )
                    )
                }
            }

            FlowType.RECONCILIATION_ADJUSTMENT -> {
                abort(RecurringScheduleError.UnsupportedFlowType)
            }
        }

        return ValidatedDraft(
            title = trimmedTitle,
            flowType = draft.flowType,
            amountMinorUnits = draft.amountMinorUnits,
            sourceAccountId = sourceAccount.id,
            destinationAccountId = destinationAccount?.id,
            categoryId = category?.id,
            frequency = draft.frequency,
            nextDueEpochDay = draft.nextDueEpochDay,
            note = draft.note.trim()
        )
    }

    private suspend fun loadActiveAccount(accountId: String): AccountEntity {
        val account = accountDao.getAccountById(accountId)
            ?: abort(
                RecurringScheduleError.AccountingFailure(AccountingError.AccountNotFound(accountId))
            )
        if (account.isArchived) {
            abort(
                RecurringScheduleError.AccountingFailure(
                    AccountingError.ArchivedAccount(account.name)
                )
            )
        }
        return account
    }

    private suspend fun loadActiveCategory(categoryId: String): CategoryEntity {
        val category = categoryDao.getCategoryById(categoryId)
            ?: abort(
                RecurringScheduleError.AccountingFailure(
                    AccountingError.CategoryNotFound(categoryId)
                )
            )
        if (category.isArchived) {
            abort(
                RecurringScheduleError.AccountingFailure(
                    AccountingError.ArchivedCategory(category.name)
                )
            )
        }
        return category
    }

    private suspend inline fun <T> executeAtomic(
        crossinline block: suspend () -> T
    ): RecurringScheduleResult<T> {
        return try {
            RecurringScheduleResult.Success(transactionRunner.runInTransaction { block() })
        } catch (e: RecurringScheduleAbortException) {
            RecurringScheduleResult.Failure(e.error)
        }
    }

    private fun abort(error: RecurringScheduleError): Nothing {
        throw RecurringScheduleAbortException(error)
    }

    private data class ValidatedDraft(
        val title: String,
        val flowType: FlowType,
        val amountMinorUnits: Long,
        val sourceAccountId: String,
        val destinationAccountId: String?,
        val categoryId: String?,
        val frequency: RecurrenceFrequency,
        val nextDueEpochDay: Long,
        val note: String
    )

    private class RecurringScheduleAbortException(val error: RecurringScheduleError) :
        RuntimeException(error.message)
}
