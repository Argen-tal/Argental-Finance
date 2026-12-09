package com.argental.finance.ui.screens.transactions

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
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationStatus
import com.argental.finance.ui.screens.quickadd.DebtAmountField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
class TransactionsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: InMemoryTransactionsStore
    private lateinit var transactionRepository: TransactionRepository
    private lateinit var accountRepository: AccountRepository
    private lateinit var categoryRepository: CategoryRepository

    private val bankId = "acc-bank"
    private val cashId = "acc-cash"
    private val creditId = "acc-credit"
    private val loanId = "acc-loan"
    private val archivedAccId = "acc-archived"
    private val foodParentId = "cat-parent-food"
    private val groceriesId = "cat-sub-groceries"
    private val funParentId = "cat-parent-fun"
    private val cinemaId = "cat-sub-cinema"
    private val salaryId = "cat-income-salary"
    private val archivedCatId = "cat-sub-archived"

    private val day1 = 20_000L
    private val day2 = 20_001L
    private val todayDay = 20_020L

    @Before
    fun setup() {
        store = InMemoryTransactionsStore(todayDay)
        seedFixtures()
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

    private fun seedFixtures() {
        store.accounts[bankId] = AccountEntity(
            id = bankId,
            name = "GTBank",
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
            openingBalanceMinorUnits = 80_000_00L,
            currentBalanceMinorUnits = 80_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[archivedAccId] = AccountEntity(
            id = archivedAccId,
            name = "Legacy Savings",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 50_000_00L,
            currentBalanceMinorUnits = 50_000_00L,
            isArchived = false,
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
        store.categories[funParentId] = CategoryEntity(
            id = funParentId,
            name = "Leisure",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 20
        )
        store.categories[cinemaId] = CategoryEntity(
            id = cinemaId,
            name = "Cinema",
            parentCategoryId = funParentId,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 21
        )
        store.categories[salaryId] = CategoryEntity(
            id = salaryId,
            name = "Salary",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 30
        )
        store.categories[archivedCatId] = CategoryEntity(
            id = archivedCatId,
            name = "Old Utility",
            parentCategoryId = foodParentId,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 12
        )
        for (systemCat in CategorySeedData.systemProtectedCategories) {
            store.categories[systemCat.id] = systemCat
        }
        store.emitAll()
    }

    private suspend fun seedSixRepresentativeTransactions() {
        // Day 1: Income + Credit Expense + Transfer
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.INCOME,
                amountMinorUnits = 50_000_00L,
                sourceAccountId = bankId,
                categoryId = salaryId,
                occurredDateEpochDay = day1,
                note = "Freelance payout"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 4_000_00L,
                sourceAccountId = creditId,
                categoryId = cinemaId,
                occurredDateEpochDay = day1,
                note = "Weekend movie"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 10_000_00L,
                sourceAccountId = bankId,
                destinationAccountId = cashId,
                occurredDateEpochDay = day1,
                note = "ATM withdrawal"
            )
        )
        // Day 2: Combined Debt Payment (Principal 10,000 + Interest 2,000 = 12,000), Interest-only (1,500), Standard Cash Expense (3,000)
        transactionRepository.recordDebtPaymentWithInterest(
            DebtPaymentDraft(
                principalMinorUnits = 10_000_00L,
                interestMinorUnits = 2_000_00L,
                paymentAccountId = bankId,
                liabilityAccountId = loanId,
                interestCategoryId = CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
                occurredDateEpochDay = day2,
                note = "Car loan installment"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 1_500_00L,
                sourceAccountId = bankId,
                categoryId = CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
                occurredDateEpochDay = day2,
                note = "Interest payment — Credit Card"
            )
        )
        transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 3_000_00L,
                sourceAccountId = cashId,
                categoryId = groceriesId,
                occurredDateEpochDay = day2,
                note = "Fresh produce"
            )
        )
    }

    @Test
    fun `combined debt payment displays as one item and daily subtotals count only interest as consumption`() =
        runTest(mainDispatcherRule.dispatcher) {
            seedSixRepresentativeTransactions()
            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            // 7 DB rows -> 6 visible ledger items because Principal+Interest are unified
            assertEquals(7, store.transactions.size)
            assertEquals(6, state.totalItemCount)
            assertEquals(2, state.dailyGroups.size)

            val day2Group = state.dailyGroups[0]
            assertEquals(day2, day2Group.epochDay)
            assertEquals(3, day2Group.items.size)
            assertEquals(Money.ZERO, day2Group.dailyIncome)
            // Day 2 Consumption = 2,000 (split interest) + 1,500 (interest-only) + 3,000 (groceries) = 6,500; Principal 10,000 excluded
            assertEquals(Money(6_500_00L), day2Group.dailyConsumption)

            val unifiedDebtItem = day2Group.items.first { it.isCombinedDebtSplit }
            assertEquals(Money(12_000_00L), unifiedDebtItem.totalAmount)
            assertEquals(Money(10_000_00L), unifiedDebtItem.principalAmount)
            assertEquals(Money(2_000_00L), unifiedDebtItem.interestAmount)
            assertEquals(Money(2_000_00L), unifiedDebtItem.consumptionContribution)
            assertEquals(Money.ZERO, unifiedDebtItem.incomeContribution)

            val day1Group = state.dailyGroups[1]
            assertEquals(day1, day1Group.epochDay)
            assertEquals(Money(50_000_00L), day1Group.dailyIncome)
            // Transfer 10,000 excluded; Credit expense 4,000 included
            assertEquals(Money(4_000_00L), day1Group.dailyConsumption)

            collectJob.cancel()
        }

    @Test
    fun `search and filters across account, flow, classification, and archived history work accurately`() =
        runTest(mainDispatcherRule.dispatcher) {
            seedSixRepresentativeTransactions()
            // Add historical transaction using Legacy Savings & Old Utility, then archive both
            transactionRepository.recordTransaction(
                TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 2_500_00L,
                    sourceAccountId = archivedAccId,
                    categoryId = archivedCatId,
                    occurredDateEpochDay = day1,
                    note = "Archived utility bill"
                )
            )
            accountRepository.setArchived(archivedAccId, true)
            categoryRepository.setArchived(archivedCatId, true)

            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            // Archived account & category names remain visible in ledger
            val archivedItem = viewModel.uiState.value.dailyGroups
                .flatMap { it.items }
                .first { it.primaryTransaction.sourceAccountId == archivedAccId }
            assertEquals("Legacy Savings", archivedItem.sourceAccount?.name)
            assertEquals("Old Utility", archivedItem.category?.name)

            // Search by parent category name "Leisure" matches Cinema
            viewModel.updateSearchQuery("Leisure")
            advanceUntilIdle()
            val leisureResults = viewModel.uiState.value.dailyGroups.flatMap { it.items }
            assertEquals(1, leisureResults.size)
            assertEquals(cinemaId, leisureResults.single().category?.id)

            // Reset and filter by Account = Credit Card (covers credit expense)
            viewModel.resetFilters()
            viewModel.selectAccountFilter(creditId)
            advanceUntilIdle()
            val creditItems = viewModel.uiState.value.dailyGroups.flatMap { it.items }
            assertEquals(1, creditItems.size)
            assertEquals(FlowType.EXPENSE, creditItems.single().flowType)

            // Filter by Flow = DEBT_PRINCIPAL_REPAYMENT -> shows unified split item
            viewModel.resetFilters()
            viewModel.selectFlowFilter(FlowType.DEBT_PRINCIPAL_REPAYMENT)
            advanceUntilIdle()
            val debtItems = viewModel.uiState.value.dailyGroups.flatMap { it.items }
            assertEquals(1, debtItems.size)
            assertTrue(debtItems.single().isCombinedDebtSplit)

            // Filter by EconomicClassification = FIXED_COMMITTED -> matches both split interest and interest-only
            viewModel.resetFilters()
            viewModel.selectClassificationFilter(EconomicClassification.FIXED_COMMITTED)
            advanceUntilIdle()
            val fixedItems = viewModel.uiState.value.dailyGroups.flatMap { it.items }
            assertEquals(2, fixedItems.size)

            collectJob.cancel()
        }

    @Test
    fun `edit duplicate and delete for standard and split debt transactions preserve balances and rollback on failure`() =
        runTest(mainDispatcherRule.dispatcher) {
            seedSixRepresentativeTransactions()
            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            // 1. Edit unified debt split (from 10,000 + 2,000 on Bank -> 8,000 + 1,000 on Bank)
            val splitItem = viewModel.uiState.value.dailyGroups
                .flatMap { it.items }
                .first { it.isCombinedDebtSplit }
            viewModel.openEdit(splitItem)
            viewModel.selectEditDebtField(DebtAmountField.PRINCIPAL)
            replaceKeypadAmount(viewModel, "8000")
            viewModel.selectEditDebtField(DebtAmountField.INTEREST)
            replaceKeypadAmount(viewModel, "1000")
            viewModel.updateEditNote("Updated installment")
            viewModel.submitEdit()
            advanceUntilIdle()

            assertEquals(LedgerDialogState.None, viewModel.uiState.value.dialogState)
            val updatedSplit = viewModel.uiState.value.dailyGroups
                .flatMap { it.items }
                .first { it.isCombinedDebtSplit }
            assertEquals(Money(9_000_00L), updatedSplit.totalAmount)
            assertEquals(Money(8_000_00L), updatedSplit.principalAmount)
            assertEquals(Money(1_000_00L), updatedSplit.interestAmount)
            assertEquals(72_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
            assertTrue(transactionRepository.verifyAllAccountsIntegrity().all { it.isConsistent })

            // 2. Duplicate unified debt split -> creates independent copy without altering original
            viewModel.requestDuplicate(updatedSplit)
            viewModel.updateDuplicateDate(day2 + 5L)
            viewModel.confirmDuplicate()
            advanceUntilIdle()

            assertEquals(7, viewModel.uiState.value.totalItemCount)
            assertEquals(64_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
            assertTrue(transactionRepository.verifyAllAccountsIntegrity().all { it.isConsistent })

            // 3. Delete duplicated split -> reverses both linked rows cleanly
            val duplicatedSplit = viewModel.uiState.value.dailyGroups
                .first { it.epochDay == day2 + 5L }
                .items
                .single()
            viewModel.requestDelete(duplicatedSplit)
            viewModel.confirmDelete()
            advanceUntilIdle()

            assertEquals(6, viewModel.uiState.value.totalItemCount)
            assertEquals(72_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
            assertTrue(transactionRepository.verifyAllAccountsIntegrity().all { it.isConsistent })

            // 4. Failed edit rolls back cleanly and keeps dialog open with error
            val groceriesItem = viewModel.uiState.value.dailyGroups
                .flatMap { it.items }
                .first { it.category?.id == groceriesId }
            val cashBalanceBeforeFail = store.accounts.getValue(cashId).currentBalanceMinorUnits
            store.failOnNextLedgerInsert = true
            viewModel.openEdit(groceriesItem)
            replaceKeypadAmount(viewModel, "9000")
            viewModel.submitEdit()
            advanceUntilIdle()

            val failedDialog = viewModel.uiState.value.dialogState as LedgerDialogState.EditTransaction
            assertNotNull(failedDialog.errorMessage)
            assertFalse(failedDialog.isSubmitting)
            assertEquals(cashBalanceBeforeFail, store.accounts.getValue(cashId).currentBalanceMinorUnits)
            assertTrue(transactionRepository.verifyAllAccountsIntegrity().all { it.isConsistent })

            collectJob.cancel()
        }

    @Test
    fun `rejects future dates in edit and duplicate dialogs and updates todayEpochDay on resume`() =
        runTest(mainDispatcherRule.dispatcher) {
            seedSixRepresentativeTransactions()
            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()
            assertEquals(todayDay, viewModel.uiState.value.todayEpochDay)

            val groceriesItem = viewModel.uiState.value.dailyGroups
                .flatMap { it.items }
                .first { it.category?.id == groceriesId }

            // Future date in Edit dialog is rejected without mutating occurredDateEpochDay
            viewModel.openEdit(groceriesItem)
            viewModel.updateEditDateEpochDay(todayDay + 1L)
            advanceUntilIdle()
            val editDialog = viewModel.uiState.value.dialogState as LedgerDialogState.EditTransaction
            assertEquals(AccountingError.FutureDateNotAllowed.message, editDialog.errorMessage)
            assertEquals(day2, editDialog.occurredDateEpochDay)

            // Future date in Duplicate dialog is rejected without mutating targetDateEpochDay
            viewModel.requestDuplicate(groceriesItem)
            advanceUntilIdle()
            val dupOpened = viewModel.uiState.value.dialogState as LedgerDialogState.ConfirmDuplicate
            assertEquals(todayDay, dupOpened.targetDateEpochDay)

            viewModel.updateDuplicateDate(todayDay + 1L)
            advanceUntilIdle()
            assertEquals(AccountingError.FutureDateNotAllowed.message, viewModel.uiState.value.feedbackMessage)
            val dupAfterReject = viewModel.uiState.value.dialogState as LedgerDialogState.ConfirmDuplicate
            assertEquals(todayDay, dupAfterReject.targetDateEpochDay)

            // Midnight rollover refresh advances uiState.todayEpochDay
            store.advanceToEpochDay(todayDay + 1L)
            viewModel.refreshTodayIfNeeded()
            advanceUntilIdle()
            assertEquals(todayDay + 1L, viewModel.uiState.value.todayEpochDay)

            collectJob.cancel()
        }

    @Test
    fun `editing historical transaction with archived account requires explicit active selection`() =
        runTest(mainDispatcherRule.dispatcher) {
            transactionRepository.recordTransaction(
                TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 2_000_00L,
                    sourceAccountId = archivedAccId,
                    categoryId = groceriesId,
                    occurredDateEpochDay = day1,
                    note = "Pre-archive"
                )
            )
            accountRepository.setArchived(archivedAccId, true)

            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            val item = viewModel.uiState.value.dailyGroups.single().items.single()
            viewModel.openEdit(item)
            advanceUntilIdle()

            // Original archived account ID is preserved on edit open (never silently switched)
            val dialog = viewModel.uiState.value.dialogState as LedgerDialogState.EditTransaction
            assertEquals(archivedAccId, dialog.sourceAccountId)

            // Attempting to save without replacing archived account fails with ArchivedAccount message
            viewModel.submitEdit()
            advanceUntilIdle()
            val rejected = viewModel.uiState.value.dialogState as LedgerDialogState.EditTransaction
            assertTrue(rejected.errorMessage!!.contains("archived", ignoreCase = true))

            // Selecting active Bank account explicitly succeeds
            viewModel.updateEditSourceAccount(bankId)
            viewModel.submitEdit()
            advanceUntilIdle()
            assertEquals(LedgerDialogState.None, viewModel.uiState.value.dialogState)
            assertEquals(198_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

            collectJob.cancel()
        }

    @Test
    fun `ui-only dialog and feedback updates preserve exact ledger groups and totals without rebuilding`() =
        runTest(mainDispatcherRule.dispatcher) {
            seedSixRepresentativeTransactions()
            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            val initialState = viewModel.uiState.value
            val initialGroups = initialState.dailyGroups
            val firstItem = initialGroups.first().items.first()

            // Opening detail dialog preserves the exact same dailyGroups list reference and financial totals
            viewModel.openDetail(firstItem)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.dialogState is LedgerDialogState.Detail)
            assertSame(initialGroups, viewModel.uiState.value.dailyGroups)

            // Editing keypad digits and note locally preserves exact ledger calculations
            viewModel.openEdit(firstItem)
            viewModel.onEditKeypadDigit('5')
            viewModel.onEditKeypadBackspace()
            viewModel.updateEditNote("Draft note")
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.dialogState is LedgerDialogState.EditTransaction)
            assertSame(initialGroups, viewModel.uiState.value.dailyGroups)

            // Dismissing dialog and feedback leaves financial outputs bit-for-bit identical
            viewModel.dismissDialog()
            viewModel.dismissFeedback()
            advanceUntilIdle()
            assertEquals(LedgerDialogState.None, viewModel.uiState.value.dialogState)
            assertNull(viewModel.uiState.value.feedbackMessage)
            assertSame(initialGroups, viewModel.uiState.value.dailyGroups)
            assertEquals(6, viewModel.uiState.value.totalItemCount)
            assertEquals(Money(6_500_00L), viewModel.uiState.value.dailyGroups[0].dailyConsumption)
            assertEquals(Money(50_000_00L), viewModel.uiState.value.dailyGroups[1].dailyIncome)

            collectJob.cancel()
        }

    @Test
    fun `stream failure is caught cleanly without crashing and surfaces error feedback`() =
        runTest(mainDispatcherRule.dispatcher) {
            store.failOnObserveTransactions = true
            val viewModel = TransactionsViewModel(
                transactionRepository = transactionRepository,
                accountRepository = accountRepository,
                categoryRepository = categoryRepository,
                timeProvider = store.timeProvider,
                defaultDispatcher = StandardTestDispatcher(testScheduler)
            )
            val collectJob = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isLoading)
            assertEquals(LedgerDialogState.None, state.dialogState)
            assertEquals("Simulated ledger read failure", state.feedbackMessage)

            collectJob.cancel()
        }

    private fun replaceKeypadAmount(viewModel: TransactionsViewModel, text: String) {
        viewModel.onEditKeypadClear()
        for (ch in text) {
            if (ch == '.') {
                viewModel.onEditKeypadDecimalPoint()
            } else {
                viewModel.onEditKeypadDigit(ch)
            }
        }
    }

    class MainDispatcherRule(
        val dispatcher: TestDispatcher = StandardTestDispatcher()
    ) : TestWatcher() {
        override fun starting(description: Description) {
            Dispatchers.setMain(dispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }

    private class InMemoryTransactionsStore(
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
        var failOnObserveTransactions = false
        private var initialSeedCompleted = true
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
                categories.forEach { this@InMemoryTransactionsStore.categories.putIfAbsent(it.id, it) }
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
                if (failOnObserveTransactions) {
                    flow { throw IllegalStateException("Simulated ledger read failure") }
                } else {
                    transactionsFlow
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
                transactions.forEach { this@InMemoryTransactionsStore.transactions[it.id] = it }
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
