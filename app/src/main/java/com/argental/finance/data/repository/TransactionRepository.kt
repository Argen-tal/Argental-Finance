package com.argental.finance.data.repository

import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.accounting.AccountBalanceIntegrityReport
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.accounting.PlannedTransaction
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TransactionRepository @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val ledgerEntryDao: LedgerEntryDao,
    private val reconciliationDao: ReconciliationDao,
    private val timeProvider: TimeProvider
) {

    fun observeAllTransactions(): Flow<List<TransactionEntity>> =
        transactionDao.observeAllTransactions()

    fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> =
        transactionDao.observeLatestTransactions(limit)

    fun observeTransactionsInDateRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): Flow<List<TransactionEntity>> =
        transactionDao.observeTransactionsInDateRange(startEpochDay, endEpochDay)

    fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> =
        transactionDao.observeTransactionsForAccount(accountId)

    fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> =
        reconciliationDao.observeAllReconciliations()

    fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>> =
        reconciliationDao.observeReconciliationsForAccount(accountId)

    suspend fun getTransactionById(transactionId: String): TransactionEntity? =
        transactionDao.getTransactionById(transactionId)

    suspend fun recordTransaction(draft: TransactionDraft): AccountingResult<TransactionEntity> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val sourceAccount = accountDao.getAccountById(draft.sourceAccountId)
                ?: abort(AccountingError.AccountNotFound(draft.sourceAccountId))
            val destinationAccount = draft.destinationAccountId?.let { destId ->
                accountDao.getAccountById(destId) ?: abort(AccountingError.AccountNotFound(destId))
            }
            val category = draft.categoryId?.let { catId ->
                categoryDao.getCategoryById(catId) ?: abort(AccountingError.CategoryNotFound(catId))
            }

            val planned = unwrapOrAbort(
                LedgerPostingPlanner.planSingleTransaction(
                    transactionId = UUID.randomUUID().toString(),
                    draft = draft,
                    sourceAccount = sourceAccount,
                    destinationAccount = destinationAccount,
                    category = category,
                    nowEpochMillis = now
                )
            )
            persistPlannedTransaction(planned, now)
            planned.transaction
        }
    }

    suspend fun recordDebtPaymentWithInterest(
        draft: DebtPaymentDraft
    ): AccountingResult<List<TransactionEntity>> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val paymentAccount = accountDao.getAccountById(draft.paymentAccountId)
                ?: abort(AccountingError.AccountNotFound(draft.paymentAccountId))
            val liabilityAccount = accountDao.getAccountById(draft.liabilityAccountId)
                ?: abort(AccountingError.AccountNotFound(draft.liabilityAccountId))
            val interestCategory = draft.interestCategoryId?.let { catId ->
                categoryDao.getCategoryById(catId) ?: abort(AccountingError.CategoryNotFound(catId))
            }

            val plannedList = unwrapOrAbort(
                LedgerPostingPlanner.planDebtPaymentWithInterest(
                    principalTransactionId = UUID.randomUUID().toString(),
                    interestTransactionId = UUID.randomUUID().toString(),
                    linkedGroupId = UUID.randomUUID().toString(),
                    draft = draft,
                    paymentAccount = paymentAccount,
                    liabilityAccount = liabilityAccount,
                    interestCategory = interestCategory,
                    nowEpochMillis = now
                )
            )
            for (planned in plannedList) {
                persistPlannedTransaction(planned, now)
            }
            plannedList.map { it.transaction }
        }
    }

    suspend fun editTransaction(
        transactionId: String,
        updatedDraft: TransactionDraft
    ): AccountingResult<TransactionEntity> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val existing = transactionDao.getTransactionById(transactionId)
                ?: abort(AccountingError.TransactionNotFound(transactionId))

            if (existing.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                existing.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                abort(AccountingError.ImmutableReconciliationAdjustment)
            }

            val existingEntries = ledgerEntryDao.getEntriesForTransaction(transactionId)
            val referencedAccountIds = existingEntries.mapNotNull { it.accountId }.toSet()
            val accountsById = loadAccountsById(referencedAccountIds)
            val reversalDeltas = unwrapOrAbort(
                LedgerPostingPlanner.computeReversalDeltas(existingEntries, accountsById)
            )

            val newSourceAccount = accountDao.getAccountById(updatedDraft.sourceAccountId)
                ?: abort(AccountingError.AccountNotFound(updatedDraft.sourceAccountId))
            val newDestAccount = updatedDraft.destinationAccountId?.let { destId ->
                accountDao.getAccountById(destId) ?: abort(AccountingError.AccountNotFound(destId))
            }
            val newCategory = updatedDraft.categoryId?.let { catId ->
                categoryDao.getCategoryById(catId) ?: abort(AccountingError.CategoryNotFound(catId))
            }

            val preservedDraft = updatedDraft.copy(
                origin = existing.origin,
                linkedGroupId = existing.linkedGroupId,
                recurringScheduleId = existing.recurringScheduleId
            )
            val wasModifiedAfterImport = existing.importBatchId != null || existing.modifiedAfterImport
            val planned = unwrapOrAbort(
                LedgerPostingPlanner.planSingleTransaction(
                    transactionId = transactionId,
                    draft = preservedDraft,
                    sourceAccount = newSourceAccount,
                    destinationAccount = newDestAccount,
                    category = newCategory,
                    nowEpochMillis = now,
                    createdAtEpochMillis = existing.createdAtEpochMillis,
                    importBatchId = existing.importBatchId,
                    modifiedAfterImport = wasModifiedAfterImport,
                    externalReference = existing.externalReference
                )
            )

            for ((accountId, delta) in reversalDeltas) {
                if (delta != 0L) {
                    accountDao.applyBalanceDelta(accountId, delta, now)
                }
            }
            ledgerEntryDao.deleteEntriesForTransaction(transactionId)
            transactionDao.updateTransaction(planned.transaction)
            ledgerEntryDao.insertEntries(planned.ledgerEntries)
            for ((accountId, delta) in planned.accountBalanceDeltas) {
                if (delta != 0L) {
                    accountDao.applyBalanceDelta(accountId, delta, now)
                }
            }
            planned.transaction
        }
    }

    suspend fun editDebtPaymentSplit(
        linkedGroupId: String,
        updatedDraft: DebtPaymentDraft
    ): AccountingResult<List<TransactionEntity>> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val existingGroup = transactionDao.getTransactionsByLinkedGroupId(linkedGroupId)
            if (existingGroup.isEmpty()) {
                abort(AccountingError.TransactionNotFound(linkedGroupId))
            }
            if (existingGroup.any {
                    it.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                        it.flowType == FlowType.RECONCILIATION_ADJUSTMENT
                }
            ) {
                abort(AccountingError.ImmutableReconciliationAdjustment)
            }

            val existingPrincipal = existingGroup.firstOrNull {
                it.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
            } ?: abort(
                AccountingError.InvalidAccountForFlowType(
                    "Linked group does not contain a debt principal repayment."
                )
            )
            val existingInterest = existingGroup.firstOrNull { it.flowType == FlowType.EXPENSE }

            val allOldEntries = existingGroup.flatMap { tx ->
                ledgerEntryDao.getEntriesForTransaction(tx.id)
            }
            val oldAccountIds = allOldEntries.mapNotNull { it.accountId }.toSet()
            val oldAccountsById = loadAccountsById(oldAccountIds)
            val reversalDeltas = unwrapOrAbort(
                LedgerPostingPlanner.computeReversalDeltas(allOldEntries, oldAccountsById)
            )

            val newPaymentAccount = accountDao.getAccountById(updatedDraft.paymentAccountId)
                ?: abort(AccountingError.AccountNotFound(updatedDraft.paymentAccountId))
            val newLiabilityAccount = accountDao.getAccountById(updatedDraft.liabilityAccountId)
                ?: abort(AccountingError.AccountNotFound(updatedDraft.liabilityAccountId))

            val preservedDraft = updatedDraft.copy(
                origin = existingPrincipal.origin,
                recurringScheduleId = existingPrincipal.recurringScheduleId
            )
            val batchId = existingPrincipal.importBatchId ?: existingInterest?.importBatchId
            val preservedExtRef = existingPrincipal.externalReference ?: existingInterest?.externalReference
            val wasModifiedAfterImport = existingGroup.any {
                it.importBatchId != null || it.modifiedAfterImport
            }

            val rawPlannedList: List<PlannedTransaction> = if (preservedDraft.principalMinorUnits > 0L) {
                val interestCategory = if (preservedDraft.interestMinorUnits > 0L) {
                    val catId = preservedDraft.interestCategoryId
                        ?: abort(AccountingError.CategoryRequired)
                    categoryDao.getCategoryById(catId) ?: abort(AccountingError.CategoryNotFound(catId))
                } else {
                    null
                }

                unwrapOrAbort(
                    LedgerPostingPlanner.planDebtPaymentWithInterest(
                        principalTransactionId = existingPrincipal.id,
                        interestTransactionId = existingInterest?.id ?: UUID.randomUUID().toString(),
                        linkedGroupId = linkedGroupId,
                        draft = preservedDraft,
                        paymentAccount = newPaymentAccount,
                        liabilityAccount = newLiabilityAccount,
                        interestCategory = interestCategory,
                        nowEpochMillis = now
                    )
                )
            } else if (preservedDraft.interestMinorUnits > 0L) {
                if (newLiabilityAccount.isArchived) {
                    abort(AccountingError.ArchivedAccount(newLiabilityAccount.name))
                }
                if (!newLiabilityAccount.type.isLiability) {
                    abort(
                        AccountingError.InvalidAccountForFlowType(
                            "Debt payment destination must be a Credit or Debt/Liability account."
                        )
                    )
                }
                val catId = preservedDraft.interestCategoryId
                    ?: abort(AccountingError.CategoryRequired)
                val interestCategory = categoryDao.getCategoryById(catId)
                    ?: abort(AccountingError.CategoryNotFound(catId))

                val effectiveNote = preservedDraft.note.trim().ifBlank {
                    "Interest payment — ${newLiabilityAccount.name}"
                }
                val singleInterest = unwrapOrAbort(
                    LedgerPostingPlanner.planSingleTransaction(
                        transactionId = existingInterest?.id ?: UUID.randomUUID().toString(),
                        draft = TransactionDraft(
                            flowType = FlowType.EXPENSE,
                            amountMinorUnits = preservedDraft.interestMinorUnits,
                            sourceAccountId = newPaymentAccount.id,
                            destinationAccountId = null,
                            categoryId = interestCategory.id,
                            occurredDateEpochDay = preservedDraft.occurredDateEpochDay,
                            note = effectiveNote,
                            origin = preservedDraft.origin,
                            linkedGroupId = null,
                            recurringScheduleId = preservedDraft.recurringScheduleId
                        ),
                        sourceAccount = newPaymentAccount,
                        destinationAccount = null,
                        category = interestCategory,
                        nowEpochMillis = now,
                        createdAtEpochMillis = existingInterest?.createdAtEpochMillis ?: now
                    )
                )
                listOf(singleInterest)
            } else {
                abort(AccountingError.NonPositiveAmount)
            }

            val plannedList = rawPlannedList.map { planned ->
                if (batchId != null || wasModifiedAfterImport || preservedExtRef != null) {
                    planned.copy(
                        transaction = planned.transaction.copy(
                            importBatchId = batchId,
                            modifiedAfterImport = if (batchId != null || wasModifiedAfterImport) true else false,
                            externalReference = preservedExtRef
                        )
                    )
                } else {
                    planned
                }
            }

            for ((accountId, delta) in reversalDeltas) {
                if (delta != 0L) {
                    accountDao.applyBalanceDelta(accountId, delta, now)
                }
            }
            for (oldTx in existingGroup) {
                transactionDao.deleteTransactionById(oldTx.id)
            }
            for (planned in plannedList) {
                persistPlannedTransaction(planned, now)
            }
            plannedList.map { it.transaction }
        }
    }

    suspend fun deleteTransaction(transactionId: String): AccountingResult<Unit> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val target = transactionDao.getTransactionById(transactionId)
                ?: abort(AccountingError.TransactionNotFound(transactionId))

            if (target.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                target.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                abort(AccountingError.ImmutableReconciliationAdjustment)
            }

            val toDelete = target.linkedGroupId?.let { groupId ->
                transactionDao.getTransactionsByLinkedGroupId(groupId)
            } ?: listOf(target)

            if (toDelete.any {
                    it.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                        it.flowType == FlowType.RECONCILIATION_ADJUSTMENT
                }
            ) {
                abort(AccountingError.ImmutableReconciliationAdjustment)
            }

            for (tx in toDelete) {
                val entries = ledgerEntryDao.getEntriesForTransaction(tx.id)
                val accountIds = entries.mapNotNull { it.accountId }.toSet()
                val accountsById = loadAccountsById(accountIds)
                val reversalDeltas = unwrapOrAbort(
                    LedgerPostingPlanner.computeReversalDeltas(entries, accountsById)
                )
                for ((accountId, delta) in reversalDeltas) {
                    if (delta != 0L) {
                        accountDao.applyBalanceDelta(accountId, delta, now)
                    }
                }
                transactionDao.deleteTransactionById(tx.id)
            }
        }
    }

    suspend fun duplicateTransaction(
        sourceTransactionId: String,
        targetDateEpochDay: Long
    ): AccountingResult<TransactionEntity> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val source = transactionDao.getTransactionById(sourceTransactionId)
                ?: abort(AccountingError.TransactionNotFound(sourceTransactionId))

            if (source.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                source.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                abort(AccountingError.ImmutableReconciliationAdjustment)
            }

            val sourceAccount = accountDao.getAccountById(source.sourceAccountId)
                ?: abort(AccountingError.AccountNotFound(source.sourceAccountId))
            val destAccount = source.destinationAccountId?.let { destId ->
                accountDao.getAccountById(destId) ?: abort(AccountingError.AccountNotFound(destId))
            }
            val category = source.categoryId?.let { catId ->
                categoryDao.getCategoryById(catId) ?: abort(AccountingError.CategoryNotFound(catId))
            }

            val draft = TransactionDraft(
                flowType = source.flowType,
                amountMinorUnits = source.amountMinorUnits,
                sourceAccountId = source.sourceAccountId,
                destinationAccountId = source.destinationAccountId,
                categoryId = source.categoryId,
                occurredDateEpochDay = targetDateEpochDay,
                note = source.note,
                origin = TransactionOrigin.STANDARD,
                linkedGroupId = null,
                recurringScheduleId = null
            )

            val planned = unwrapOrAbort(
                LedgerPostingPlanner.planSingleTransaction(
                    transactionId = UUID.randomUUID().toString(),
                    draft = draft,
                    sourceAccount = sourceAccount,
                    destinationAccount = destAccount,
                    category = category,
                    nowEpochMillis = now
                )
            )
            persistPlannedTransaction(planned, now)
            planned.transaction
        }
    }

    suspend fun duplicateDebtPaymentSplit(
        linkedGroupId: String,
        targetDateEpochDay: Long
    ): AccountingResult<List<TransactionEntity>> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val existingGroup = transactionDao.getTransactionsByLinkedGroupId(linkedGroupId)
            if (existingGroup.isEmpty()) {
                abort(AccountingError.TransactionNotFound(linkedGroupId))
            }
            if (existingGroup.any {
                    it.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                        it.flowType == FlowType.RECONCILIATION_ADJUSTMENT
                }
            ) {
                abort(AccountingError.ImmutableReconciliationAdjustment)
            }

            val principalTx = existingGroup.firstOrNull {
                it.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
            } ?: abort(
                AccountingError.InvalidAccountForFlowType(
                    "Linked group does not contain a debt principal repayment."
                )
            )
            val interestTx = existingGroup.firstOrNull { it.flowType == FlowType.EXPENSE }

            val paymentAccount = accountDao.getAccountById(principalTx.sourceAccountId)
                ?: abort(AccountingError.AccountNotFound(principalTx.sourceAccountId))
            val liabilityId = principalTx.destinationAccountId
                ?: abort(AccountingError.DestinationAccountRequired)
            val liabilityAccount = accountDao.getAccountById(liabilityId)
                ?: abort(AccountingError.AccountNotFound(liabilityId))
            val interestCategory = interestTx?.categoryId?.let { catId ->
                categoryDao.getCategoryById(catId) ?: abort(AccountingError.CategoryNotFound(catId))
            }

            val draft = DebtPaymentDraft(
                principalMinorUnits = principalTx.amountMinorUnits,
                interestMinorUnits = interestTx?.amountMinorUnits ?: 0L,
                paymentAccountId = paymentAccount.id,
                liabilityAccountId = liabilityAccount.id,
                interestCategoryId = interestCategory?.id,
                occurredDateEpochDay = targetDateEpochDay,
                note = principalTx.note,
                origin = TransactionOrigin.STANDARD,
                recurringScheduleId = null
            )

            val plannedList = unwrapOrAbort(
                LedgerPostingPlanner.planDebtPaymentWithInterest(
                    principalTransactionId = UUID.randomUUID().toString(),
                    interestTransactionId = UUID.randomUUID().toString(),
                    linkedGroupId = UUID.randomUUID().toString(),
                    draft = draft,
                    paymentAccount = paymentAccount,
                    liabilityAccount = liabilityAccount,
                    interestCategory = interestCategory,
                    nowEpochMillis = now
                )
            )

            for (planned in plannedList) {
                persistPlannedTransaction(planned, now)
            }
            plannedList.map { it.transaction }
        }
    }

    suspend fun recordReconciliationAdjustment(
        accountId: String,
        actualBalanceMinorUnits: Long,
        occurredDateEpochDay: Long,
        reason: ReconciliationReason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
        note: String = "",
        expectedRecordedBalanceMinorUnits: Long? = null
    ): AccountingResult<ReconciliationRecordEntity> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val account = accountDao.getAccountById(accountId)
                ?: abort(AccountingError.AccountNotFound(accountId))

            val planned = unwrapOrAbort(
                LedgerPostingPlanner.planReconciliationAdjustment(
                    transactionId = UUID.randomUUID().toString(),
                    reconciliationRecordId = UUID.randomUUID().toString(),
                    account = account,
                    actualBalanceMinorUnits = actualBalanceMinorUnits,
                    occurredDateEpochDay = occurredDateEpochDay,
                    nowEpochMillis = now,
                    reason = reason,
                    note = note,
                    expectedRecordedBalanceMinorUnits = expectedRecordedBalanceMinorUnits
                )
            )

            planned.adjustment?.let { adjustment ->
                persistPlannedTransaction(adjustment, now)
            }
            reconciliationDao.insertReconciliationRecord(planned.record)
            accountDao.updateReconciliationMetadata(
                accountId = account.id,
                reconciledAtEpochMillis = now,
                reconciledBalanceMinorUnits = actualBalanceMinorUnits,
                updatedAtEpochMillis = now
            )
            planned.record
        }
    }

    suspend fun reverseReconciliationAdjustment(
        reconciliationRecordId: String,
        reversalDateEpochDay: Long = LedgerPostingPlanner.epochDayFromMillis(
            timeProvider.currentTimeMillis()
        ),
        note: String = ""
    ): AccountingResult<ReconciliationRecordEntity> {
        return executeAtomic {
            val now = timeProvider.currentTimeMillis()
            val record = reconciliationDao.getReconciliationById(reconciliationRecordId)
                ?: abort(AccountingError.ReconciliationNotFound(reconciliationRecordId))

            if (record.status == ReconciliationStatus.REVERSED || record.reversalTransactionId != null) {
                abort(AccountingError.ReconciliationAlreadyReversed)
            }
            val adjustmentTxId = record.adjustmentTransactionId
                ?: abort(AccountingError.NoAdjustmentToReverse)

            val adjustmentTx = transactionDao.getTransactionById(adjustmentTxId)
                ?: abort(AccountingError.TransactionNotFound(adjustmentTxId))
            val account = accountDao.getAccountById(record.accountId)
                ?: abort(AccountingError.AccountNotFound(record.accountId))
            val adjustmentEntries = ledgerEntryDao.getEntriesForTransaction(adjustmentTxId)

            val plannedReversal = unwrapOrAbort(
                LedgerPostingPlanner.planReconciliationReversal(
                    reversalTransactionId = UUID.randomUUID().toString(),
                    record = record,
                    adjustmentTransaction = adjustmentTx,
                    adjustmentEntries = adjustmentEntries,
                    account = account,
                    reversalDateEpochDay = reversalDateEpochDay,
                    nowEpochMillis = now,
                    note = note
                )
            )

            // Persist reversing transaction + ledger entries first so FK reversalTransactionId resolves cleanly.
            persistPlannedTransaction(plannedReversal, now)
            val updatedRows = reconciliationDao.markReconciliationReversed(
                recordId = record.id,
                reversedAtEpochMillis = now,
                reversalTransactionId = plannedReversal.transaction.id
            )
            if (updatedRows != 1) {
                abort(AccountingError.ReconciliationAlreadyReversed)
            }

            val latestActive = reconciliationDao.getLatestActiveReconciliationForAccount(account.id)
            accountDao.updateReconciliationMetadata(
                accountId = account.id,
                reconciledAtEpochMillis = latestActive?.reconciledAtEpochMillis,
                reconciledBalanceMinorUnits = latestActive?.actualBalanceMinorUnits,
                updatedAtEpochMillis = now
            )

            reconciliationDao.getReconciliationById(record.id)
                ?: abort(AccountingError.ReconciliationNotFound(record.id))
        }
    }

    suspend fun verifyAccountBalanceIntegrity(
        accountId: String
    ): AccountingResult<AccountBalanceIntegrityReport> {
        val account = accountDao.getAccountById(accountId)
            ?: return AccountingResult.Failure(AccountingError.AccountNotFound(accountId))
        return AccountingResult.Success(buildIntegrityReport(account))
    }

    suspend fun verifyAllAccountsIntegrity(): List<AccountBalanceIntegrityReport> {
        return accountDao.getAllAccounts().map { account ->
            buildIntegrityReport(account)
        }
    }

    private suspend fun buildIntegrityReport(account: AccountEntity): AccountBalanceIntegrityReport {
        val totals = ledgerEntryDao.getAccountLedgerTotals(account.id)
        val reconstructed = LedgerPostingPlanner.reconstructBalance(
            accountType = account.type,
            openingBalanceMinorUnits = account.openingBalanceMinorUnits,
            totalDebitsMinorUnits = totals.totalDebitsMinorUnits,
            totalCreditsMinorUnits = totals.totalCreditsMinorUnits
        )
        val discrepancy = java.lang.Math.subtractExact(account.currentBalanceMinorUnits, reconstructed)
        return AccountBalanceIntegrityReport(
            accountId = account.id,
            accountName = account.name,
            cachedBalanceMinorUnits = account.currentBalanceMinorUnits,
            reconstructedBalanceMinorUnits = reconstructed,
            discrepancyMinorUnits = discrepancy,
            isConsistent = discrepancy == 0L
        )
    }

    private suspend fun persistPlannedTransaction(
        planned: PlannedTransaction,
        nowEpochMillis: Long
    ) {
        transactionDao.insertTransaction(planned.transaction)
        ledgerEntryDao.insertEntries(planned.ledgerEntries)
        for ((accountId, delta) in planned.accountBalanceDeltas) {
            if (delta != 0L) {
                accountDao.applyBalanceDelta(accountId, delta, nowEpochMillis)
            }
        }
    }

    private suspend fun loadAccountsById(accountIds: Set<String>): Map<String, AccountEntity> {
        val result = linkedMapOf<String, AccountEntity>()
        for (id in accountIds) {
            val account = accountDao.getAccountById(id) ?: abort(AccountingError.AccountNotFound(id))
            result[id] = account
        }
        return result
    }

    private suspend inline fun <T> executeAtomic(
        crossinline block: suspend () -> T
    ): AccountingResult<T> {
        return try {
            val value = transactionRunner.runInTransaction { block() }
            AccountingResult.Success(value)
        } catch (e: AccountingAbortException) {
            AccountingResult.Failure(e.error)
        }
    }

    private fun <T> unwrapOrAbort(result: AccountingResult<T>): T {
        return when (result) {
            is AccountingResult.Success -> result.value
            is AccountingResult.Failure -> abort(result.error)
        }
    }

    private fun abort(error: AccountingError): Nothing {
        throw AccountingAbortException(error)
    }

    private class AccountingAbortException(val error: AccountingError) :
        RuntimeException(error.message)
}
