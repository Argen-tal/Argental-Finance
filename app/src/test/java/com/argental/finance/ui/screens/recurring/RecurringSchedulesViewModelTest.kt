package com.argental.finance.ui.screens.recurring

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.AccountLedgerTotals
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.RecurringScheduleDraft
import com.argental.finance.data.repository.RecurringScheduleRepository
import com.argental.finance.data.repository.RecurringScheduleResult
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class RecurringSchedulesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: InMemoryRecurringVmStore
    private lateinit var recurringRepository: RecurringScheduleRepository
    private lateinit var accountRepository: AccountRepository
    private lateinit var categoryRepository: CategoryRepository

    private val bankId = "acc-bank"
    private val rentCatId = "cat-rent"
    private val todayDate = LocalDate.of(2026, 3, 15)

    @Before
    fun setup() {
        store = InMemoryRecurringVmStore(todayDate)
        store.accounts[bankId] = AccountEntity(
            id = bankId,
            name = "GTBank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 400_000_00L,
            currentBalanceMinorUnits = 400_000_00L,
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

        recurringRepository = RecurringScheduleRepository(
            transactionRunner = store,
            recurringScheduleDao = store.recurringScheduleDao,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            timeProvider = store.timeProvider
        )
        accountRepository = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = store.currencyStore,
            timeProvider = store.timeProvider
        )
        categoryRepository = CategoryRepository(
            transactionRunner = store,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            recurringScheduleDao = store.recurringScheduleDao,
            seedTracker = store.seedTracker
        )
    }

    private fun buildViewModel(): RecurringSchedulesViewModel {
        return RecurringSchedulesViewModel(
            recurringScheduleRepository = recurringRepository,
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            timeProvider = store.timeProvider,
            defaultDispatcher = mainDispatcherRule.dispatcher
        )
    }

    @Test
    fun `inactive schedule eligibility exposes permanent delete only with zero confirmed payments and supports reactivation`() =
        runTest {
            // Create two commitments: one never confirmed, one confirmed once
            val unusedSchedule = (
                recurringRepository.createSchedule(
                    RecurringScheduleDraft(
                        title = "Gym Membership",
                        flowType = FlowType.EXPENSE,
                        amountMinorUnits = 15_000_00L,
                        sourceAccountId = bankId,
                        categoryId = rentCatId,
                        frequency = RecurrenceFrequency.MONTHLY,
                        nextDueEpochDay = todayDate.minusDays(1).toEpochDay()
                    )
                ) as RecurringScheduleResult.Success
            ).value

            val paidSchedule = (
                recurringRepository.createSchedule(
                    RecurringScheduleDraft(
                        title = "Monthly Rent",
                        flowType = FlowType.EXPENSE,
                        amountMinorUnits = 100_000_00L,
                        sourceAccountId = bankId,
                        categoryId = rentCatId,
                        frequency = RecurrenceFrequency.MONTHLY,
                        nextDueEpochDay = todayDate.toEpochDay()
                    )
                ) as RecurringScheduleResult.Success
            ).value

            assertTrue(
                recurringRepository.confirmPayment(
                    scheduleId = paidSchedule.id,
                    expectedDueEpochDay = todayDate.toEpochDay(),
                    actualAmountMinorUnits = 100_000_00L,
                    actualPaymentEpochDay = todayDate.toEpochDay()
                ) is RecurringScheduleResult.Success
            )

            val viewModel = buildViewModel()
            val collectJob = backgroundScope.launch(mainDispatcherRule.dispatcher) {
                viewModel.uiState.collect {}
            }

            // While active, neither commitment is eligible for permanent deletion
            val activeUnusedItem = viewModel.uiState.value.findCommitment(unusedSchedule.id)!!
            assertFalse(activeUnusedItem.canDeletePermanently)
            viewModel.requestPermanentDelete(activeUnusedItem)
            assertEquals(RecurringDialogState.None, viewModel.uiState.value.dialogState)

            // Deactivate both commitments
            assertTrue(recurringRepository.deactivateSchedule(unusedSchedule.id) is RecurringScheduleResult.Success)
            assertTrue(recurringRepository.deactivateSchedule(paidSchedule.id) is RecurringScheduleResult.Success)

            val inactiveUnused = viewModel.uiState.value.findCommitment(unusedSchedule.id)!!
            val inactivePaid = viewModel.uiState.value.findCommitment(paidSchedule.id)!!
            assertEquals(RecurringScheduleStatus.INACTIVE, inactiveUnused.evaluation.effectiveStatus)
            assertEquals(RecurringScheduleStatus.INACTIVE, inactivePaid.evaluation.effectiveStatus)
            assertTrue(inactiveUnused.canDeletePermanently)
            assertFalse(inactivePaid.canDeletePermanently)

            // Attempting permanent delete on payment-backed schedule is rejected cleanly
            viewModel.requestPermanentDelete(inactivePaid)
            assertEquals(RecurringDialogState.None, viewModel.uiState.value.dialogState)
            assertTrue(viewModel.uiState.value.feedbackMessage!!.contains("cannot be permanently deleted"))

            // Reactivating payment-backed schedule uses ConfirmReactivate dialog and restores active status
            viewModel.requestReactivate(inactivePaid)
            val reactivateDialog = viewModel.uiState.value.dialogState as RecurringDialogState.ConfirmReactivate
            assertEquals(paidSchedule.id, reactivateDialog.scheduleId)
            viewModel.confirmReactivate()

            assertEquals(RecurringDialogState.None, viewModel.uiState.value.dialogState)
            val reactivatedPaid = viewModel.uiState.value.findCommitment(paidSchedule.id)!!
            assertEquals(RecurringScheduleStatus.ACTIVE, reactivatedPaid.evaluation.effectiveStatus)
            assertEquals(1, reactivatedPaid.confirmedPaymentsCount)
            assertEquals(300_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

            // Permanent delete on unused inactive schedule removes it and refreshes inactive list
            viewModel.requestPermanentDelete(inactiveUnused)
            val deleteDialog = viewModel.uiState.value.dialogState as RecurringDialogState.ConfirmPermanentDelete
            assertEquals(unusedSchedule.id, deleteDialog.scheduleId)
            viewModel.confirmPermanentDelete()

            assertEquals(RecurringDialogState.None, viewModel.uiState.value.dialogState)
            assertNull(viewModel.uiState.value.findCommitment(unusedSchedule.id))
            assertTrue(viewModel.uiState.value.inactiveCommitments.isEmpty())
            assertTrue(viewModel.uiState.value.feedbackMessage!!.contains("permanently deleted"))

            collectJob.cancel()
        }

    @Test
    fun `failed permanent deletion keeps confirmation dialog open with inline error`() = runTest {
        val schedule = (
            recurringRepository.createSchedule(
                RecurringScheduleDraft(
                    title = "Internet Plan",
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 15_000_00L,
                    sourceAccountId = bankId,
                    categoryId = rentCatId,
                    frequency = RecurrenceFrequency.MONTHLY,
                    nextDueEpochDay = todayDate.toEpochDay()
                )
            ) as RecurringScheduleResult.Success
        ).value
        assertTrue(recurringRepository.deactivateSchedule(schedule.id) is RecurringScheduleResult.Success)

        val viewModel = buildViewModel()
        val collectJob = backgroundScope.launch(mainDispatcherRule.dispatcher) {
            viewModel.uiState.collect {}
        }

        val item = viewModel.uiState.value.findCommitment(schedule.id)!!
        viewModel.requestPermanentDelete(item)
        assertTrue(viewModel.uiState.value.dialogState is RecurringDialogState.ConfirmPermanentDelete)

        // Simulate a concurrent confirmed payment inserted right before repository recheck
        store.transactions["tx-concurrent"] = TransactionEntity(
            id = "tx-concurrent",
            flowType = FlowType.EXPENSE,
            amountMinorUnits = 15_000_00L,
            sourceAccountId = bankId,
            categoryId = rentCatId,
            occurredDateEpochDay = todayDate.toEpochDay(),
            recurringScheduleId = schedule.id,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        viewModel.confirmPermanentDelete()

        val failedDialog =
            viewModel.uiState.value.dialogState as RecurringDialogState.ConfirmPermanentDelete
        assertFalse(failedDialog.isSubmitting)
        assertNotNull(failedDialog.errorMessage)
        assertNotNull(store.schedules[schedule.id])

        collectJob.cancel()
    }

    class MainDispatcherRule(
        val dispatcher: TestDispatcher = UnconfinedTestDispatcher()
    ) : TestWatcher() {
        override fun starting(description: Description) {
            Dispatchers.setMain(dispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }

    private class InMemoryRecurringVmStore(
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

        val currencyStore = object : PrimaryCurrencyStore {
            private val state = MutableStateFlow(SupportedCurrency.NGN)
            override val primaryCurrency: StateFlow<SupportedCurrency> = state.asStateFlow()
            override fun setPrimaryCurrency(currency: SupportedCurrency) {
                state.value = currency
            }
        }

        val seedTracker = object : CategorySeedTracker {
            override fun hasCompletedInitialSeed(): Boolean = true
            override fun markInitialSeedCompleted() = Unit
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
            override suspend fun updateBalance(accountId: String, newBalanceMinorUnits: Long, updatedAtEpochMillis: Long) = Unit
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
            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> = ledgerFlow
            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) {
                entries.forEach { ledgerEntries[it.id] = it }
            }
            override suspend fun deleteEntriesForTransaction(transactionId: String) = Unit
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
            override suspend fun countTransactionsForAccount(accountId: String): Int = 0
            override suspend fun countTransactionsForCategory(categoryId: String): Int = 0
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) = Unit
            override suspend fun updateTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun deleteTransactionById(transactionId: String) { transactions.remove(transactionId) }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) = Unit
        }

        val reconciliationDao = object : ReconciliationDao {
            override fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>> =
                MutableStateFlow(emptyList())
            override fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> =
                MutableStateFlow(emptyList())
            override suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity? = null
            override suspend fun getReconciliationByAdjustmentTransactionId(transactionId: String): ReconciliationRecordEntity? = null
            override suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity? = null
            override suspend fun getLatestActiveReconciliationForAccount(accountId: String): ReconciliationRecordEntity? = null
            override suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity) = Unit
            override suspend fun markReconciliationReversed(
                recordId: String,
                reversedAtEpochMillis: Long,
                reversalTransactionId: String
            ): Int = 0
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
