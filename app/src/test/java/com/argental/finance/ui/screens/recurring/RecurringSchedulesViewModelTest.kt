package com.argental.finance.data.repository

import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.AccountLedgerTotals
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RecurringScheduleRepositoryTest {

    private lateinit var store: InMemoryRecurringStore
    private lateinit var repository: RecurringScheduleRepository

    private val bankId = "acc-bank"
    private val rentCatId = "cat-rent"

    private val jan31 = LocalDate.of(2026, 1, 31)
    private val feb28 = LocalDate.of(2026, 2, 28)
    private val mar31 = LocalDate.of(2026, 3, 31)

    @Before
    fun setup() {
        store = InMemoryRecurringStore(mar31)
        store.accounts[bankId] = AccountEntity(
            id = bankId,
            name = "GTBank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 500_000_00L,
            currentBalanceMinorUnits = 500_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.categories[rentCatId] = CategoryEntity(
            id = rentCatId,
            name = "Rent / Mortgage",
            parentCategoryId = "cat-parent-housing",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED
        )
        store.emitAll()

        repository = RecurringScheduleRepository(
            transactionRunner = store,
            recurringScheduleDao = store.recurringScheduleDao,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            timeProvider = store.timeProvider
        )
    }

    @Test
    fun `reactivating inactive schedule restores active status preserves due date and anchor and creates no transactions`() =
        runTest {
            val created = (
                repository.createSchedule(
                    RecurringScheduleDraft(
                        title = "Monthly Rent",
                        flowType = FlowType.EXPENSE,
                        amountMinorUnits = 110_000_00L,
                        sourceAccountId = bankId,
                        categoryId = rentCatId,
                        frequency = RecurrenceFrequency.MONTHLY,
                        nextDueEpochDay = jan31.toEpochDay(),
                        note = "Apartment rent"
                    )
                ) as RecurringScheduleResult.Success
            ).value
            assertEquals(31, created.anchorDayOfMonth)

            // Confirm Jan 31 occurrence -> advances cleanly to Feb 28 while preserving anchorDayOfMonth = 31
            val confirmed = (
                repository.confirmPayment(
                    scheduleId = created.id,
                    expectedDueEpochDay = jan31.toEpochDay(),
                    actualAmountMinorUnits = 110_000_00L,
                    actualPaymentEpochDay = jan31.toEpochDay()
                ) as RecurringScheduleResult.Success
            ).value
            assertEquals(feb28.toEpochDay(), confirmed.updatedSchedule.nextDueEpochDay)
            assertEquals(31, confirmed.updatedSchedule.anchorDayOfMonth)
            assertEquals(390_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

            // Deactivate, then reactivate
            val deactivated = (
                repository.deactivateSchedule(created.id) as RecurringScheduleResult.Success
            ).value
            assertEquals(RecurringScheduleStatus.INACTIVE, deactivated.status)
            assertFalse(deactivated.isActive)

            val txCountBeforeReactivation = store.transactions.size
            val ledgerCountBeforeReactivation = store.ledgerEntries.size
            val balanceBeforeReactivation = store.accounts.getValue(bankId).currentBalanceMinorUnits

            val reactivated = (
                repository.reactivateSchedule(created.id) as RecurringScheduleResult.Success
            ).value

            assertEquals(RecurringScheduleStatus.ACTIVE, reactivated.status)
            assertTrue(reactivated.isActive)
            assertEquals(created.id, reactivated.id)
            assertEquals(created.title, reactivated.title)
            assertEquals(created.amountMinorUnits, reactivated.amountMinorUnits)
            assertEquals(feb28.toEpochDay(), reactivated.nextDueEpochDay)
            assertEquals(31, reactivated.anchorDayOfMonth)
            assertEquals(jan31.toEpochDay(), reactivated.lastConfirmedEpochDay)
            assertEquals(jan31.toEpochDay(), reactivated.lastConfirmedDueEpochDay)

            // No transactions, ledger entries, or balance mutations created by reactivation
            assertEquals(txCountBeforeReactivation, store.transactions.size)
            assertEquals(ledgerCountBeforeReactivation, store.ledgerEntries.size)
            assertEquals(balanceBeforeReactivation, store.accounts.getValue(bankId).currentBalanceMinorUnits)

            // Confirming Feb 28 after reactivation still snaps back to Mar 31 (no date drift)
            val confirmedAfterReactivation = (
                repository.confirmPayment(
                    scheduleId = created.id,
                    expectedDueEpochDay = feb28.toEpochDay(),
                    actualAmountMinorUnits = 110_000_00L,
                    actualPaymentEpochDay = mar31.toEpochDay()
                ) as RecurringScheduleResult.Success
            ).value
            assertEquals(mar31.toEpochDay(), confirmedAfterReactivation.updatedSchedule.nextDueEpochDay)
            assertEquals(31, confirmedAfterReactivation.updatedSchedule.anchorDayOfMonth)
        }

    @Test
    fun `rejects reactivation when schedule is already active paused or missing`() = runTest {
        val activeSchedule = (
            repository.createSchedule(
                RecurringScheduleDraft(
                    title = "Internet",
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 15_000_00L,
                    sourceAccountId = bankId,
                    categoryId = rentCatId,
                    frequency = RecurrenceFrequency.MONTHLY,
                    nextDueEpochDay = feb28.toEpochDay()
                )
            ) as RecurringScheduleResult.Success
        ).value

        val reactivateActive = repository.reactivateSchedule(activeSchedule.id)
        assertEquals(
            RecurringScheduleError.ScheduleNotInactive,
            (reactivateActive as RecurringScheduleResult.Failure).error
        )

        assertTrue(repository.pauseSchedule(activeSchedule.id) is RecurringScheduleResult.Success)
        val reactivatePaused = repository.reactivateSchedule(activeSchedule.id)
        assertEquals(
            RecurringScheduleError.ScheduleNotInactive,
            (reactivatePaused as RecurringScheduleResult.Failure).error
        )

        val reactivateMissing = repository.reactivateSchedule("missing-id")
        assertTrue(
            (reactivateMissing as RecurringScheduleResult.Failure).error is RecurringScheduleError.ScheduleNotFound
        )
    }

    @Test
    fun `deletes inactive schedule with zero confirmed payments and leaves accounts and transactions untouched`() =
        runTest {
            val schedule = (
                repository.createSchedule(
                    RecurringScheduleDraft(
                        title = "Unused Commitment",
                        flowType = FlowType.EXPENSE,
                        amountMinorUnits = 20_000_00L,
                        sourceAccountId = bankId,
                        categoryId = rentCatId,
                        frequency = RecurrenceFrequency.MONTHLY,
                        nextDueEpochDay = mar31.toEpochDay()
                    )
                ) as RecurringScheduleResult.Success
            ).value

            assertTrue(repository.deactivateSchedule(schedule.id) is RecurringScheduleResult.Success)
            val deleteRes = repository.deleteInactiveSchedule(schedule.id)

            assertTrue(deleteRes is RecurringScheduleResult.Success)
            assertNull(store.schedules[schedule.id])
            assertTrue(repository.observeAllSchedules().first().isEmpty())
            assertEquals(500_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
            assertEquals(0, store.transactions.size)
            assertEquals(0, store.ledgerEntries.size)
        }

    @Test
    fun `rejects permanent deletion for active paused or payment-backed inactive schedules and preserves history`() =
        runTest {
            val schedule = (
                repository.createSchedule(
                    RecurringScheduleDraft(
                        title = "Electricity",
                        flowType = FlowType.EXPENSE,
                        amountMinorUnits = 22_000_00L,
                        sourceAccountId = bankId,
                        categoryId = rentCatId,
                        frequency = RecurrenceFrequency.MONTHLY,
                        nextDueEpochDay = feb28.toEpochDay()
                    )
                ) as RecurringScheduleResult.Success
            ).value

            // Active schedule cannot be deleted
            val deleteActive = repository.deleteInactiveSchedule(schedule.id)
            assertEquals(
                RecurringScheduleError.ScheduleMustBeInactiveToDelete,
                (deleteActive as RecurringScheduleResult.Failure).error
            )
            assertNotNull(store.schedules[schedule.id])

            // Paused schedule cannot be deleted
            assertTrue(repository.pauseSchedule(schedule.id) is RecurringScheduleResult.Success)
            val deletePaused = repository.deleteInactiveSchedule(schedule.id)
            assertEquals(
                RecurringScheduleError.ScheduleMustBeInactiveToDelete,
                (deletePaused as RecurringScheduleResult.Failure).error
            )
            assertNotNull(store.schedules[schedule.id])

            // Resume, confirm one payment, then deactivate -> still blocked from deletion
            assertTrue(repository.resumeSchedule(schedule.id) is RecurringScheduleResult.Success)
            val confirmed = (
                repository.confirmPayment(
                    scheduleId = schedule.id,
                    expectedDueEpochDay = feb28.toEpochDay(),
                    actualAmountMinorUnits = 22_000_00L,
                    actualPaymentEpochDay = feb28.toEpochDay()
                ) as RecurringScheduleResult.Success
            ).value
            assertEquals(TransactionOrigin.RECURRING_CONFIRMED, confirmed.transaction.origin)
            assertEquals(schedule.id, confirmed.transaction.recurringScheduleId)

            assertTrue(repository.deactivateSchedule(schedule.id) is RecurringScheduleResult.Success)
            val deleteWithHistory = repository.deleteInactiveSchedule(schedule.id)
            val err = (deleteWithHistory as RecurringScheduleResult.Failure).error
            assertTrue(err is RecurringScheduleError.ScheduleHasConfirmedPayments)
            assertEquals(1, (err as RecurringScheduleError.ScheduleHasConfirmedPayments).paymentCount)

            // Schedule, historical transaction, ledger entries, and account balance remain intact
            assertNotNull(store.schedules[schedule.id])
            assertEquals(RecurringScheduleStatus.INACTIVE, store.schedules.getValue(schedule.id).status)
            assertNotNull(store.transactions[confirmed.transaction.id])
            assertEquals(2, store.ledgerEntries.values.count { it.transactionId == confirmed.transaction.id })
            assertEquals(478_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
            val totals = store.ledgerEntryDao.getAccountLedgerTotals(bankId)
            assertEquals(
                478_000_00L,
                LedgerPostingPlanner.reconstructBalance(
                    accountType = AccountType.BANK,
                    openingBalanceMinorUnits = 500_000_00L,
                    totalDebitsMinorUnits = totals.totalDebitsMinorUnits,
                    totalCreditsMinorUnits = totals.totalCreditsMinorUnits
                )
            )
        }

    private class InMemoryRecurringStore(
        initialDate: LocalDate
    ) : TransactionRunner {
        val accounts = linkedMapOf<String, AccountEntity>()
        val categories = linkedMapOf<String, CategoryEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        val ledgerEntries = linkedMapOf<String, LedgerEntryEntity>()
        val schedules = linkedMapOf<String, RecurringScheduleEntity>()

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())
        private val ledgerFlow = MutableStateFlow<List<LedgerEntryEntity>>(emptyList())
        private val schedulesFlow = MutableStateFlow<List<RecurringScheduleEntity>>(emptyList())

        private var nowMillis = initialDate
            .atStartOfDay(ZoneId.systemDefault())
            .plusHours(12)
            .toInstant()
            .toEpochMilli()

        val timeProvider = object : TimeProvider {
            override fun currentTimeMillis(): Long {
                nowMillis += 10L
                return nowMillis
            }
        }

        fun emitAll() {
            accountsFlow.value = accounts.values.toList()
            categoriesFlow.value = categories.values.toList()
            transactionsFlow.value = transactions.values.toList()
            ledgerFlow.value = ledgerEntries.values.toList()
            schedulesFlow.value = schedules.values.toList()
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val snapAcc = LinkedHashMap(accounts)
            val snapCat = LinkedHashMap(categories)
            val snapTx = LinkedHashMap(transactions)
            val snapLed = LinkedHashMap(ledgerEntries)
            val snapSch = LinkedHashMap(schedules)
            return try {
                val res = block()
                emitAll()
                res
            } catch (t: Throwable) {
                accounts.clear(); accounts.putAll(snapAcc)
                categories.clear(); categories.putAll(snapCat)
                transactions.clear(); transactions.putAll(snapTx)
                ledgerEntries.clear(); ledgerEntries.putAll(snapLed)
                schedules.clear(); schedules.putAll(snapSch)
                emitAll()
                throw t
            }
        }

        val accountDao = object : AccountDao {
            override fun observeActiveAccounts(): Flow<List<AccountEntity>> =
                accountsFlow.map { list -> list.filter { !it.isArchived } }
            override fun observeAllAccounts(): Flow<List<AccountEntity>> = accountsFlow
            override fun observeAccountById(accountId: String): Flow<AccountEntity?> =
                accountsFlow.map { list -> list.firstOrNull { it.id == accountId } }
            override suspend fun getAccountById(accountId: String): AccountEntity? = accounts[accountId]
            override suspend fun getAllAccounts(): List<AccountEntity> = accounts.values.toList()
            override suspend fun insertAccount(account: AccountEntity) { accounts[account.id] = account }
            override suspend fun updateAccount(account: AccountEntity) { accounts[account.id] = account }
            override suspend fun updateBalance(accountId: String, newBalanceMinorUnits: Long, updatedAtEpochMillis: Long) {
                val cur = accounts.getValue(accountId)
                accounts[accountId] = cur.copy(currentBalanceMinorUnits = newBalanceMinorUnits, updatedAtEpochMillis = updatedAtEpochMillis)
            }
            override suspend fun applyBalanceDelta(accountId: String, deltaMinorUnits: Long, updatedAtEpochMillis: Long) {
                val cur = accounts.getValue(accountId)
                accounts[accountId] = cur.copy(
                    currentBalanceMinorUnits = java.lang.Math.addExact(cur.currentBalanceMinorUnits, deltaMinorUnits),
                    updatedAtEpochMillis = updatedAtEpochMillis
                )
            }
            override suspend fun updateReconciliationMetadata(
                accountId: String,
                reconciledAtEpochMillis: Long?,
                reconciledBalanceMinorUnits: Long?,
                updatedAtEpochMillis: Long
            ) = Unit
            override suspend fun setArchived(accountId: String, isArchived: Boolean, updatedAtEpochMillis: Long) = Unit
            override suspend fun deleteAccountById(accountId: String) { accounts.remove(accountId) }
        }

        val categoryDao = object : CategoryDao {
            override fun observeActiveCategories(): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { !it.isArchived } }
            override fun observeAllCategories(): Flow<List<CategoryEntity>> = categoriesFlow
            override fun observeByFlowType(flowType: FlowType): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { it.flowType == flowType && !it.isArchived } }
            override suspend fun getCategoryById(categoryId: String): CategoryEntity? = categories[categoryId]
            override suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity> =
                categories.values.filter { it.parentCategoryId == parentCategoryId }
            override suspend fun getCategoryCount(): Int = categories.size
            override suspend fun insertCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun insertCategories(categories: List<CategoryEntity>) = Unit
            override suspend fun updateCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) = Unit
            override suspend fun deleteCategoryById(categoryId: String) { categories.remove(categoryId) }
        }

        val ledgerEntryDao = object : LedgerEntryDao {
            override suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.transactionId == transactionId }.sortedBy { it.entryIndex }
            override suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.accountId == accountId }
            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> =
                ledgerFlow.map { list -> list.filter { it.accountId == accountId } }
            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) {
                entries.forEach { ledgerEntries[it.id] = it }
            }
            override suspend fun deleteEntriesForTransaction(transactionId: String) {
                val keys = ledgerEntries.values.filter { it.transactionId == transactionId }.map { it.id }
                keys.forEach { ledgerEntries.remove(it) }
            }
            override suspend fun getAccountLedgerTotals(accountId: String): AccountLedgerTotals {
                var debits = 0L
                var credits = 0L
                for (entry in ledgerEntries.values) {
                    if (entry.accountId != accountId) continue
                    when (entry.direction) {
                        LedgerDirection.DEBIT -> debits += entry.amountMinorUnits
                        LedgerDirection.CREDIT -> credits += entry.amountMinorUnits
                    }
                }
                return AccountLedgerTotals(debits, credits)
            }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> = transactionsFlow
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> = transactionsFlow
            override fun observeTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> = transactionsFlow
            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> = transactionsFlow
            override suspend fun getTransactionById(transactionId: String): TransactionEntity? = transactions[transactionId]
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> = emptyList()
            override suspend fun getAllTransactions(): List<TransactionEntity> = transactions.values.toList()
            override suspend fun getTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override suspend fun countTransactionsForAccount(accountId: String): Int =
                transactions.values.count { it.sourceAccountId == accountId || it.destinationAccountId == accountId }
            override suspend fun countTransactionsForCategory(categoryId: String): Int =
                transactions.values.count { it.categoryId == categoryId }
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) = Unit
            override suspend fun updateTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun deleteTransactionById(transactionId: String) { transactions.remove(transactionId) }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) = Unit
        }

        val recurringScheduleDao = object : RecurringScheduleDao {
            override fun observeActiveSchedules(): Flow<List<RecurringScheduleEntity>> =
                schedulesFlow.map { list -> list.filter { it.isActive } }
            override fun observeAllSchedules(): Flow<List<RecurringScheduleEntity>> = schedulesFlow
            override suspend fun getScheduleById(scheduleId: String): RecurringScheduleEntity? = schedules[scheduleId]
            override suspend fun getDueSchedulesUpTo(epochDay: Long): List<RecurringScheduleEntity> =
                schedules.values.filter { it.isActive && it.nextDueEpochDay <= epochDay }
            override suspend fun insertSchedule(schedule: RecurringScheduleEntity) { schedules[schedule.id] = schedule }
            override suspend fun updateSchedule(schedule: RecurringScheduleEntity) { schedules[schedule.id] = schedule }
            override suspend fun setActive(scheduleId: String, isActive: Boolean) {
                schedules[scheduleId]?.let { schedules[scheduleId] = it.copy(isActive = isActive) }
            }
            override suspend fun deleteScheduleById(scheduleId: String) { schedules.remove(scheduleId) }
        }
    }
}
