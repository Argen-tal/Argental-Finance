package com.argental.finance.ui.screens.home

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
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedData
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.MonthlyPulseCalculator
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: InMemoryHomeStore
    private lateinit var accountRepository: AccountRepository
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var transactionRepository: TransactionRepository

    private val bankId = "acc-bank"
    private val cashId = "acc-cash"
    private val creditId = "acc-credit"
    private val loanId = "acc-loan"

    private val salaryId = "cat-salary"
    private val groceriesId = "cat-groceries"
    private val diningId = "cat-dining"

    private val may2026Day10 = LocalDate.of(2026, 5, 10).toEpochDay()
    private val may2026Day12 = LocalDate.of(2026, 5, 12).toEpochDay()
    private val apr2026Day18 = LocalDate.of(2026, 4, 18).toEpochDay()

    @Before
    fun setup() {
        val fixedMayMillis = LocalDate.of(2026, 5, 20)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        store = InMemoryHomeStore(fixedCurrentMillis = fixedMayMillis)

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
        transactionRepository = TransactionRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            timeProvider = store.timeProvider
        )
    }

    private fun seedAccountsAndCategories() {
        store.accounts[bankId] = AccountEntity(
            id = bankId,
            name = "GTBank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 100_000_00L,
            currentBalanceMinorUnits = 100_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[cashId] = AccountEntity(
            id = cashId,
            name = "Wallet Cash",
            type = AccountType.CASH,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 20_000_00L,
            currentBalanceMinorUnits = 20_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[creditId] = AccountEntity(
            id = creditId,
            name = "Credit Card",
            type = AccountType.CREDIT,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 10_000_00L,
            currentBalanceMinorUnits = 10_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[loanId] = AccountEntity(
            id = loanId,
            name = "Auto Loan",
            type = AccountType.DEBT_LIABILITY,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 40_000_00L,
            currentBalanceMinorUnits = 40_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )

        store.categories[salaryId] = CategoryEntity(
            id = salaryId,
            name = "Salary",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null
        )
        store.categories[groceriesId] = CategoryEntity(
            id = groceriesId,
            name = "Groceries",
            parentCategoryId = "cat-food",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
        )
        store.categories[diningId] = CategoryEntity(
            id = diningId,
            name = "Dining",
            parentCategoryId = "cat-leisure",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY
        )
        for (systemCat in CategorySeedData.systemProtectedCategories) {
            store.categories[systemCat.id] = systemCat
        }
        store.emitAll()
    }

    @Test
    fun `empty accounts state reports hasActiveAccounts false and zero position`() = runTest {
        val viewModel = HomeViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertFalse(state.hasActiveAccounts)
        assertEquals(Money.ZERO, state.positionSummary.netWorth)
        assertEquals(Money.ZERO, state.positionSummary.liquidCash)
        assertNull(state.monthlyPulse.savingsRateBasisPoints)
        assertTrue(state.latestTransactions.isEmpty())

        collectJob.cancel()
    }

    @Test
    fun `month navigation updates KPIs while preserving current position and global latest five`() = runTest {
        seedAccountsAndCategories()

        // April transaction (negative savings month: 0 income, 5,000 expense)
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 5_000_00L,
                sourceAccountId = cashId,
                categoryId = groceriesId,
                occurredDateEpochDay = apr2026Day18,
                note = "April market"
            )
        )

        // May transactions (Income 80,000; Credit expense 4,000; Transfer 10,000; Split Debt 10,000 + 2,000; Dining 2,000)
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.INCOME,
                amountMinorUnits = 80_000_00L,
                sourceAccountId = bankId,
                categoryId = salaryId,
                occurredDateEpochDay = may2026Day10,
                note = "May salary"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 4_000_00L,
                sourceAccountId = creditId,
                categoryId = groceriesId,
                occurredDateEpochDay = may2026Day10,
                note = "Credit groceries"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 10_000_00L,
                sourceAccountId = bankId,
                destinationAccountId = cashId,
                occurredDateEpochDay = may2026Day10,
                note = "Wallet topup"
            )
        )
        transactionRepository.recordDebtPaymentWithInterest(
            DebtPaymentDraft(
                principalMinorUnits = 10_000_00L,
                interestMinorUnits = 2_000_00L,
                paymentAccountId = bankId,
                liabilityAccountId = loanId,
                interestCategoryId = CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
                occurredDateEpochDay = may2026Day12,
                note = "May loan"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 2_000_00L,
                sourceAccountId = cashId,
                categoryId = diningId,
                occurredDateEpochDay = may2026Day12,
                note = "Coffee"
            )
        )

        val viewModel = HomeViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        // Initial state: May 2026, next month disabled
        val mayState = viewModel.uiState.value
        assertEquals(YearMonth.of(2026, 5), mayState.selectedYearMonth)
        assertTrue(mayState.isViewingCurrentMonth)
        assertFalse(mayState.canNavigateNextMonth)
        assertTrue(mayState.hasActiveAccounts)

        // May KPIs: Income = 80,000; Consumption = 4,000 + 2,000 (interest) + 2,000 = 8,000
        assertEquals(Money(80_000_00L), mayState.monthlyPulse.income)
        assertEquals(Money(8_000_00L), mayState.monthlyPulse.consumption)
        assertEquals(Money(72_000_00L), mayState.monthlyPulse.netSavings)
        assertEquals("90.0%", MonthlyPulseCalculator.formatBasisPointsPercent(mayState.monthlyPulse.savingsRateBasisPoints))

        // Live Current Position:
        // Bank = 100k + 80k - 10k - 12k = 158k
        // Cash = 20k - 5k + 10k - 2k = 23k
        // Liquid Cash = Total Assets = 181k
        // Credit = 10k + 4k = 14k; Loan = 40k - 10k = 30k -> Total Liabilities = 44k
        // Net Worth = 181k - 44k = 137k
        assertEquals(Money(181_000_00L), mayState.positionSummary.liquidCash)
        assertEquals(Money(137_000_00L), mayState.positionSummary.netWorth)

        // Global latest 5 across ledger (April market is 6th oldest so capped at 5)
        assertEquals(5, mayState.latestTransactions.size)
        assertTrue(mayState.latestTransactions.any { it.isCombinedDebtSplit && it.totalAmount == Money(12_000_00L) })

        // Attempting next month at current month does nothing
        viewModel.selectNextMonth()
        assertEquals(YearMonth.of(2026, 5), viewModel.uiState.value.selectedYearMonth)

        // Navigate back to April 2026 -> KPIs update to April, Current Position & Global Latest 5 remain intact
        viewModel.selectPreviousMonth()
        val aprState = viewModel.uiState.value
        assertEquals(YearMonth.of(2026, 4), aprState.selectedYearMonth)
        assertFalse(aprState.isViewingCurrentMonth)
        assertTrue(aprState.canNavigateNextMonth)
        assertEquals(Money.ZERO, aprState.monthlyPulse.income)
        assertEquals(Money(5_000_00L), aprState.monthlyPulse.consumption)
        assertNull(aprState.monthlyPulse.savingsRateBasisPoints)
        assertEquals(Money(181_000_00L), aprState.positionSummary.liquidCash)
        assertEquals(Money(137_000_00L), aprState.positionSummary.netWorth)
        assertEquals(5, aprState.latestTransactions.size)

        // Reset back to current month
        viewModel.selectPreviousMonth()
        viewModel.resetToCurrentMonth()
        assertEquals(YearMonth.of(2026, 5), viewModel.uiState.value.selectedYearMonth)
        assertTrue(viewModel.uiState.value.isViewingCurrentMonth)

        collectJob.cancel()
    }

    class MainDispatcherRule(
        private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()
    ) : TestWatcher() {
        override fun starting(description: Description) {
            Dispatchers.setMain(dispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }

    private class InMemoryHomeStore(fixedCurrentMillis: Long) : TransactionRunner {
        val accounts = linkedMapOf<String, AccountEntity>()
        val categories = linkedMapOf<String, CategoryEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        val ledgerEntries = linkedMapOf<String, LedgerEntryEntity>()
        val reconciliations = linkedMapOf<String, ReconciliationRecordEntity>()

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val transactionsFlow = MutableStateFlow<List<TransactionEntity>>(emptyList())
        private val ledgerFlow = MutableStateFlow<List<LedgerEntryEntity>>(emptyList())
        private val reconciliationsFlow = MutableStateFlow<List<ReconciliationRecordEntity>>(emptyList())

        private var initialSeedCompleted = true
        private var tick = fixedCurrentMillis

        val timeProvider = object : TimeProvider {
            override fun currentTimeMillis(): Long {
                tick += 10L
                return tick
            }
        }

        val currencyStore = object : PrimaryCurrencyStore {
            private val _currency = MutableStateFlow(SupportedCurrency.NGN)
            override val primaryCurrency: StateFlow<SupportedCurrency> = _currency.asStateFlow()
            override fun setPrimaryCurrency(currency: SupportedCurrency) {
                _currency.value = currency
            }
        }

        val seedTracker = object : CategorySeedTracker {
            override fun hasCompletedInitialSeed(): Boolean = initialSeedCompleted
            override fun markInitialSeedCompleted() {
                initialSeedCompleted = true
            }
        }

        fun emitAll() {
            accountsFlow.value = accounts.values.toList()
            categoriesFlow.value = categories.values.toList()
            transactionsFlow.value = transactions.values.toList()
            ledgerFlow.value = ledgerEntries.values.toList()
            reconciliationsFlow.value = reconciliations.values.toList()
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val snapAcc = LinkedHashMap(accounts)
            val snapCat = LinkedHashMap(categories)
            val snapTx = LinkedHashMap(transactions)
            val snapLed = LinkedHashMap(ledgerEntries)
            val snapRec = LinkedHashMap(reconciliations)
            return try {
                val res = block()
                emitAll()
                res
            } catch (t: Throwable) {
                accounts.clear(); accounts.putAll(snapAcc)
                categories.clear(); categories.putAll(snapCat)
                transactions.clear(); transactions.putAll(snapTx)
                ledgerEntries.clear(); ledgerEntries.putAll(snapLed)
                reconciliations.clear(); reconciliations.putAll(snapRec)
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
            override suspend fun insertAccount(account: AccountEntity) {
                accounts[account.id] = account
            }

            override suspend fun updateAccount(account: AccountEntity) {
                accounts[account.id] = account
            }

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
                reconciledAtEpochMillis: Long,
                reconciledBalanceMinorUnits: Long,
                updatedAtEpochMillis: Long
            ) {
                val cur = accounts.getValue(accountId)
                accounts[accountId] = cur.copy(
                    lastReconciledAtEpochMillis = reconciledAtEpochMillis,
                    lastReconciledBalanceMinorUnits = reconciledBalanceMinorUnits,
                    updatedAtEpochMillis = updatedAtEpochMillis
                )
            }

            override suspend fun setArchived(accountId: String, isArchived: Boolean, updatedAtEpochMillis: Long) {
                val cur = accounts.getValue(accountId)
                accounts[accountId] = cur.copy(isArchived = isArchived, updatedAtEpochMillis = updatedAtEpochMillis)
            }

            override suspend fun deleteAccountById(accountId: String) {
                accounts.remove(accountId)
            }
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
            override suspend fun insertCategory(category: CategoryEntity) {
                categories[category.id] = category
            }

            override suspend fun insertCategories(categories: List<CategoryEntity>) {
                categories.forEach { this@InMemoryHomeStore.categories.putIfAbsent(it.id, it) }
            }

            override suspend fun updateCategory(category: CategoryEntity) {
                categories[category.id] = category
            }

            override suspend fun setArchived(categoryId: String, isArchived: Boolean) {
                val cur = categories.getValue(categoryId)
                categories[categoryId] = cur.copy(isArchived = isArchived)
            }

            override suspend fun deleteCategoryById(categoryId: String) {
                categories.remove(categoryId)
            }
        }

        val ledgerEntryDao = object : LedgerEntryDao {
            override suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.transactionId == transactionId }.sortedBy { it.entryIndex }

            override suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.accountId == accountId }

            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> =
                ledgerFlow.map { list -> list.filter { it.accountId == accountId } }

            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) {
                for (entry in entries) {
                    ledgerEntries[entry.id] = entry
                }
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
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> =
                transactionsFlow.map { it.take(limit) }

            override fun observeTransactionsInDateRange(
                startEpochDay: Long,
                endEpochDay: Long
            ): Flow<List<TransactionEntity>> =
                transactionsFlow.map { list -> list.filter { it.occurredDateEpochDay in startEpochDay..endEpochDay } }

            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> =
                transactionsFlow.map { list -> list.filter { it.sourceAccountId == accountId || it.destinationAccountId == accountId } }

            override suspend fun getTransactionById(transactionId: String): TransactionEntity? = transactions[transactionId]
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> =
                transactions.values.filter { it.linkedGroupId == linkedGroupId }

            override suspend fun getAllTransactions(): List<TransactionEntity> = transactions.values.toList()
            override suspend fun getTransactionsInDateRange(
                startEpochDay: Long,
                endEpochDay: Long
            ): List<TransactionEntity> =
                transactions.values.filter { it.occurredDateEpochDay in startEpochDay..endEpochDay }

            override suspend fun countTransactionsForAccount(accountId: String): Int =
                transactions.values.count { it.sourceAccountId == accountId || it.destinationAccountId == accountId }

            override suspend fun countTransactionsForCategory(categoryId: String): Int =
                transactions.values.count { it.categoryId == categoryId }

            override suspend fun insertTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
            }

            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
                transactions.forEach { this@InMemoryHomeStore.transactions[it.id] = it }
            }

            override suspend fun updateTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
            }

            override suspend fun deleteTransactionById(transactionId: String) {
                transactions.remove(transactionId)
                ledgerEntryDao.deleteEntriesForTransaction(transactionId)
            }

            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {
                val ids = transactions.values.filter { it.linkedGroupId == linkedGroupId }.map { it.id }
                ids.forEach { deleteTransactionById(it) }
            }
        }

        val reconciliationDao = object : ReconciliationDao {
            override fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list -> list.filter { it.accountId == accountId } }

            override suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity? =
                reconciliations.values.filter { it.accountId == accountId }.maxByOrNull { it.reconciledAtEpochMillis }

            override suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity) {
                reconciliations[record.id] = record
            }
        }

        val recurringScheduleDao: RecurringScheduleDao = Proxy.newProxyInstance(
            RecurringScheduleDao::class.java.classLoader,
            arrayOf(RecurringScheduleDao::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "observeAllSchedules", "observeActiveSchedules" -> flowOf(emptyList<RecurringScheduleEntity>())
                else -> null
            }
        } as RecurringScheduleDao
    }
}
