package com.argental.finance.ui.screens.quickadd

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
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationStatus
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.After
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
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class QuickAddViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: InMemoryQuickAddStore
    private lateinit var accountRepository: AccountRepository
    private lateinit var categoryRepository: CategoryRepository
    private lateinit var transactionRepository: TransactionRepository

    private val bankId = "acc-bank"
    private val cashId = "acc-cash"
    private val creditId = "acc-credit"
    private val loanId = "acc-loan"
    private val archivedAccountId = "acc-archived"
    private val foodParentId = "cat-parent-food"
    private val groceriesId = "cat-sub-groceries"
    private val transportParentId = "cat-parent-transport"
    private val fuelId = "cat-sub-fuel"
    private val salaryParentId = "cat-parent-salary"
    private val archivedCatId = "cat-sub-archived"

    private val todayDay = 20_020L

    @Before
    fun setup() {
        store = InMemoryQuickAddStore(todayDay)
        seedAccountsAndCategories()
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
            name = "Main Bank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 200_000_00L,
            currentBalanceMinorUnits = 200_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[cashId] = AccountEntity(
            id = cashId,
            name = "Wallet Cash",
            type = AccountType.CASH,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 30_000_00L,
            currentBalanceMinorUnits = 30_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[creditId] = AccountEntity(
            id = creditId,
            name = "Credit Card",
            type = AccountType.CREDIT,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 15_000_00L,
            currentBalanceMinorUnits = 15_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[loanId] = AccountEntity(
            id = loanId,
            name = "Auto Loan",
            type = AccountType.DEBT_LIABILITY,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 80_000_00L,
            currentBalanceMinorUnits = 80_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[archivedAccountId] = AccountEntity(
            id = archivedAccountId,
            name = "Old Bank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 5_000_00L,
            currentBalanceMinorUnits = 5_000_00L,
            isArchived = true,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )

        store.categories[foodParentId] = CategoryEntity(
            id = foodParentId,
            name = "Food",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 10
        )
        store.categories[groceriesId] = CategoryEntity(
            id = groceriesId,
            name = "Groceries",
            parentCategoryId = foodParentId,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 11
        )
        store.categories[transportParentId] = CategoryEntity(
            id = transportParentId,
            name = "Transport",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 20
        )
        store.categories[fuelId] = CategoryEntity(
            id = fuelId,
            name = "Fuel",
            parentCategoryId = transportParentId,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 21
        )
        store.categories[archivedCatId] = CategoryEntity(
            id = archivedCatId,
            name = "Retired Expense",
            parentCategoryId = foodParentId,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            isArchived = true,
            sortOrder = 12
        )
        store.categories[salaryParentId] = CategoryEntity(
            id = salaryParentId,
            name = "Salary",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 30
        )

        // Guarantee system-protected Loan / Credit Interest hierarchy exists
        for (systemCat in CategorySeedData.systemProtectedCategories) {
            store.categories[systemCat.id] = systemCat
        }

        store.emitAll()
    }

    @Test
    fun `credit funded expense increases positive credit liability balance and records consumption`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val creditAccount = store.accounts.getValue(creditId)
        val groceries = store.categories.getValue(groceriesId)

        viewModel.selectSourceAccount(creditAccount)
        viewModel.selectCategory(groceries)
        enterAmount(viewModel, "4500.50")
        viewModel.updateNote("Supermarket")
        viewModel.submit()

        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        // Credit card owed balance increases from 15,000.00 to 19,500.50
        assertEquals(19_500_50L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
        val recordedTx = store.transactions.values.single()
        assertEquals(FlowType.EXPENSE, recordedTx.flowType)
        assertEquals(4_500_50L, recordedTx.amountMinorUnits)
        assertEquals(groceriesId, recordedTx.categoryId)

        collectJob.cancel()
    }

    @Test
    fun `debt payment supports principal only, principal plus interest, and interest only`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val bank = store.accounts.getValue(bankId)
        val loan = store.accounts.getValue(loanId)

        // 1. Principal-only payment (10,000.00)
        viewModel.selectFlowType(FlowType.DEBT_PRINCIPAL_REPAYMENT)
        viewModel.selectSourceAccount(bank)
        viewModel.selectDestinationAccount(loan)
        viewModel.selectDebtAmountField(DebtAmountField.PRINCIPAL)
        enterAmount(viewModel, "10000")
        viewModel.submit()

        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        assertEquals(190_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(70_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
        assertEquals(1, store.transactions.size)
        assertEquals(FlowType.DEBT_PRINCIPAL_REPAYMENT, store.transactions.values.first().flowType)

        viewModel.consumeSubmissionSuccess()

        // 2. Principal + Interest payment (5,000.00 principal + 1,200.00 interest)
        viewModel.selectSourceAccount(bank)
        viewModel.selectDestinationAccount(loan)
        viewModel.selectDebtAmountField(DebtAmountField.PRINCIPAL)
        enterAmount(viewModel, "5000")
        viewModel.selectDebtAmountField(DebtAmountField.INTEREST)
        enterAmount(viewModel, "1200")
        viewModel.submit()

        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        assertEquals(183_800_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(65_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
        assertEquals(3, store.transactions.size)
        val interestTx = store.transactions.values.last()
        assertEquals(FlowType.EXPENSE, interestTx.flowType)
        assertEquals(CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID, interestTx.categoryId)
        assertEquals(1_200_00L, interestTx.amountMinorUnits)

        viewModel.consumeSubmissionSuccess()

        // 3. Interest-only payment (800.00 interest, 0 principal)
        viewModel.selectSourceAccount(bank)
        viewModel.selectDestinationAccount(loan)
        viewModel.selectDebtAmountField(DebtAmountField.INTEREST)
        enterAmount(viewModel, "800")
        viewModel.submit()

        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        assertEquals(183_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        // Liability principal balance unchanged for interest-only payment
        assertEquals(65_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
        assertEquals(4, store.transactions.size)
        val interestOnlyTx = store.transactions.values.last()
        assertEquals(FlowType.EXPENSE, interestOnlyTx.flowType)
        assertEquals(CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID, interestOnlyTx.categoryId)

        collectJob.cancel()
    }

    @Test
    fun `rapid repeated debt payment submissions produce only one repository write while save is in progress`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val bank = store.accounts.getValue(bankId)
        val loan = store.accounts.getValue(loanId)

        viewModel.selectFlowType(FlowType.DEBT_PRINCIPAL_REPAYMENT)
        viewModel.selectSourceAccount(bank)
        viewModel.selectDestinationAccount(loan)
        viewModel.selectDebtAmountField(DebtAmountField.PRINCIPAL)
        enterAmount(viewModel, "5000")
        viewModel.selectDebtAmountField(DebtAmountField.INTEREST)
        enterAmount(viewModel, "1200")
        viewModel.updateNote("Auto loan split")

        // Reset transaction count after init category seeding completes, then gate the next DB transaction
        store.transactionExecutionCount = 0
        val gate = CompletableDeferred<Unit>()
        store.transactionGate = gate

        // First tap starts the save and suspends inside the database transaction
        viewModel.submit()
        assertEquals(1, store.transactionExecutionCount)
        assertTrue(viewModel.uiState.value.isSubmitting)

        // Rapid repeated taps while save #1 is still in progress must not launch concurrent repository writes
        viewModel.submit()
        viewModel.submit()
        assertEquals(1, store.transactionExecutionCount)
        assertEquals(0, store.transactions.size)

        // Complete the in-flight save
        store.transactionGate = null
        gate.complete(Unit)

        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        assertFalse(viewModel.uiState.value.isSubmitting)
        assertEquals(1, store.transactionExecutionCount)
        assertEquals(2, store.transactions.size)
        assertEquals(193_800_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(75_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
        assertTrue(transactionRepository.verifyAllAccountsIntegrity().all { it.isConsistent })

        // An extra tap right after completion (before onClose consumes success) must also be ignored cleanly
        viewModel.submit()
        assertEquals(1, store.transactionExecutionCount)
        assertEquals(2, store.transactions.size)
        assertNull(viewModel.uiState.value.errorMessage)

        collectJob.cancel()
    }

    @Test
    fun `upstream flow error emits fallback error state without crashing viewModelScope`() = runTest {
        store.throwOnTransactionsObserve = true
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val state = viewModel.uiState.value
        assertFalse(state.isSubmitting)
        assertEquals("Simulated transaction stream failure", state.errorMessage)

        collectJob.cancel()
    }

    @Test
    fun `internal transfer restricts to distinct liquid asset accounts and leaves net cash untouched`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.selectFlowType(FlowType.INTERNAL_TRANSFER)

        // Liabilities must not appear in transfer account choices
        val state = viewModel.uiState.value
        assertTrue(state.eligibleSourceAccounts.none { it.type.isLiability || it.isArchived })
        assertTrue(state.eligibleDestinationAccounts.none { it.type.isLiability || it.isArchived })

        // Attempting to pick a credit account for transfer is rejected
        viewModel.selectSourceAccount(store.accounts.getValue(creditId))
        assertTrue(viewModel.uiState.value.errorMessage != null)

        // Same account selection for destination is rejected
        viewModel.selectSourceAccount(store.accounts.getValue(bankId))
        viewModel.selectDestinationAccount(store.accounts.getValue(bankId))
        assertTrue(viewModel.uiState.value.errorMessage != null)

        // Valid transfer Bank -> Cash
        viewModel.selectDestinationAccount(store.accounts.getValue(cashId))
        enterAmount(viewModel, "25000")
        viewModel.submit()

        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        assertEquals(175_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(55_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        // Total liquid cash (200k + 30k == 175k + 55k == 230k) is unchanged
        assertEquals(
            230_000_00L,
            store.accounts.getValue(bankId).currentBalanceMinorUnits +
                store.accounts.getValue(cashId).currentBalanceMinorUnits
        )

        collectJob.cancel()
    }

    @Test
    fun `currency precision enforces primary currency decimals without rounding`() = runTest {
        store.currencyStore.setPrimaryCurrency(SupportedCurrency.KWD)
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        // KWD allows 3 decimals and rejects a 4th digit
        enterAmount(viewModel, "12.345")
        assertEquals("12.345", viewModel.uiState.value.primaryAmountInput)
        viewModel.onKeypadDigit('9')
        assertEquals("12.345", viewModel.uiState.value.primaryAmountInput)
        assertTrue(viewModel.uiState.value.errorMessage != null)

        // Switch to 0-decimal JPY
        viewModel.onKeypadClear()
        store.currencyStore.setPrimaryCurrency(SupportedCurrency.JPY)
        viewModel.onKeypadDigit('5')
        viewModel.onKeypadDecimalPoint()
        assertEquals("5", viewModel.uiState.value.primaryAmountInput)
        assertTrue(viewModel.uiState.value.errorMessage != null)

        collectJob.cancel()
    }

    @Test
    fun `validation rejects archived selections, flow mismatches, zero amounts, and surfaces repository failures`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        // Zero amount rejected
        viewModel.submit()
        assertFalse(viewModel.uiState.value.submittedSuccessfully)
        assertTrue(viewModel.uiState.value.errorMessage != null)

        // Archived account & category rejected
        viewModel.selectSourceAccount(store.accounts.getValue(archivedAccountId))
        assertTrue(viewModel.uiState.value.errorMessage!!.contains("archived", ignoreCase = true))
        viewModel.selectCategory(store.categories.getValue(archivedCatId))
        assertTrue(viewModel.uiState.value.errorMessage!!.contains("archived", ignoreCase = true))

        // Flow mismatch rejected (selecting Income category in Expense mode)
        viewModel.selectCategory(store.categories.getValue(salaryParentId))
        assertTrue(viewModel.uiState.value.errorMessage != null)

        // DEBT_LIABILITY cannot fund ordinary expenses
        viewModel.selectSourceAccount(store.accounts.getValue(loanId))
        assertTrue(viewModel.uiState.value.errorMessage != null)

        // Simulate repository persistence failure -> UI remains open with error surfaced
        store.failOnNextLedgerInsert = true
        viewModel.selectSourceAccount(store.accounts.getValue(bankId))
        viewModel.selectCategory(store.categories.getValue(fuelId))
        enterAmount(viewModel, "500")
        viewModel.submit()

        assertFalse(viewModel.uiState.value.submittedSuccessfully)
        assertTrue(viewModel.uiState.value.errorMessage != null)
        assertEquals(200_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

        collectJob.cancel()
    }

    @Test
    fun `setDateEpochDay rejects future date and refreshTodayIfNeeded tracks midnight rollover`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        assertEquals(todayDay, viewModel.uiState.value.todayEpochDay)
        assertEquals(todayDay, viewModel.uiState.value.occurredDateEpochDay)

        // Future date rejected cleanly without mutating occurredDateEpochDay
        viewModel.setDateEpochDay(todayDay + 1L)
        assertEquals(AccountingError.FutureDateNotAllowed.message, viewModel.uiState.value.errorMessage)
        assertEquals(todayDay, viewModel.uiState.value.occurredDateEpochDay)

        // Midnight rollover advances todayEpochDay and default occurredDateEpochDay when still on old today
        store.advanceToEpochDay(todayDay + 1L)
        viewModel.refreshTodayIfNeeded()
        assertEquals(todayDay + 1L, viewModel.uiState.value.todayEpochDay)
        assertEquals(todayDay + 1L, viewModel.uiState.value.occurredDateEpochDay)

        // Explicit historical selection is preserved across subsequent rollover
        viewModel.setDateEpochDay(todayDay - 2L)
        assertNull(viewModel.uiState.value.errorMessage)
        store.advanceToEpochDay(todayDay + 2L)
        viewModel.refreshTodayIfNeeded()
        assertEquals(todayDay + 2L, viewModel.uiState.value.todayEpochDay)
        assertEquals(todayDay - 2L, viewModel.uiState.value.occurredDateEpochDay)

        collectJob.cancel()
    }

    @Test
    fun `applyPrefill preserves reconciliation occurredDateEpochDay across resume and flow switches while validating future dates`() = runTest {
        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val reconciliationDate = todayDay - 4L
        viewModel.applyPrefill(
            flowType = FlowType.EXPENSE,
            sourceAccountId = cashId,
            destinationAccountId = null,
            amountMinorUnits = 2_500_00L,
            occurredDateEpochDay = reconciliationDate
        )

        assertEquals(FlowType.EXPENSE, viewModel.uiState.value.selectedFlowType)
        assertEquals(cashId, viewModel.uiState.value.selectedSourceAccountId)
        assertEquals("2500", viewModel.uiState.value.primaryAmountInput)
        assertEquals(reconciliationDate, viewModel.uiState.value.occurredDateEpochDay)
        assertNull(viewModel.uiState.value.errorMessage)

        // Switching flow type or crossing midnight must preserve the prefilled date
        viewModel.selectFlowType(FlowType.INCOME)
        assertEquals(reconciliationDate, viewModel.uiState.value.occurredDateEpochDay)
        viewModel.selectFlowType(FlowType.EXPENSE)
        viewModel.selectSourceAccount(store.accounts.getValue(cashId))
        viewModel.selectCategory(store.categories.getValue(groceriesId))

        store.advanceToEpochDay(todayDay + 1L)
        viewModel.refreshTodayIfNeeded()
        assertEquals(reconciliationDate, viewModel.uiState.value.occurredDateEpochDay)

        // Submitted transaction uses the preserved reconciliation date
        viewModel.submit()
        assertTrue(viewModel.uiState.value.submittedSuccessfully)
        assertEquals(reconciliationDate, store.transactions.values.single().occurredDateEpochDay)

        // Prefilling an explicit "today" date is also preserved across midnight rollover
        val todayPrefillVm = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val secondCollect = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            todayPrefillVm.uiState.collect {}
        }
        val currentToday = todayDay + 1L
        todayPrefillVm.applyPrefill(
            flowType = FlowType.INCOME,
            sourceAccountId = bankId,
            destinationAccountId = null,
            amountMinorUnits = 1_000_00L,
            occurredDateEpochDay = currentToday
        )
        assertEquals(currentToday, todayPrefillVm.uiState.value.occurredDateEpochDay)
        store.advanceToEpochDay(currentToday + 1L)
        todayPrefillVm.refreshTodayIfNeeded()
        assertEquals(currentToday, todayPrefillVm.uiState.value.occurredDateEpochDay)

        // User can still deliberately change the date, and future prefill dates remain rejected
        todayPrefillVm.setDateEpochDay(currentToday - 1L)
        assertEquals(currentToday - 1L, todayPrefillVm.uiState.value.occurredDateEpochDay)

        todayPrefillVm.applyPrefill(
            flowType = FlowType.EXPENSE,
            sourceAccountId = bankId,
            destinationAccountId = null,
            amountMinorUnits = 500_00L,
            occurredDateEpochDay = currentToday + 10L
        )
        assertEquals(
            AccountingError.FutureDateNotAllowed.message,
            todayPrefillVm.uiState.value.errorMessage
        )
        assertEquals(currentToday - 1L, todayPrefillVm.uiState.value.occurredDateEpochDay)

        secondCollect.cancel()
        collectJob.cancel()
    }

    @Test
    fun `defaults prioritize most recently used active account and recent category`() = runTest {
        // Seed an earlier Expense using Cash + Fuel so MRU should pick Cash and Fuel first
        transactionRepository.recordTransaction(
            com.argental.finance.domain.accounting.TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 2_000_00L,
                sourceAccountId = cashId,
                categoryId = fuelId,
                occurredDateEpochDay = 20_000L,
                note = "Yesterday fuel"
            )
        )

        val viewModel = QuickAddViewModel(
            accountRepository = accountRepository,
            categoryRepository = categoryRepository,
            transactionRepository = transactionRepository,
            timeProvider = store.timeProvider
        )
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val state = viewModel.uiState.value
        assertEquals(cashId, state.selectedSourceAccountId)
        assertEquals(fuelId, state.selectedCategoryId)
        assertEquals(fuelId, state.recentCategories.first().category.id)

        collectJob.cancel()
    }

    private fun enterAmount(viewModel: QuickAddViewModel, text: String) {
        viewModel.onKeypadClear()
        for (ch in text) {
            if (ch == '.') {
                viewModel.onKeypadDecimalPoint()
            } else {
                viewModel.onKeypadDigit(ch)
            }
        }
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

    private class InMemoryQuickAddStore(
        initialEpochDay: Long
    ) : TransactionRunner {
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

        var failOnNextLedgerInsert = false
        var throwOnTransactionsObserve = false
        var transactionGate: CompletableDeferred<Unit>? = null
        var transactionExecutionCount = 0
        private var initialSeedCompleted = false
        private var nowMillis = noonLocalMillis(initialEpochDay)

        val timeProvider = object : TimeProvider {
            override fun currentTimeMillis(): Long {
                nowMillis += 10L
                return nowMillis
            }
        }

        fun advanceToEpochDay(epochDay: Long) {
            nowMillis = noonLocalMillis(epochDay)
        }

        private fun noonLocalMillis(epochDay: Long): Long =
            LocalDate.ofEpochDay(epochDay)
                .atStartOfDay(ZoneId.systemDefault())
                .plusHours(12)
                .toInstant()
                .toEpochMilli()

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
            transactionExecutionCount += 1
            transactionGate?.await()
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
                reconciledAtEpochMillis: Long?,
                reconciledBalanceMinorUnits: Long?,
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
                categories.forEach { this@InMemoryQuickAddStore.categories.putIfAbsent(it.id, it) }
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
                if (failOnNextLedgerInsert) {
                    failOnNextLedgerInsert = false
                    throw IllegalStateException("Simulated SQLite failure")
                }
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
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> =
                transactionsFlow.map { list ->
                    if (throwOnTransactionsObserve) {
                        throw IllegalStateException("Simulated transaction stream failure")
                    }
                    list
                }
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
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
            }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
                transactions.forEach { this@InMemoryQuickAddStore.transactions[it.id] = it }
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
                reconciliationsFlow.map { list ->
                    list.filter { it.accountId == accountId }.sortedByDescending { it.reconciledAtEpochMillis }
                }
            override fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list -> list.sortedByDescending { it.reconciledAtEpochMillis } }
            override suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity? =
                reconciliations[recordId]
            override suspend fun getReconciliationByAdjustmentTransactionId(transactionId: String): ReconciliationRecordEntity? =
                reconciliations.values.firstOrNull { it.adjustmentTransactionId == transactionId }
            override suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity? =
                reconciliations.values.filter { it.accountId == accountId }.maxByOrNull { it.reconciledAtEpochMillis }
            override suspend fun getLatestActiveReconciliationForAccount(accountId: String): ReconciliationRecordEntity? =
                reconciliations.values
                    .filter { it.accountId == accountId && it.status != ReconciliationStatus.REVERSED }
                    .maxByOrNull { it.reconciledAtEpochMillis }
            override suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity) {
                reconciliations[record.id] = record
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
                return 1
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
