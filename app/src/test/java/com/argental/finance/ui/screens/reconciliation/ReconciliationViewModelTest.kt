package com.argental.finance.ui.screens.reconciliation

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.AccountLedgerTotals
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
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
import org.junit.After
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
class ReconciliationViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: InMemoryReconciliationStore
    private lateinit var accountRepository: AccountRepository
    private lateinit var transactionRepository: TransactionRepository

    private val bankId = "acc-bank"
    private val creditId = "acc-credit"
    private val loanId = "acc-loan"
    private val todayDay = 20_020L

    @Before
    fun setup() {
        store = InMemoryReconciliationStore(todayDay)
        store.accounts[bankId] = AccountEntity(
            id = bankId,
            name = "Main Bank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 100_000_00L,
            currentBalanceMinorUnits = 100_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[creditId] = AccountEntity(
            id = creditId,
            name = "Credit Card",
            type = AccountType.CREDIT,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 30_000_00L,
            currentBalanceMinorUnits = 30_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.accounts[loanId] = AccountEntity(
            id = loanId,
            name = "Personal Loan",
            type = AccountType.DEBT_LIABILITY,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 50_000_00L,
            currentBalanceMinorUnits = 50_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )
        store.emitAll()

        accountRepository = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = store.currencyStore,
            timeProvider = store.timeProvider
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

    @Test
    fun `discrepancy reasons enforce account type and difference direction rules and hide options on zero diff`() =
        runTest {
            val viewModel = ReconciliationViewModel(
                accountRepository = accountRepository,
                transactionRepository = transactionRepository,
                timeProvider = store.timeProvider
            )
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }

            // 1. Asset account with negative difference: outgoing explanations only, no MISSING_INCOME
            viewModel.selectAccount(store.accounts.getValue(bankId))
            viewModel.updateActualBalanceInput("90000")
            val assetNegativeReasons = viewModel.uiState.value.availableDiscrepancyReasons
            assertFalse(ReconciliationReason.MISSING_INCOME in assetNegativeReasons)
            assertTrue(ReconciliationReason.MISSING_EXPENSE_OR_FEE in assetNegativeReasons)
            assertTrue(ReconciliationReason.MISSING_TRANSFER in assetNegativeReasons)
            assertTrue(ReconciliationReason.MISSING_DEBT_PRINCIPAL in assetNegativeReasons)
            assertTrue(ReconciliationReason.INCORRECT_PREVIOUS_ENTRY in assetNegativeReasons)
            assertTrue(ReconciliationReason.UNIDENTIFIED_DIFFERENCE in assetNegativeReasons)

            viewModel.selectReason(ReconciliationReason.MISSING_INCOME)
            assertNull(viewModel.uiState.value.selectedReason)
            assertNotNull(viewModel.uiState.value.errorMessage)

            // 2. Asset account with positive difference: incoming explanations only
            viewModel.updateActualBalanceInput("110000")
            val assetPositiveReasons = viewModel.uiState.value.availableDiscrepancyReasons
            assertTrue(ReconciliationReason.MISSING_INCOME in assetPositiveReasons)
            assertTrue(ReconciliationReason.MISSING_TRANSFER in assetPositiveReasons)
            assertTrue(ReconciliationReason.INCORRECT_PREVIOUS_ENTRY in assetPositiveReasons)
            assertFalse(ReconciliationReason.MISSING_EXPENSE_OR_FEE in assetPositiveReasons)
            assertFalse(ReconciliationReason.MISSING_DEBT_PRINCIPAL in assetPositiveReasons)

            viewModel.selectReason(ReconciliationReason.MISSING_EXPENSE_OR_FEE)
            assertNull(viewModel.uiState.value.selectedReason)
            assertNotNull(viewModel.uiState.value.errorMessage)

            // 3. Zero difference: no discrepancy reasons offered
            viewModel.updateActualBalanceInput("100000")
            assertTrue(viewModel.uiState.value.isBalanceMatched)
            assertTrue(viewModel.uiState.value.availableDiscrepancyReasons.isEmpty())
            assertEquals(ReconciliationReason.BALANCE_MATCHED, viewModel.uiState.value.selectedReason)

            viewModel.selectReason(ReconciliationReason.UNIDENTIFIED_DIFFERENCE)
            assertEquals(ReconciliationReason.BALANCE_MATCHED, viewModel.uiState.value.selectedReason)
            assertNotNull(viewModel.uiState.value.errorMessage)

            // 4. Credit liability with positive difference: missing credit expense/charge allowed
            viewModel.selectAccount(store.accounts.getValue(creditId))
            viewModel.updateActualBalanceInput("35000")
            val creditPositiveReasons = viewModel.uiState.value.availableDiscrepancyReasons
            assertEquals(
                listOf(
                    ReconciliationReason.MISSING_EXPENSE_OR_FEE,
                    ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                    ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                    ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                ),
                creditPositiveReasons
            )

            // 5. Credit liability with negative difference: missing debt principal repayment allowed
            viewModel.updateActualBalanceInput("22000")
            val creditNegativeReasons = viewModel.uiState.value.availableDiscrepancyReasons
            assertEquals(
                listOf(
                    ReconciliationReason.MISSING_DEBT_PRINCIPAL,
                    ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                    ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                    ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                ),
                creditNegativeReasons
            )

            // 6. Debt liability with negative vs positive difference
            viewModel.selectAccount(store.accounts.getValue(loanId))
            viewModel.updateActualBalanceInput("42000")
            assertEquals(
                listOf(
                    ReconciliationReason.MISSING_DEBT_PRINCIPAL,
                    ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                    ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                    ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                ),
                viewModel.uiState.value.availableDiscrepancyReasons
            )

            viewModel.updateActualBalanceInput("55000")
            assertEquals(
                listOf(
                    ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                    ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                ),
                viewModel.uiState.value.availableDiscrepancyReasons
            )

            collectJob.cancel()
        }

    @Test
    fun `changing discrepancy direction clears incompatible selected reason and preserves review entry navigation`() =
        runTest {
            val viewModel = ReconciliationViewModel(
                accountRepository = accountRepository,
                transactionRepository = transactionRepository,
                timeProvider = store.timeProvider
            )
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }

            viewModel.selectAccount(store.accounts.getValue(bankId))
            viewModel.updateActualBalanceInput("105000")
            viewModel.selectReason(ReconciliationReason.MISSING_INCOME)
            assertEquals(ReconciliationReason.MISSING_INCOME, viewModel.uiState.value.selectedReason)

            // Flipping to negative discrepancy clears MISSING_INCOME so it cannot be resurrected
            viewModel.updateActualBalanceInput("95000")
            assertNull(viewModel.uiState.value.selectedReason)
            viewModel.updateActualBalanceInput("105000")
            assertNull(viewModel.uiState.value.selectedReason)

            // INCORRECT_PREVIOUS_ENTRY navigates to Transactions filtered for the account
            viewModel.selectReason(ReconciliationReason.INCORRECT_PREVIOUS_ENTRY)
            viewModel.proceedWithKnownReason()
            assertEquals(
                ReconciliationNavigationAction.OpenTransactionsForAccount(bankId),
                viewModel.uiState.value.pendingNavigation
            )

            collectJob.cancel()
        }

    @Test
    fun `proceedWithKnownReason preserves selected effectiveDateEpochDay across asset and liability flows`() =
        runTest {
            val viewModel = ReconciliationViewModel(
                accountRepository = accountRepository,
                transactionRepository = transactionRepository,
                timeProvider = store.timeProvider
            )
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }

            val chosenDate = todayDay - 5L
            viewModel.setEffectiveDateEpochDay(chosenDate)

            // Asset negative -> Expense with chosenDate
            viewModel.selectAccount(store.accounts.getValue(bankId))
            viewModel.updateActualBalanceInput("95000")
            viewModel.selectReason(ReconciliationReason.MISSING_EXPENSE_OR_FEE)
            viewModel.proceedWithKnownReason()
            assertEquals(
                ReconciliationNavigationAction.OpenQuickAdd(
                    flowType = FlowType.EXPENSE,
                    sourceAccountId = bankId,
                    destinationAccountId = null,
                    amountMinorUnits = 5_000_00L,
                    occurredDateEpochDay = chosenDate
                ),
                viewModel.uiState.value.pendingNavigation
            )
            viewModel.consumeNavigationAction()

            // Credit positive -> Credit Expense with chosenDate
            viewModel.selectAccount(store.accounts.getValue(creditId))
            viewModel.updateActualBalanceInput("35000")
            viewModel.selectReason(ReconciliationReason.MISSING_EXPENSE_OR_FEE)
            viewModel.proceedWithKnownReason()
            assertEquals(
                ReconciliationNavigationAction.OpenQuickAdd(
                    flowType = FlowType.EXPENSE,
                    sourceAccountId = creditId,
                    destinationAccountId = null,
                    amountMinorUnits = 5_000_00L,
                    occurredDateEpochDay = chosenDate
                ),
                viewModel.uiState.value.pendingNavigation
            )
            viewModel.consumeNavigationAction()

            // Debt liability negative -> Debt Principal Repayment with chosenDate
            viewModel.selectAccount(store.accounts.getValue(loanId))
            viewModel.updateActualBalanceInput("42000")
            viewModel.selectReason(ReconciliationReason.MISSING_DEBT_PRINCIPAL)
            viewModel.proceedWithKnownReason()
            assertEquals(
                ReconciliationNavigationAction.OpenQuickAdd(
                    flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                    sourceAccountId = null,
                    destinationAccountId = loanId,
                    amountMinorUnits = 8_000_00L,
                    occurredDateEpochDay = chosenDate
                ),
                viewModel.uiState.value.pendingNavigation
            )

            collectJob.cancel()
        }

    @Test
    fun `reconciliation history in uiState retains distinct pre-reconciliation recorded balance actual balance and discrepancy`() =
        runTest {
            val viewModel = ReconciliationViewModel(
                accountRepository = accountRepository,
                transactionRepository = transactionRepository,
                timeProvider = store.timeProvider
            )
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }

            viewModel.selectAccount(store.accounts.getValue(bankId))
            viewModel.updateActualBalanceInput("92500")
            viewModel.selectReason(ReconciliationReason.UNIDENTIFIED_DIFFERENCE)
            viewModel.updateNote("Statement check")
            viewModel.openReviewConfirmation()
            viewModel.confirmAdjustmentFromReview()

            val history = viewModel.uiState.value.selectedAccountHistory
            assertEquals(1, history.size)
            val record = history.single()
            assertEquals(100_000_00L, record.calculatedBalanceMinorUnits)
            assertEquals(92_500_00L, record.actualBalanceMinorUnits)
            assertEquals(-7_500_00L, record.discrepancyMinorUnits)
            assertEquals(ReconciliationStatus.ADJUSTMENT_POSTED, record.status)
            assertEquals(92_500_00L, viewModel.uiState.value.selectedAccount?.currentBalanceMinorUnits)

            // Reversing restores account balance while preserving original recorded vs actual values
            viewModel.requestReversal(record)
            viewModel.confirmReversal()

            val updatedHistory = viewModel.uiState.value.selectedAccountHistory
            assertEquals(1, updatedHistory.size)
            val reversedRecord = updatedHistory.single()
            assertEquals(ReconciliationStatus.REVERSED, reversedRecord.status)
            assertEquals(100_000_00L, reversedRecord.calculatedBalanceMinorUnits)
            assertEquals(92_500_00L, reversedRecord.actualBalanceMinorUnits)
            assertEquals(-7_500_00L, reversedRecord.discrepancyMinorUnits)
            assertEquals(100_000_00L, viewModel.uiState.value.selectedAccount?.currentBalanceMinorUnits)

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

    private class InMemoryReconciliationStore(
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

        private var nowMillis = LocalDate.ofEpochDay(initialEpochDay)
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
            override suspend fun deleteAccountById(accountId: String) { accounts.remove(accountId) }
        }

        val categoryDao = object : CategoryDao {
            override fun observeActiveCategories(): Flow<List<CategoryEntity>> = categoriesFlow
            override fun observeAllCategories(): Flow<List<CategoryEntity>> = categoriesFlow
            override fun observeByFlowType(flowType: FlowType): Flow<List<CategoryEntity>> = categoriesFlow
            override suspend fun getCategoryById(categoryId: String): CategoryEntity? = categories[categoryId]
            override suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity> = emptyList()
            override suspend fun getCategoryCount(): Int = categories.size
            override suspend fun insertCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun insertCategories(categories: List<CategoryEntity>) {}
            override suspend fun updateCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) {}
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
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> =
                transactions.values.filter { it.linkedGroupId == linkedGroupId }
            override suspend fun getAllTransactions(): List<TransactionEntity> = transactions.values.toList()
            override suspend fun getTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override suspend fun countTransactionsForAccount(accountId: String): Int =
                transactions.values.count { it.sourceAccountId == accountId || it.destinationAccountId == accountId }
            override suspend fun countTransactionsForCategory(categoryId: String): Int = 0
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {}
            override suspend fun updateTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun deleteTransactionById(transactionId: String) {
                transactions.remove(transactionId)
                ledgerEntryDao.deleteEntriesForTransaction(transactionId)
            }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {}
        }

        val reconciliationDao = object : ReconciliationDao {
            override fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list ->
                    list.filter { it.accountId == accountId }.sortedByDescending { it.reconciledAtEpochMillis }
                }
            override fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list -> list.sortedByDescending { it.reconciledAtEpochMillis } }
            override suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity? = reconciliations[recordId]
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
    }
}
