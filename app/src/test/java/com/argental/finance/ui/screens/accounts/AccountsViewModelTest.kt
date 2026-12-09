package com.argental.finance.ui.screens.accounts

import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.AccountLedgerTotals
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountsViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var store: FakeAccountsStore
    private lateinit var viewModel: AccountsViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        store = FakeAccountsStore()
        val repository = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = store.currencyStore,
            timeProvider = TimeProviderImpl()
        )
        viewModel = AccountsViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `currency selection works before accounts exist and locks after first account`() = runTest {
        val collector = launch(testDispatcher) { viewModel.uiState.collect {} }

        assertEquals(SupportedCurrency.NGN, viewModel.uiState.value.primaryCurrency)
        assertTrue(viewModel.uiState.value.canChangePrimaryCurrency)

        viewModel.openCurrencySelector()
        assertEquals(AccountDialogState.SelectPrimaryCurrency, viewModel.uiState.value.dialogState)
        viewModel.selectPrimaryCurrency(SupportedCurrency.USD)
        assertEquals(SupportedCurrency.USD, viewModel.uiState.value.primaryCurrency)

        viewModel.openCreateDialog()
        viewModel.updateCreateName("Checking")
        viewModel.updateCreateType(AccountType.BANK)
        viewModel.updateCreateOpeningBalance("250.50")
        viewModel.submitCreateAccount()

        assertEquals(1, viewModel.uiState.value.assetAccounts.size)
        assertEquals(Money(25_050L), viewModel.uiState.value.positionSummary.liquidCash)
        assertFalse(viewModel.uiState.value.canChangePrimaryCurrency)

        viewModel.openCurrencySelector()
        assertNotNull(viewModel.uiState.value.feedbackMessage)

        collector.cancel()
    }

    @Test
    fun `invalid opening balance shows inline dialog error and creates no account`() = runTest {
        val collector = launch(testDispatcher) { viewModel.uiState.collect {} }

        viewModel.openCreateDialog()
        viewModel.updateCreateName("Wallet")
        viewModel.updateCreateType(AccountType.CASH)
        viewModel.updateCreateOpeningBalance("10.999")
        viewModel.submitCreateAccount()

        val dialog = viewModel.uiState.value.dialogState as AccountDialogState.CreateAccount
        assertNotNull(dialog.errorMessage)
        assertTrue(viewModel.uiState.value.assetAccounts.isEmpty())

        collector.cancel()
    }

    @Test
    fun `groups assets and liabilities and blocks deletion when account has history`() = runTest {
        val collector = launch(testDispatcher) { viewModel.uiState.collect {} }

        viewModel.openCreateDialog()
        viewModel.updateCreateName("Main Bank")
        viewModel.updateCreateType(AccountType.BANK)
        viewModel.updateCreateOpeningBalance("1000")
        viewModel.submitCreateAccount()

        viewModel.openCreateDialog()
        viewModel.updateCreateName("Credit Line")
        viewModel.updateCreateType(AccountType.CREDIT)
        viewModel.updateCreateOpeningBalance("250")
        viewModel.submitCreateAccount()

        assertEquals(1, viewModel.uiState.value.assetAccounts.size)
        assertEquals(1, viewModel.uiState.value.liabilityAccounts.size)
        assertEquals(Money(75_000L), viewModel.uiState.value.positionSummary.netWorth)

        val bank = viewModel.uiState.value.assetAccounts.first()
        store.transactions["tx-1"] = TransactionEntity(
            id = "tx-1",
            flowType = FlowType.EXPENSE,
            amountMinorUnits = 5_000L,
            sourceAccountId = bank.id,
            occurredDateEpochDay = 20_000L,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L
        )

        viewModel.requestDeleteAccount(bank)
        viewModel.confirmDeleteAccount()

        assertNotNull(viewModel.uiState.value.feedbackMessage)
        assertEquals(1, viewModel.uiState.value.assetAccounts.size)

        viewModel.setAccountArchived(bank.id, true)
        assertTrue(viewModel.uiState.value.assetAccounts.isEmpty())
        assertEquals(1, viewModel.uiState.value.archivedAccounts.size)

        collector.cancel()
    }

    private class TimeProviderImpl : TimeProvider {
        private var now = 1_000L
        override fun currentTimeMillis(): Long {
            now += 10L
            return now
        }
    }

    private class FakeAccountsStore : TransactionRunner {
        val accounts = linkedMapOf<String, AccountEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())

        val currencyStore = object : PrimaryCurrencyStore {
            private val state = MutableStateFlow(SupportedCurrency.DEFAULT)
            override val primaryCurrency: StateFlow<SupportedCurrency> = state.asStateFlow()
            override fun setPrimaryCurrency(currency: SupportedCurrency) {
                state.value = currency
            }
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val res = block()
            accountsFlow.value = accounts.values.toList()
            return res
        }

        val accountDao = object : AccountDao {
            override fun observeActiveAccounts(): Flow<List<AccountEntity>> =
                accountsFlow.map { list -> list.filter { !it.isArchived }.sortedBy { it.name } }
            override fun observeAllAccounts(): Flow<List<AccountEntity>> =
                accountsFlow.map { list -> list.sortedWith(compareBy<AccountEntity> { it.isArchived }.thenBy { it.name }) }
            override fun observeAccountById(accountId: String): Flow<AccountEntity?> =
                accountsFlow.map { list -> list.firstOrNull { it.id == accountId } }
            override suspend fun getAccountById(accountId: String): AccountEntity? = accounts[accountId]
            override suspend fun getAllAccounts(): List<AccountEntity> = accounts.values.toList()
            override suspend fun insertAccount(account: AccountEntity) { accounts[account.id] = account }
            override suspend fun updateAccount(account: AccountEntity) { accounts[account.id] = account }
            override suspend fun updateBalance(accountId: String, newBalanceMinorUnits: Long, updatedAtEpochMillis: Long) {}
            override suspend fun applyBalanceDelta(accountId: String, deltaMinorUnits: Long, updatedAtEpochMillis: Long) {}
            override suspend fun updateReconciliationMetadata(
                accountId: String,
                reconciledAtEpochMillis: Long?,
                reconciledBalanceMinorUnits: Long?,
                updatedAtEpochMillis: Long
            ) {}
            override suspend fun setArchived(accountId: String, isArchived: Boolean, updatedAtEpochMillis: Long) {
                val cur = accounts.getValue(accountId)
                accounts[accountId] = cur.copy(isArchived = isArchived, updatedAtEpochMillis = updatedAtEpochMillis)
            }
            override suspend fun deleteAccountById(accountId: String) { accounts.remove(accountId) }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override suspend fun getTransactionById(transactionId: String): TransactionEntity? = transactions[transactionId]
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> = emptyList()
            override suspend fun getAllTransactions(): List<TransactionEntity> = transactions.values.toList()
            override suspend fun getTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override suspend fun countTransactionsForAccount(accountId: String): Int =
                transactions.values.count { it.sourceAccountId == accountId || it.destinationAccountId == accountId }
            override suspend fun countTransactionsForCategory(categoryId: String): Int = 0
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int = 0
            override suspend fun insertTransaction(transaction: TransactionEntity) {}
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {}
            override suspend fun updateTransaction(transaction: TransactionEntity) {}
            override suspend fun deleteTransactionById(transactionId: String) {}
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {}
        }

        val ledgerEntryDao = object : LedgerEntryDao {
            override suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity> = emptyList()
            override suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity> = emptyList()
            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> = MutableStateFlow(emptyList())
            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) {}
            override suspend fun deleteEntriesForTransaction(transactionId: String) {}
            override suspend fun getAccountLedgerTotals(accountId: String): AccountLedgerTotals = AccountLedgerTotals(0L, 0L)
        }

        val reconciliationDao = object : ReconciliationDao {
            override fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>> = MutableStateFlow(emptyList())
            override fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> = MutableStateFlow(emptyList())
            override suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity? = null
            override suspend fun getReconciliationByAdjustmentTransactionId(transactionId: String): ReconciliationRecordEntity? = null
            override suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity? = null
            override suspend fun getLatestActiveReconciliationForAccount(accountId: String): ReconciliationRecordEntity? = null
            override suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity) {}
            override suspend fun markReconciliationReversed(
                recordId: String,
                reversedAtEpochMillis: Long,
                reversalTransactionId: String
            ): Int = 0
        }
    }
}
