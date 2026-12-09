package com.argental.finance.perf.data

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
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountActionResult
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryActionResult
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedData
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.FinancialCyclePreferencesStore
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.AccountPositionCalculator
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.AnalyticsCalculator
import com.argental.finance.domain.accounting.AnalyticsHorizon
import com.argental.finance.domain.accounting.LiquidRunwayResult
import com.argental.finance.domain.accounting.MonthlyPulseCalculator
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.time.YearMonth
import java.time.ZoneId

class DemoDataSeederTest {

    private lateinit var store: InMemoryPerfStore
    private lateinit var currencyStore: FakePrimaryCurrencyStore
    private lateinit var seedTracker: FakeCategorySeedTracker
    private lateinit var cyclePrefs: FinancialCyclePreferencesStore
    private lateinit var stateStore: InMemoryDemoSeederStateStore
    private lateinit var accountRepository: AccountRepository
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var transactionRepository: TransactionRepository
    private lateinit var seeder: DemoDataSeeder

    @Before
    fun setup() {
        store = InMemoryPerfStore()
        currencyStore = FakePrimaryCurrencyStore(SupportedCurrency.NGN)
        seedTracker = FakeCategorySeedTracker()
        cyclePrefs = FinancialCyclePreferencesStore()
        stateStore = InMemoryDemoSeederStateStore()

        var tick = LocalDate.of(2026, 12, 5)
            .atStartOfDay(ZoneId.systemDefault())
            .plusHours(12)
            .toInstant()
            .toEpochMilli()
        val fakeTime = object : TimeProvider {
            override fun currentTimeMillis(): Long {
                tick += 100L
                return tick
            }
        }

        accountRepository = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = currencyStore,
            timeProvider = fakeTime
        )
        categoryRepository = CategoryRepository(
            transactionRunner = store,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            recurringScheduleDao = store.recurringScheduleDao,
            seedTracker = seedTracker
        )
        transactionRepository = TransactionRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            timeProvider = fakeTime
        )

        seeder = DemoDataSeeder(
            transactionRunner = store,
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            recurringScheduleDao = store.recurringScheduleDao,
            primaryCurrencyStore = currencyStore,
            categorySeedTracker = seedTracker,
            financialCyclePreferencesStore = cyclePrefs,
            stateStore = stateStore,
            reconciliationCleanup = store,
            timeProvider = fakeTime
        )
    }

    @Test
    fun `1 dataset generation produces deterministic results`() {
        val first = DemoDatasetSpec.build()
        val second = DemoDatasetSpec.build()
        assertEquals(first.signature, second.signature)
        assertEquals(first.accounts, second.accounts)
        assertEquals(first.operations, second.operations)
        assertEquals(first.expectedPostedTransactionCount, second.expectedPostedTransactionCount)
    }

    @Test
    fun `2 all generated transaction amounts use valid integer minor units`() {
        val plan = DemoDatasetSpec.build()
        assertEquals(SupportedCurrency.NGN, plan.currency)
        for (account in plan.accounts) {
            assertTrue(account.openingBalanceMinorUnits >= 0L)
            assertEquals(0L, account.openingBalanceMinorUnits % 100L)
        }
        for (op in plan.operations) {
            when (op) {
                is DemoOperation.StandardTransaction -> {
                    assertTrue(op.amountMinorUnits > 0L)
                    assertEquals(0L, op.amountMinorUnits % 100L)
                }
                is DemoOperation.DebtPaymentSplit -> {
                    assertTrue(op.principalMinorUnits > 0L)
                    assertTrue(op.interestMinorUnits >= 0L)
                    assertEquals(0L, op.principalMinorUnits % 100L)
                    assertEquals(0L, op.interestMinorUnits % 100L)
                }
                is DemoOperation.CashReconciliationShortfall -> {
                    assertTrue(op.shortfallMinorUnits > 0L)
                    assertEquals(0L, op.shortfallMinorUnits % 100L)
                }
            }
        }
    }

    @Test
    fun `3 repeated loading does not create duplicates`() = runTest {
        val firstLoad = seeder.loadDemoDataset()
        assertTrue(firstLoad is DemoSeedActionResult.Success)
        val initialTxCount = store.transactions.size
        val initialAccountCount = store.accounts.size
        val initialLedgerCount = store.ledgerEntries.size

        val secondLoad = seeder.loadDemoDataset()
        assertTrue(secondLoad is DemoSeedActionResult.AlreadyLoaded)
        assertEquals(initialTxCount, store.transactions.size)
        assertEquals(initialAccountCount, store.accounts.size)
        assertEquals(initialLedgerCount, store.ledgerEntries.size)
    }

    @Test
    fun `4 internal transfers do not affect income or consumption`() = runTest {
        assertTrue(seeder.loadDemoDataset() is DemoSeedActionResult.Success)
        val categoriesById = store.categories
        val transfers = store.transactions.values.filter { it.flowType == FlowType.INTERNAL_TRANSFER }
        assertTrue("Expected internal transfers in dataset", transfers.isNotEmpty())

        val allTxs = store.transactions.values.toList()
        val nonTransferTxs = allTxs.filter { it.flowType != FlowType.INTERNAL_TRANSFER }

        val fullPulse = MonthlyPulseCalculator.calculateMonthlyPulse(allTxs, categoriesById)
        val withoutTransfersPulse = MonthlyPulseCalculator.calculateMonthlyPulse(
            nonTransferTxs,
            categoriesById
        )

        assertEquals(withoutTransfersPulse.income, fullPulse.income)
        assertEquals(withoutTransfersPulse.consumption, fullPulse.consumption)
        assertEquals(withoutTransfersPulse.netSavings, fullPulse.netSavings)
    }

    @Test
    fun `5 debt principal is excluded from consumption and 6 debt interest is included`() = runTest {
        assertTrue(seeder.loadDemoDataset() is DemoSeedActionResult.Success)
        val categoriesById = store.categories
        val principalTxs = store.transactions.values.filter {
            it.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
        }
        assertTrue("Expected debt principal repayments", principalTxs.isNotEmpty())

        val principalOnlyPulse = MonthlyPulseCalculator.calculateMonthlyPulse(principalTxs, categoriesById)
        assertEquals(Money.ZERO, principalOnlyPulse.consumption)
        assertEquals(Money.ZERO, principalOnlyPulse.income)

        val interestTxs = store.transactions.values.filter {
            it.flowType == FlowType.EXPENSE &&
                it.categoryId == CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID
        }
        assertTrue("Expected loan/credit interest expense transactions", interestTxs.isNotEmpty())
        val expectedInterestTotal = interestTxs.sumOf { it.amountMinorUnits }
        val interestPulse = MonthlyPulseCalculator.calculateMonthlyPulse(interestTxs, categoriesById)
        assertEquals(Money(expectedInterestTotal), interestPulse.consumption)
        assertEquals(Money(expectedInterestTotal), interestPulse.fixedCommitted)
    }

    @Test
    fun `7 account balances reconcile correctly and 8 net worth equals assets minus liabilities`() = runTest {
        assertTrue(seeder.loadDemoDataset() is DemoSeedActionResult.Success)

        val integrityReports = transactionRepository.verifyAllAccountsIntegrity()
        assertEquals(5, integrityReports.size)
        assertTrue(
            "Expected zero discrepancy across all seeded accounts",
            integrityReports.all { it.isConsistent && it.discrepancyMinorUnits == 0L }
        )

        val byName = store.accounts.values.associateBy { it.name }
        assertTrue(
            "Expected all seeded account balances to remain non-negative",
            store.accounts.values.all { it.currentBalanceMinorUnits >= 0L }
        )
        assertEquals(3_217_000_00L, byName.getValue("GTBank Salary (Demo)").currentBalanceMinorUnits)
        assertEquals(22_000_00L, byName.getValue("Opay Mobile (Demo)").currentBalanceMinorUnits)
        assertEquals(16_500_00L, byName.getValue("Wallet Cash (Demo)").currentBalanceMinorUnits)
        assertEquals(82_000_00L, byName.getValue("Stanbic Credit Card (Demo)").currentBalanceMinorUnits)
        assertEquals(180_000_00L, byName.getValue("Auto & Education Loan (Demo)").currentBalanceMinorUnits)

        val position = AccountPositionCalculator.calculate(store.accounts.values.toList())
        assertEquals(Money(3_255_500_00L), position.liquidCash)
        assertEquals(Money(262_000_00L), position.totalLiabilities)
        assertEquals(Money(2_993_500_00L), position.netWorth)
        assertEquals(position.totalAssets - position.totalLiabilities, position.netWorth)

        val analytics = AnalyticsCalculator.calculate(
            allTransactions = store.transactions.values.toList(),
            allAccounts = store.accounts.values.toList(),
            allCategories = store.categories.values.toList(),
            todayEpochDay = LocalDate.of(2026, 12, 5).toEpochDay(),
            horizon = AnalyticsHorizon.TWELVE_MONTHS
        )
        for (point in analytics.monthlySeries) {
            assertEquals(
                point.endOfPeriodPosition.totalAssets - point.endOfPeriodPosition.totalLiabilities,
                point.endOfPeriodPosition.netWorth
            )
        }
    }

    @Test
    fun `9 dataset covers all 12 intended calendar months Dec 2025 to Nov 2026`() = runTest {
        assertTrue(seeder.loadDemoDataset() is DemoSeedActionResult.Success)
        val coveredMonths = store.transactions.values
            .map { YearMonth.from(LocalDate.ofEpochDay(it.occurredDateEpochDay)) }
            .toSet()
        val expectedMonths = (0L..11L).map { DemoDatasetSpec.START_MONTH.plusMonths(it) }.toSet()
        assertEquals(expectedMonths, coveredMonths)
        assertFalse(YearMonth.of(2026, 12) in coveredMonths)
    }

    @Test
    fun `10 zero consumption month with income is handled accurately by pulse and runway`() = runTest {
        assertTrue(seeder.loadDemoDataset() is DemoSeedActionResult.Success)
        val categoriesById = store.categories
        val sepTxs = store.transactions.values.filter {
            YearMonth.from(LocalDate.ofEpochDay(it.occurredDateEpochDay)) == YearMonth.of(2026, 9)
        }
        assertTrue(sepTxs.any { it.flowType == FlowType.INCOME })
        assertTrue(sepTxs.any { it.flowType == FlowType.INTERNAL_TRANSFER })
        assertTrue(sepTxs.any { it.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT })

        val sepPulse = MonthlyPulseCalculator.calculateMonthlyPulse(sepTxs, categoriesById)
        assertTrue(sepPulse.income.isPositive)
        assertEquals(Money.ZERO, sepPulse.consumption)
        assertEquals(sepPulse.income, sepPulse.netSavings)
        assertEquals(10_000L, sepPulse.savingsRateBasisPoints)

        val summary = AnalyticsCalculator.calculate(
            allTransactions = store.transactions.values.toList(),
            allAccounts = store.accounts.values.toList(),
            allCategories = store.categories.values.toList(),
            todayEpochDay = LocalDate.of(2026, 12, 5).toEpochDay(),
            horizon = AnalyticsHorizon.THREE_MONTHS
        )
        val runway = summary.runway as LiquidRunwayResult.Available
        assertEquals(YearMonth.of(2026, 9), runway.baselineWindowStartMonth)
        assertEquals(YearMonth.of(2026, 11), runway.baselineWindowEndMonth)
        assertEquals(1, runway.zeroConsumptionMonthsInWindow)
    }

    @Test
    fun `11 failed mid-flight load rolls back all partial transactions accounts and state`() = runTest {
        currencyStore.setPrimaryCurrency(SupportedCurrency.USD)
        store.failAfterLedgerInserts = 5
        val result = seeder.loadDemoDataset()
        assertTrue(result is DemoSeedActionResult.Failure)

        assertTrue(store.accounts.isEmpty())
        assertTrue(store.categories.isEmpty())
        assertTrue(store.transactions.isEmpty())
        assertTrue(store.ledgerEntries.isEmpty())
        assertTrue(store.reconciliations.isEmpty())
        assertNull(stateStore.readManifest())
        assertEquals(SupportedCurrency.USD, currencyStore.primaryCurrency.value)
        assertFalse(seedTracker.hasCompletedInitialSeed())
    }

    @Test
    fun `12 reset removes only demo-seeded records and preserves user-created records`() = runTest {
        categoryRepository.ensureDefaultCategoriesSeeded()
        val userAcc = (
            accountRepository.createAccount(
                name = "My Personal Zenith",
                type = AccountType.BANK,
                openingBalanceMinorUnits = 250_000_00L
            ) as AccountActionResult.Success
        ).value
        val userCatParent = (
            categoryRepository.createParentCategory(
                name = "Custom Hobby",
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.DISCRETIONARY
            ) as CategoryActionResult.Success
        ).value
        val userTx = (
            transactionRepository.recordTransaction(
                TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 12_500_00L,
                    sourceAccountId = userAcc.id,
                    categoryId = userCatParent.id,
                    occurredDateEpochDay = LocalDate.of(2026, 11, 29).toEpochDay(),
                    note = "User record to preserve"
                )
            ) as AccountingResult.Success
        ).value

        assertTrue(seeder.loadDemoDataset() is DemoSeedActionResult.Success)
        assertEquals(6, store.accounts.size)
        assertTrue(store.transactions.size > 80)

        val resetRes = seeder.resetDemoDataset()
        assertTrue(resetRes is DemoResetActionResult.Success)

        assertNull(stateStore.readManifest())
        assertEquals(1, store.accounts.size)
        assertNotNull(store.accounts[userAcc.id])
        assertEquals(237_500_00L, store.accounts.getValue(userAcc.id).currentBalanceMinorUnits)
        assertEquals(1, store.transactions.size)
        assertNotNull(store.transactions[userTx.id])
        assertNotNull(store.categories[userCatParent.id])
        assertNotNull(store.categories[CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID])
        assertTrue(store.reconciliations.isEmpty())
        assertTrue(transactionRepository.verifyAllAccountsIntegrity().all { it.isConsistent })
    }

    private class FakePrimaryCurrencyStore(
        initial: SupportedCurrency
    ) : PrimaryCurrencyStore {
        private val state = MutableStateFlow(initial)
        override val primaryCurrency: StateFlow<SupportedCurrency> = state.asStateFlow()
        override fun setPrimaryCurrency(currency: SupportedCurrency) {
            state.value = currency
        }
    }

    private class FakeCategorySeedTracker : CategorySeedTracker {
        private var marked = false
        override fun hasCompletedInitialSeed(): Boolean = marked
        override fun markInitialSeedCompleted() {
            marked = true
        }
    }

    private class InMemoryPerfStore : TransactionRunner, PerfReconciliationCleanup {
        val accounts = linkedMapOf<String, AccountEntity>()
        val categories = linkedMapOf<String, CategoryEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        val ledgerEntries = linkedMapOf<String, LedgerEntryEntity>()
        val reconciliations = linkedMapOf<String, ReconciliationRecordEntity>()
        val schedules = linkedMapOf<String, RecurringScheduleEntity>()

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())
        private val ledgerFlow = MutableStateFlow<List<LedgerEntryEntity>>(emptyList())
        private val reconciliationsFlow = MutableStateFlow<List<ReconciliationRecordEntity>>(emptyList())
        private val schedulesFlow = MutableStateFlow<List<RecurringScheduleEntity>>(emptyList())

        var failAfterLedgerInserts: Int? = null
        private var ledgerInsertCount = 0

        override suspend fun deleteReconciliationRecordById(recordId: String) {
            reconciliations.remove(recordId)
            emitSnapshots()
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val snapAccounts = LinkedHashMap(accounts)
            val snapCategories = LinkedHashMap(categories)
            val snapTransactions = LinkedHashMap(transactions)
            val snapLedger = LinkedHashMap(ledgerEntries)
            val snapRecs = LinkedHashMap(reconciliations)
            val snapSchedules = LinkedHashMap(schedules)
            return try {
                val result = block()
                emitSnapshots()
                result
            } catch (t: Throwable) {
                accounts.clear(); accounts.putAll(snapAccounts)
                categories.clear(); categories.putAll(snapCategories)
                transactions.clear(); transactions.putAll(snapTransactions)
                ledgerEntries.clear(); ledgerEntries.putAll(snapLedger)
                reconciliations.clear(); reconciliations.putAll(snapRecs)
                schedules.clear(); schedules.putAll(snapSchedules)
                emitSnapshots()
                throw t
            }
        }

        private fun emitSnapshots() {
            accountsFlow.value = accounts.values.toList()
            categoriesFlow.value = categories.values.toList()
            transactionsFlow.value = transactions.values.toList()
            ledgerFlow.value = ledgerEntries.values.toList()
            reconciliationsFlow.value = reconciliations.values.toList()
            schedulesFlow.value = schedules.values.toList()
        }

        val accountDao = object : AccountDao {
            override fun observeActiveAccounts(): Flow<List<AccountEntity>> =
                accountsFlow.map { list -> list.filter { !it.isArchived } }
            override fun observeAllAccounts(): Flow<List<AccountEntity>> = accountsFlow
            override fun observeAccountById(accountId: String): Flow<AccountEntity?> =
                accountsFlow.map { list -> list.firstOrNull { it.id == accountId } }
            override suspend fun getAccountById(accountId: String): AccountEntity? =
                accounts[accountId]
            override suspend fun getAllAccounts(): List<AccountEntity> =
                accounts.values.toList()
            override suspend fun insertAccount(account: AccountEntity) {
                accounts[account.id] = account
                emitSnapshots()
            }
            override suspend fun updateAccount(account: AccountEntity) {
                accounts[account.id] = account
                emitSnapshots()
            }
            override suspend fun updateBalance(
                accountId: String,
                newBalanceMinorUnits: Long,
                updatedAtEpochMillis: Long
            ) {
                val current = accounts.getValue(accountId)
                accounts[accountId] = current.copy(
                    currentBalanceMinorUnits = newBalanceMinorUnits,
                    updatedAtEpochMillis = updatedAtEpochMillis
                )
                emitSnapshots()
            }
            override suspend fun applyBalanceDelta(
                accountId: String,
                deltaMinorUnits: Long,
                updatedAtEpochMillis: Long
            ) {
                val current = accounts.getValue(accountId)
                accounts[accountId] = current.copy(
                    currentBalanceMinorUnits = java.lang.Math.addExact(
                        current.currentBalanceMinorUnits,
                        deltaMinorUnits
                    ),
                    updatedAtEpochMillis = updatedAtEpochMillis
                )
                emitSnapshots()
            }
            override suspend fun updateReconciliationMetadata(
                accountId: String,
                reconciledAtEpochMillis: Long?,
                reconciledBalanceMinorUnits: Long?,
                updatedAtEpochMillis: Long
            ) {
                val current = accounts.getValue(accountId)
                accounts[accountId] = current.copy(
                    lastReconciledAtEpochMillis = reconciledAtEpochMillis,
                    lastReconciledBalanceMinorUnits = reconciledBalanceMinorUnits,
                    updatedAtEpochMillis = updatedAtEpochMillis
                )
                emitSnapshots()
            }
            override suspend fun setArchived(
                accountId: String,
                isArchived: Boolean,
                updatedAtEpochMillis: Long
            ) {
                val current = accounts.getValue(accountId)
                accounts[accountId] = current.copy(
                    isArchived = isArchived,
                    updatedAtEpochMillis = updatedAtEpochMillis
                )
                emitSnapshots()
            }
            override suspend fun deleteAccountById(accountId: String) {
                accounts.remove(accountId)
                emitSnapshots()
            }
        }

        val categoryDao = object : CategoryDao {
            override fun observeActiveCategories(): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { !it.isArchived } }
            override fun observeAllCategories(): Flow<List<CategoryEntity>> = categoriesFlow
            override fun observeByFlowType(flowType: FlowType): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { it.flowType == flowType && !it.isArchived } }
            override suspend fun getCategoryById(categoryId: String): CategoryEntity? =
                categories[categoryId]
            override suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity> =
                categories.values.filter { it.parentCategoryId == parentCategoryId }
            override suspend fun getCategoryCount(): Int = categories.size
            override suspend fun insertCategory(category: CategoryEntity) {
                categories[category.id] = category
                emitSnapshots()
            }
            override suspend fun insertCategories(categories: List<CategoryEntity>) {
                categories.forEach { this@InMemoryPerfStore.categories[it.id] = it }
                emitSnapshots()
            }
            override suspend fun updateCategory(category: CategoryEntity) {
                categories[category.id] = category
                emitSnapshots()
            }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) {
                categories[categoryId]?.let { categories[categoryId] = it.copy(isArchived = isArchived) }
                emitSnapshots()
            }
            override suspend fun deleteCategoryById(categoryId: String) {
                categories.remove(categoryId)
                emitSnapshots()
            }
        }

        val ledgerEntryDao = object : LedgerEntryDao {
            override suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity> =
                ledgerEntries.values
                    .filter { it.transactionId == transactionId }
                    .sortedBy { it.entryIndex }
            override suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.accountId == accountId }
            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> =
                ledgerFlow.map { list -> list.filter { it.accountId == accountId } }
            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) {
                ledgerInsertCount++
                val threshold = failAfterLedgerInserts
                if (threshold != null && ledgerInsertCount >= threshold) {
                    failAfterLedgerInserts = null
                    throw IllegalStateException("Simulated SQLite write failure mid-seed")
                }
                for (entry in entries) {
                    ledgerEntries[entry.id] = entry
                }
                emitSnapshots()
            }
            override suspend fun deleteEntriesForTransaction(transactionId: String) {
                val keysToRemove = ledgerEntries.values
                    .filter { it.transactionId == transactionId }
                    .map { it.id }
                keysToRemove.forEach { ledgerEntries.remove(it) }
                emitSnapshots()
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
                return AccountLedgerTotals(
                    totalDebitsMinorUnits = debits,
                    totalCreditsMinorUnits = credits
                )
            }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> = transactionsFlow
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
                    list.filter {
                        it.sourceAccountId == accountId || it.destinationAccountId == accountId
                    }
                }
            override suspend fun getTransactionById(transactionId: String): TransactionEntity? =
                transactions[transactionId]
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> =
                transactions.values.filter { it.linkedGroupId == linkedGroupId }
            override suspend fun getAllTransactions(): List<TransactionEntity> =
                transactions.values.toList()
            override suspend fun getTransactionsInDateRange(
                startEpochDay: Long,
                endEpochDay: Long
            ): List<TransactionEntity> =
                transactions.values.filter { it.occurredDateEpochDay in startEpochDay..endEpochDay }
            override suspend fun countTransactionsForAccount(accountId: String): Int =
                transactions.values.count {
                    it.sourceAccountId == accountId || it.destinationAccountId == accountId
                }
            override suspend fun countTransactionsForCategory(categoryId: String): Int =
                transactions.values.count { it.categoryId == categoryId }
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
                emitSnapshots()
            }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
                transactions.forEach { this@InMemoryPerfStore.transactions[it.id] = it }
                emitSnapshots()
            }
            override suspend fun updateTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
                emitSnapshots()
            }
            override suspend fun deleteTransactionById(transactionId: String) {
                transactions.remove(transactionId)
                ledgerEntryDao.deleteEntriesForTransaction(transactionId)
                emitSnapshots()
            }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {
                val ids = transactions.values
                    .filter { it.linkedGroupId == linkedGroupId }
                    .map { it.id }
                ids.forEach { deleteTransactionById(it) }
            }
        }

        val reconciliationDao = object : ReconciliationDao {
            override fun observeReconciliationsForAccount(
                accountId: String
            ): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list ->
                    list.filter { it.accountId == accountId }.sortedByDescending { it.reconciledAtEpochMillis }
                }
            override fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list -> list.sortedByDescending { it.reconciledAtEpochMillis } }
            override suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity? =
                reconciliations[recordId]
            override suspend fun getReconciliationByAdjustmentTransactionId(
                transactionId: String
            ): ReconciliationRecordEntity? =
                reconciliations.values.firstOrNull { it.adjustmentTransactionId == transactionId }
            override suspend fun getLatestReconciliationForAccount(
                accountId: String
            ): ReconciliationRecordEntity? =
                reconciliations.values
                    .filter { it.accountId == accountId }
                    .maxByOrNull { it.reconciledAtEpochMillis }
            override suspend fun getLatestActiveReconciliationForAccount(
                accountId: String
            ): ReconciliationRecordEntity? =
                reconciliations.values
                    .filter { it.accountId == accountId && it.status != ReconciliationStatus.REVERSED }
                    .maxByOrNull { it.reconciledAtEpochMillis }
            override suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity) {
                reconciliations[record.id] = record
                emitSnapshots()
            }
            override suspend fun markReconciliationReversed(
                recordId: String,
                reversedAtEpochMillis: Long,
                reversalTransactionId: String
            ): Int {
                val current = reconciliations[recordId] ?: return 0
                if (current.status != ReconciliationStatus.ADJUSTMENT_POSTED || current.reversalTransactionId != null) {
                    return 0
                }
                reconciliations[recordId] = current.copy(
                    status = ReconciliationStatus.REVERSED,
                    reversedAtEpochMillis = reversedAtEpochMillis,
                    reversalTransactionId = reversalTransactionId
                )
                emitSnapshots()
                return 1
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
                emitSnapshots()
            }
            override suspend fun updateSchedule(schedule: RecurringScheduleEntity) {
                schedules[schedule.id] = schedule
                emitSnapshots()
            }
            override suspend fun setActive(scheduleId: String, isActive: Boolean) {
                schedules[scheduleId]?.let { schedules[scheduleId] = it.copy(isActive = isActive) }
                emitSnapshots()
            }
            override suspend fun deleteScheduleById(scheduleId: String) {
                schedules.remove(scheduleId)
                emitSnapshots()
            }
        }
    }
}
