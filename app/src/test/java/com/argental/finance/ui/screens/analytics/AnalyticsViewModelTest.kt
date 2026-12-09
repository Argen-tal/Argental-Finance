package com.argental.finance.ui.screens.analytics

import com.argental.finance.core.money.Money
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
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.AnalyticsHorizon
import com.argental.finance.domain.accounting.LiquidRunwayResult
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var store: InMemoryAnalyticsStore

    private val dec5 = LocalDate.of(2026, 12, 5)
    private val dec5Millis = noonLocalMillis(dec5)
    private var currentMillis = dec5Millis
    private val controllableTime = object : TimeProvider {
        override fun currentTimeMillis(): Long = currentMillis
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        currentMillis = dec5Millis
        store = InMemoryAnalyticsStore()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildViewModel(defaultDispatcher: CoroutineDispatcher = testDispatcher): AnalyticsViewModel {
        val accountRepo = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = store.currencyStore,
            timeProvider = controllableTime
        )
        val categoryRepo = CategoryRepository(
            transactionRunner = store,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            recurringScheduleDao = store.recurringScheduleDao,
            seedTracker = object : CategorySeedTracker {
                override fun hasCompletedInitialSeed(): Boolean = true
                override fun markInitialSeedCompleted() = Unit
            }
        )
        val txRepo = TransactionRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            timeProvider = controllableTime
        )
        return AnalyticsViewModel(
            accountRepository = accountRepo,
            categoryRepository = categoryRepo,
            transactionRepository = txRepo,
            timeProvider = controllableTime,
            defaultDispatcher = defaultDispatcher
        )
    }

    @Test
    fun `initial state computes runway categories and trend while ui expand actions preserve summary identity`() =
        runTest(testDispatcher) {
            seedBaselineLedger()
            val viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }
            val initial = viewModel.uiState.first { !it.isLoading }
            val summary = initial.summary!!

            assertEquals(AnalyticsHorizon.SIX_MONTHS, initial.selectedHorizon)
            assertEquals(6, summary.monthlySeries.size)
            val runway = summary.runway as LiquidRunwayResult.Available
            assertEquals(Money(300_000_00L), runway.liquidCash)
            // Sep=20k, Oct=20k, Nov=20k -> avg=20k, 300k/20k = 15.0 months (150 tenths)
            assertEquals(Money(20_000_00L), runway.averageMonthlyConsumption)
            assertEquals(150L, runway.runwayMonthsTenths)

            // Toggling inline category expansion updates UI state without recalculating summary
            viewModel.toggleExpenseCategoryExpanded("cat-food")
            advanceUntilIdle()
            val afterExpand = viewModel.uiState.value
            assertTrue("cat-food" in afterExpand.expandedExpenseCategoryIds)
            assertSame(summary, afterExpand.summary)

            // Dismissing error when none is set keeps summary reference intact
            viewModel.dismissError()
            advanceUntilIdle()
            assertSame(summary, viewModel.uiState.value.summary)

            collectJob.cancel()
        }

    @Test
    fun `switching horizon and focused month recalculates scope cleanly and reacts to new transactions`() =
        runTest(testDispatcher) {
            seedBaselineLedger()
            val viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }
            viewModel.uiState.first { !it.isLoading }

            // Switch to 3M horizon and focus November 2026
            viewModel.selectHorizon(AnalyticsHorizon.THREE_MONTHS)
            viewModel.selectFocusedMonth(YearMonth.of(2026, 11))
            advanceUntilIdle()
            val focusedNov = viewModel.uiState.value
            assertEquals(AnalyticsHorizon.THREE_MONTHS, focusedNov.selectedHorizon)
            assertEquals(3, focusedNov.summary!!.monthlySeries.size)
            assertEquals(YearMonth.of(2026, 11), focusedNov.summary!!.focusedMonth)
            assertEquals(Money(20_000_00L), focusedNov.summary!!.scopePulse.consumption)

            // Switching to 12M clears focused month cleanly
            viewModel.selectHorizon(AnalyticsHorizon.TWELVE_MONTHS)
            advanceUntilIdle()
            val twelveM = viewModel.uiState.value
            assertEquals(12, twelveM.summary!!.monthlySeries.size)
            assertNull(twelveM.summary!!.focusedMonth)

            // Adding a Dec transaction updates reactive UI state without resetting horizon
            store.transactions["tx-dec-extra"] = TransactionEntity(
                id = "tx-dec-extra",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 5_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-groceries",
                occurredDateEpochDay = dec5.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                createdAtEpochMillis = 400L,
                updatedAtEpochMillis = 400L
            )
            store.emitAll()
            advanceUntilIdle()
            val afterInsert = viewModel.uiState.value
            assertEquals(Money(65_000_00L), afterInsert.summary!!.horizonPulse.consumption)
            assertEquals(AnalyticsHorizon.TWELVE_MONTHS, afterInsert.selectedHorizon)

            collectJob.cancel()
        }

    @Test
    fun `refreshTodayIfNeeded advances horizon and clears stale focused month across month rollover`() =
        runTest(testDispatcher) {
            seedBaselineLedger()
            val viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }
            viewModel.uiState.first { !it.isLoading }

            viewModel.selectHorizon(AnalyticsHorizon.THREE_MONTHS)
            viewModel.selectFocusedMonth(YearMonth.of(2026, 10))
            advanceUntilIdle()
            assertEquals(YearMonth.of(2026, 10), viewModel.uiState.value.summary!!.focusedMonth)
            assertEquals(YearMonth.of(2026, 12), viewModel.uiState.value.summary!!.currentYearMonth)

            // Advance wall clock into January 2027 and trigger resume refresh
            currentMillis = noonLocalMillis(LocalDate.of(2027, 1, 2))
            viewModel.refreshTodayIfNeeded()
            advanceUntilIdle()

            val updatedSummary = viewModel.uiState.value.summary!!
            assertEquals(YearMonth.of(2027, 1), updatedSummary.currentYearMonth)
            assertEquals(YearMonth.of(2027, 1), updatedSummary.monthlySeries.last().yearMonth)
            // October 2026 fell outside the new [Nov 2026..Jan 2027] 3M window and must be cleared
            assertNull(updatedSummary.focusedMonth)

            collectJob.cancel()
        }

    @Test
    fun `stream failure emits error state safely without crashing`() =
        runTest(testDispatcher) {
            store.failOnObserveTransactions = true
            val viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }
            val errorState = viewModel.uiState.first { !it.isLoading }
            assertFalse(errorState.isLoading)
            assertNull(errorState.summary)
            assertEquals("Simulated analytics read failure", errorState.errorMessage)
            collectJob.cancel()
        }

    private fun noonLocalMillis(date: LocalDate): Long =
        date.atStartOfDay(ZoneId.systemDefault())
            .plusHours(12)
            .toInstant()
            .toEpochMilli()

    private fun seedBaselineLedger() {
        store.accounts["acc-bank"] = AccountEntity(
            id = "acc-bank",
            name = "GTBank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 300_000_00L,
            currentBalanceMinorUnits = 300_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.categories["cat-salary"] = CategoryEntity(
            id = "cat-salary",
            name = "Salary",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null
        )
        store.categories["cat-food"] = CategoryEntity(
            id = "cat-food",
            name = "Food",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
        )
        store.categories["cat-groceries"] = CategoryEntity(
            id = "cat-groceries",
            name = "Groceries",
            parentCategoryId = "cat-food",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
        )
        store.transactions["tx-sep"] = TransactionEntity(
            id = "tx-sep",
            flowType = FlowType.EXPENSE,
            amountMinorUnits = 20_000_00L,
            sourceAccountId = "acc-bank",
            categoryId = "cat-groceries",
            occurredDateEpochDay = LocalDate.of(2026, 9, 10).toEpochDay(),
            origin = TransactionOrigin.STANDARD,
            createdAtEpochMillis = 200L,
            updatedAtEpochMillis = 200L
        )
        store.transactions["tx-oct"] = TransactionEntity(
            id = "tx-oct",
            flowType = FlowType.EXPENSE,
            amountMinorUnits = 20_000_00L,
            sourceAccountId = "acc-bank",
            categoryId = "cat-groceries",
            occurredDateEpochDay = LocalDate.of(2026, 10, 10).toEpochDay(),
            origin = TransactionOrigin.STANDARD,
            createdAtEpochMillis = 210L,
            updatedAtEpochMillis = 210L
        )
        store.transactions["tx-nov"] = TransactionEntity(
            id = "tx-nov",
            flowType = FlowType.EXPENSE,
            amountMinorUnits = 20_000_00L,
            sourceAccountId = "acc-bank",
            categoryId = "cat-groceries",
            occurredDateEpochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
            origin = TransactionOrigin.STANDARD,
            createdAtEpochMillis = 220L,
            updatedAtEpochMillis = 220L
        )
        store.emitAll()
    }

    private class InMemoryAnalyticsStore : TransactionRunner {
        var failOnObserveTransactions = false
        val accounts = linkedMapOf<String, AccountEntity>()
        val categories = linkedMapOf<String, CategoryEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())

        val currencyStore = object : PrimaryCurrencyStore {
            private val state = MutableStateFlow(SupportedCurrency.DEFAULT)
            override val primaryCurrency: StateFlow<SupportedCurrency> = state.asStateFlow()
            override fun setPrimaryCurrency(currency: SupportedCurrency) {
                state.value = currency
            }
        }

        fun emitAll() {
            accountsFlow.value = accounts.values.toList()
            categoriesFlow.value = categories.values.toList()
            transactionsFlow.value = transactions.values.toList()
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val result = block()
            emitAll()
            return result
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
            override suspend fun applyBalanceDelta(accountId: String, deltaMinorUnits: Long, updatedAtEpochMillis: Long) = Unit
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
            override suspend fun insertCategories(categories: List<CategoryEntity>) {
                categories.forEach { this@InMemoryAnalyticsStore.categories[it.id] = it }
            }
            override suspend fun updateCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) = Unit
            override suspend fun deleteCategoryById(categoryId: String) { categories.remove(categoryId) }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> =
                if (failOnObserveTransactions) {
                    flow { throw IllegalStateException("Simulated analytics read failure") }
                } else {
                    transactionsFlow
                }
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> =
                transactionsFlow.map { it.take(limit) }
            override fun observeTransactionsInDateRange(
                startEpochDay: Long,
                endEpochDay: Long
            ): Flow<List<TransactionEntity>> =
                transactionsFlow.map { list ->
                    list.filter { it.occurredDateEpochDay in startEpochDay..endEpochDay }
                }
            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> =
                transactionsFlow.map { list ->
                    list.filter { it.sourceAccountId == accountId || it.destinationAccountId == accountId }
                }
            override suspend fun getTransactionById(transactionId: String): TransactionEntity? =
                transactions[transactionId]
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> =
                transactions.values.filter { it.linkedGroupId == linkedGroupId }
            override suspend fun getAllTransactions(): List<TransactionEntity> = transactions.values.toList()
            override suspend fun getTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> =
                transactions.values.filter { it.occurredDateEpochDay in startEpochDay..endEpochDay }
            override suspend fun countTransactionsForAccount(accountId: String): Int = 0
            override suspend fun countTransactionsForCategory(categoryId: String): Int = 0
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int = 0
            override suspend fun insertTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
                transactions.forEach { this@InMemoryAnalyticsStore.transactions[it.id] = it }
            }
            override suspend fun updateTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun deleteTransactionById(transactionId: String) { transactions.remove(transactionId) }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) = Unit
        }

        val ledgerEntryDao = object : LedgerEntryDao {
            override suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity> = emptyList()
            override suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity> = emptyList()
            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> = MutableStateFlow(emptyList())
            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) = Unit
            override suspend fun deleteEntriesForTransaction(transactionId: String) = Unit
            override suspend fun getAccountLedgerTotals(accountId: String): AccountLedgerTotals =
                AccountLedgerTotals(0L, 0L)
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

        val recurringScheduleDao: RecurringScheduleDao = Proxy.newProxyInstance(
            RecurringScheduleDao::class.java.classLoader,
            arrayOf(RecurringScheduleDao::class.java)
        ) { _, method, _ ->
            if (method.name == "observeAllSchedules") {
                MutableStateFlow(emptyList<Any>())
            } else {
                null
            }
        } as RecurringScheduleDao
    }
}
