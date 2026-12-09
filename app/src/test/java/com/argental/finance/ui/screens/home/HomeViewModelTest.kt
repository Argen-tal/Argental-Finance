package com.argental.finance.ui.screens.home

import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.AccountLedgerTotals
import com.argental.finance.data.local.dao.BudgetProfileDao
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.BudgetProfileEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.BudgetProfileRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.FinancialCyclePreferencesStore
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.RecurringScheduleRepository
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.SafeDailySpendResult
import com.argental.finance.domain.accounting.SafeDailySpendUnavailableReason
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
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
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var store: InMemoryHomeStore
    private lateinit var cyclePrefsStore: FinancialCyclePreferencesStore
    private lateinit var viewModel: HomeViewModel

    private val dec4 = LocalDate.of(2026, 12, 4)
    private val dec4Millis = dec4.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 43_200_000L
    private val fixedTime = object : TimeProvider {
        override fun currentTimeMillis(): Long = dec4Millis
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        store = InMemoryHomeStore()
        cyclePrefsStore = FinancialCyclePreferencesStore()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildViewModel(defaultDispatcher: CoroutineDispatcher = testDispatcher): HomeViewModel {
        val accountRepo = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = store.currencyStore,
            timeProvider = fixedTime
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
            timeProvider = fixedTime
        )
        val budgetRepo = BudgetProfileRepository(
            transactionRunner = store,
            budgetProfileDao = store.budgetProfileDao,
            timeProvider = fixedTime
        )
        val recurringRepo = RecurringScheduleRepository(
            transactionRunner = store,
            recurringScheduleDao = store.recurringScheduleDao,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            timeProvider = fixedTime
        )
        return HomeViewModel(
            accountRepository = accountRepo,
            categoryRepository = categoryRepo,
            transactionRepository = txRepo,
            budgetProfileRepository = budgetRepo,
            recurringScheduleRepository = recurringRepo,
            financialCyclePreferencesStore = cyclePrefsStore,
            timeProvider = fixedTime,
            defaultDispatcher = defaultDispatcher
        )
    }

    @Test
    fun `fresh install without accounts or budget prompts onboarding while existing user goes straight to home`() =
        runTest(testDispatcher) {
            val freshVm = buildViewModel(StandardTestDispatcher(testScheduler))
            val freshJob = launch(testDispatcher) { freshVm.uiState.collect {} }
            val freshState = freshVm.uiState.first { !it.isLoading }
            assertTrue(freshState.shouldLaunchFirstTimeOnboarding)
            assertTrue(freshState.safeDailySpend is SafeDailySpendResult.Unavailable)
            assertEquals(
                SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE,
                (freshState.safeDailySpend as SafeDailySpendResult.Unavailable).reason
            )
            freshJob.cancel()

            // Existing user with an account but no budget profile must NOT be forced through onboarding
            store.accounts["acc-1"] = AccountEntity(
                id = "acc-1",
                name = "GTBank",
                type = AccountType.BANK,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 100_000_00L,
                currentBalanceMinorUnits = 100_000_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )
            store.emitAll()

            val existingVm = buildViewModel(StandardTestDispatcher(testScheduler))
            val existingJob = launch(testDispatcher) { existingVm.uiState.collect {} }
            val existingState = existingVm.uiState.first { !it.isLoading }
            assertFalse(existingState.shouldLaunchFirstTimeOnboarding)
            assertTrue(existingState.hasActiveAccounts)
            existingJob.cancel()
        }

    @Test
    fun `safe daily spend calculates accurately and stays independent of month selector`() =
        runTest(testDispatcher) {
            store.accounts["acc-bank"] = AccountEntity(
                id = "acc-bank",
                name = "GTBank",
                type = AccountType.BANK,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 200_000_00L,
                currentBalanceMinorUnits = 200_000_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )
            store.accounts["acc-sav"] = AccountEntity(
                id = "acc-sav",
                name = "Savings",
                type = AccountType.CASH,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 50_000_00L,
                currentBalanceMinorUnits = 50_000_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )
            store.categories["cat-fixed"] = CategoryEntity(
                id = "cat-fixed",
                name = "Rent",
                parentCategoryId = "cat-housing",
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.FIXED_COMMITTED
            )
            store.categories["cat-food"] = CategoryEntity(
                id = "cat-food",
                name = "Groceries",
                parentCategoryId = "cat-food-parent",
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
            )
            // December 2026 has 31 days; Dec 4 has 28 days remaining (Dec 4..Dec 31)
            // Variable pool: 310k - 100k fixed - 50k savings = 160k -> 160k / 28 = 5,714.28/day
            store.budgetProfiles["2026-12"] = BudgetProfileEntity(
                yearMonth = "2026-12",
                expectedMonthlyIncomeMinorUnits = 310_000_00L,
                committedFixedBillsMinorUnits = 100_000_00L,
                monthlySavingsTargetMinorUnits = 50_000_00L,
                updatedAtEpochMillis = 200L
            )
            // Fixed expense of 30k + Savings transfer of 20k today -> neither shrinks the 160k variable pool
            store.transactions["tx-fixed"] = TransactionEntity(
                id = "tx-fixed",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 30_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-fixed",
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                createdAtEpochMillis = 300L,
                updatedAtEpochMillis = 300L
            )
            store.transactions["tx-xfer"] = TransactionEntity(
                id = "tx-xfer",
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 20_000_00L,
                sourceAccountId = "acc-bank",
                destinationAccountId = "acc-sav",
                categoryId = null,
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                createdAtEpochMillis = 310L,
                updatedAtEpochMillis = 310L
            )
            // Variable spend of 1,000 today -> safe left today drops by 1,000
            store.transactions["tx-var"] = TransactionEntity(
                id = "tx-var",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 1_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-food",
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                createdAtEpochMillis = 320L,
                updatedAtEpochMillis = 320L
            )
            store.emitAll()

            viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }

            val decState = viewModel.uiState.first { !it.isLoading }
            val calc = decState.safeDailySpend as SafeDailySpendResult.Calculated
            val expectedStartToday = 160_000_00L / 28L
            assertEquals(expectedStartToday, calc.startOfTodayDailyAllowance.minorUnits)
            assertEquals(expectedStartToday - 1_000_00L, calc.safeToSpendToday.minorUnits)
            assertEquals(30_000_00L, calc.actualFixedExpenses.minorUnits)
            assertEquals(70_000_00L, calc.unpaidFixedReserved.minorUnits)

            // Browsing previous month changes Monthly KPIs to November while Safe Daily Spend stays anchored on Today
            viewModel.selectPreviousMonth()
            val novState = viewModel.uiState.first { it.selectedYearMonth == YearMonth.of(2026, 11) }
            assertEquals(0L, novState.monthlyPulse.consumption.minorUnits)
            val novSafe = novState.safeDailySpend as SafeDailySpendResult.Calculated
            assertEquals(expectedStartToday - 1_000_00L, novSafe.safeToSpendToday.minorUnits)

            collectJob.cancel()
        }

    @Test
    fun `commitments overview surfaces overdue and due today obligations without changing balances`() =
        runTest(testDispatcher) {
            store.accounts["acc-bank"] = AccountEntity(
                id = "acc-bank",
                name = "GTBank",
                type = AccountType.BANK,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 100_000_00L,
                currentBalanceMinorUnits = 100_000_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )
            store.schedules["sch-ovr"] = RecurringScheduleEntity(
                id = "sch-ovr",
                title = "Electricity",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 15_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-elec",
                frequency = RecurrenceFrequency.MONTHLY,
                nextDueEpochDay = dec4.minusDays(2).toEpochDay(),
                isActive = true,
                anchorDayOfMonth = 2,
                status = RecurringScheduleStatus.ACTIVE
            )
            store.schedules["sch-due"] = RecurringScheduleEntity(
                id = "sch-due",
                title = "Internet",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 12_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-net",
                frequency = RecurrenceFrequency.MONTHLY,
                nextDueEpochDay = dec4.toEpochDay(),
                isActive = true,
                anchorDayOfMonth = 4,
                status = RecurringScheduleStatus.ACTIVE
            )
            store.schedules["sch-paused"] = RecurringScheduleEntity(
                id = "sch-paused",
                title = "Gym",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 8_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-gym",
                frequency = RecurrenceFrequency.MONTHLY,
                nextDueEpochDay = dec4.minusDays(5).toEpochDay(),
                isActive = false,
                anchorDayOfMonth = 29,
                status = RecurringScheduleStatus.PAUSED
            )
            store.emitAll()

            viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }

            val state = viewModel.uiState.first { !it.isLoading }
            assertEquals(1, state.commitmentsOverview.overdueCount)
            assertEquals(1, state.commitmentsOverview.dueTodayCount)
            assertEquals(1, state.commitmentsOverview.pausedCount)
            assertEquals(2, state.commitmentsOverview.dueItemsPreview.size)
            assertEquals("Electricity", state.commitmentsOverview.dueItemsPreview[0].title)
            assertEquals("Internet", state.commitmentsOverview.dueItemsPreview[1].title)
            assertEquals(Money(100_000_00L), state.positionSummary.liquidCash)
            assertEquals(Money.ZERO, state.monthlyPulse.consumption)

            collectJob.cancel()
        }

    @Test
    fun `monthly pulse position summary and latest five preserve outputs and avoid unnecessary rebuilds on ui actions`() =
        runTest(testDispatcher) {
            store.accounts["acc-bank"] = AccountEntity(
                id = "acc-bank",
                name = "GTBank",
                type = AccountType.BANK,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 200_000_00L,
                currentBalanceMinorUnits = 200_000_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )
            store.accounts["acc-cash"] = AccountEntity(
                id = "acc-cash",
                name = "Cash",
                type = AccountType.CASH,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 50_000_00L,
                currentBalanceMinorUnits = 50_000_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )
            store.accounts["acc-loan"] = AccountEntity(
                id = "acc-loan",
                name = "Auto Loan",
                type = AccountType.DEBT_LIABILITY,
                currencyCode = "NGN",
                openingBalanceMinorUnits = 80_000_00L,
                currentBalanceMinorUnits = 80_000_00L,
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
                name = "Groceries",
                parentCategoryId = null,
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
            )
            store.categories["cat-interest"] = CategoryEntity(
                id = "cat-interest",
                name = "Loan Interest",
                parentCategoryId = null,
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.FIXED_COMMITTED
            )

            store.transactions["tx-inc"] = TransactionEntity(
                id = "tx-inc",
                flowType = FlowType.INCOME,
                amountMinorUnits = 50_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-salary",
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                createdAtEpochMillis = 200L,
                updatedAtEpochMillis = 200L
            )
            store.transactions["tx-exp"] = TransactionEntity(
                id = "tx-exp",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 3_000_00L,
                sourceAccountId = "acc-cash",
                categoryId = "cat-food",
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                createdAtEpochMillis = 210L,
                updatedAtEpochMillis = 210L
            )
            store.transactions["tx-debt-p"] = TransactionEntity(
                id = "tx-debt-p",
                flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                amountMinorUnits = 10_000_00L,
                sourceAccountId = "acc-bank",
                destinationAccountId = "acc-loan",
                categoryId = null,
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                linkedGroupId = "grp-1",
                createdAtEpochMillis = 220L,
                updatedAtEpochMillis = 220L
            )
            store.transactions["tx-debt-i"] = TransactionEntity(
                id = "tx-debt-i",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 2_000_00L,
                sourceAccountId = "acc-bank",
                categoryId = "cat-interest",
                occurredDateEpochDay = dec4.toEpochDay(),
                origin = TransactionOrigin.STANDARD,
                linkedGroupId = "grp-1",
                createdAtEpochMillis = 220L,
                updatedAtEpochMillis = 220L
            )
            store.emitAll()

            viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }

            val decState = viewModel.uiState.first { !it.isLoading }
            assertEquals(Money(250_000_00L), decState.positionSummary.totalAssets)
            assertEquals(Money(80_000_00L), decState.positionSummary.totalLiabilities)
            assertEquals(Money(170_000_00L), decState.positionSummary.netWorth)
            assertEquals(Money(50_000_00L), decState.monthlyPulse.income)
            // Consumption counts 3,000 groceries + 2,000 loan interest = 5,000 (10,000 principal excluded)
            assertEquals(Money(5_000_00L), decState.monthlyPulse.consumption)
            assertEquals(Money(45_000_00L), decState.monthlyPulse.netSavings)
            assertEquals(3, decState.latestTransactions.size)

            val splitItem = decState.latestTransactions.first { it.isCombinedDebtSplit }
            assertEquals(Money(12_000_00L), splitItem.totalAmount)
            assertEquals(Money(10_000_00L), splitItem.principalAmount)
            assertEquals(Money(2_000_00L), splitItem.interestAmount)

            val initialLatest = decState.latestTransactions
            val initialSafeDailySpend = decState.safeDailySpend

            // Changing month updates monthlyPulse without rebuilding latestTransactions or safeDailySpend
            viewModel.selectPreviousMonth()
            val novState = viewModel.uiState.first { it.selectedYearMonth == YearMonth.of(2026, 11) }
            assertEquals(0, novState.monthlyPulse.transactionCountInMonth)
            assertSame(initialLatest, novState.latestTransactions)
            assertSame(initialSafeDailySpend, novState.safeDailySpend)

            // Returning to current month and calling dismissError preserves exact outputs
            viewModel.resetToCurrentMonth()
            viewModel.dismissError()
            advanceUntilIdle()
            val restored = viewModel.uiState.value
            assertEquals(YearMonth.of(2026, 12), restored.selectedYearMonth)
            assertEquals(Money(5_000_00L), restored.monthlyPulse.consumption)
            assertNull(restored.errorMessage)
            assertSame(initialLatest, restored.latestTransactions)

            collectJob.cancel()
        }

    @Test
    fun `stream failure emits error state safely without crashing`() =
        runTest(testDispatcher) {
            store.failOnObserveTransactions = true

            viewModel = buildViewModel(StandardTestDispatcher(testScheduler))
            val collectJob = launch(testDispatcher) { viewModel.uiState.collect {} }

            val errorState = viewModel.uiState.first { !it.isLoading }
            assertEquals("Simulated dashboard read failure", errorState.errorMessage)
            assertTrue(errorState.latestTransactions.isEmpty())

            collectJob.cancel()
        }

    private class InMemoryHomeStore : TransactionRunner {
        val accounts = linkedMapOf<String, AccountEntity>()
        val categories = linkedMapOf<String, CategoryEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        val ledgerEntries = linkedMapOf<String, LedgerEntryEntity>()
        val reconciliations = linkedMapOf<String, ReconciliationRecordEntity>()
        val budgetProfiles = linkedMapOf<String, BudgetProfileEntity>()
        val schedules = linkedMapOf<String, RecurringScheduleEntity>()

        var failOnObserveTransactions = false

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())
        private val budgetProfilesFlow = MutableStateFlow<Map<String, BudgetProfileEntity>>(emptyMap())
        private val schedulesFlow = MutableStateFlow<List<RecurringScheduleEntity>>(emptyList())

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
            budgetProfilesFlow.value = budgetProfiles.toMap()
            schedulesFlow.value = schedules.values.toList()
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
                categories.forEach { this@InMemoryHomeStore.categories[it.id] = it }
            }
            override suspend fun updateCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) = Unit
            override suspend fun deleteCategoryById(categoryId: String) { categories.remove(categoryId) }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> =
                if (failOnObserveTransactions) {
                    flow { throw IllegalStateException("Simulated dashboard read failure") }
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
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
                transactions.forEach { this@InMemoryHomeStore.transactions[it.id] = it }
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

        val budgetProfileDao = object : BudgetProfileDao {
            override fun observeBudgetProfile(yearMonth: String): Flow<BudgetProfileEntity?> =
                budgetProfilesFlow.map { it[yearMonth] }
            override suspend fun getBudgetProfile(yearMonth: String): BudgetProfileEntity? =
                budgetProfiles[yearMonth]
            override suspend fun getLatestBudgetProfileUpTo(yearMonth: String): BudgetProfileEntity? =
                budgetProfiles.entries
                    .filter { it.key <= yearMonth }
                    .maxByOrNull { it.key }
                    ?.value
            override suspend fun upsertBudgetProfile(profile: BudgetProfileEntity) {
                budgetProfiles[profile.yearMonth] = profile
            }
        }

        val recurringScheduleDao = object : RecurringScheduleDao {
            override fun observeActiveSchedules(): Flow<List<RecurringScheduleEntity>> =
                schedulesFlow.map { list -> list.filter { it.isActive } }
            override fun observeAllSchedules(): Flow<List<RecurringScheduleEntity>> = schedulesFlow
            override suspend fun getScheduleById(scheduleId: String): RecurringScheduleEntity? =
                schedules[scheduleId]
            override suspend fun getDueSchedulesUpTo(epochDay: Long): List<RecurringScheduleEntity> =
                schedules.values.filter { it.isActive && it.nextDueEpochDay <= epochDay }
            override suspend fun insertSchedule(schedule: RecurringScheduleEntity) {
                schedules[schedule.id] = schedule
            }
            override suspend fun updateSchedule(schedule: RecurringScheduleEntity) {
                schedules[schedule.id] = schedule
            }
            override suspend fun setActive(scheduleId: String, isActive: Boolean) {
                schedules[scheduleId]?.let { schedules[scheduleId] = it.copy(isActive = isActive) }
            }
            override suspend fun deleteScheduleById(scheduleId: String) {
                schedules.remove(scheduleId)
            }
        }
    }
}
