package com.argental.finance.ui.screens.onboarding

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.AccountLedgerTotals
import com.argental.finance.data.local.dao.BudgetProfileDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.BudgetProfileEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.BudgetProfileRepository
import com.argental.finance.data.repository.FinancialCyclePreferencesStore
import com.argental.finance.data.repository.PrimaryCurrencyStore
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.BudgetPayFrequency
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var store: InMemoryOnboardingStore
    private lateinit var accountRepository: AccountRepository
    private lateinit var budgetProfileRepository: BudgetProfileRepository
    private lateinit var cyclePrefsStore: FinancialCyclePreferencesStore

    private val dec4Millis = LocalDate.of(2026, 12, 4)
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli() + 43_200_000L

    private val fixedTime = object : TimeProvider {
        override fun currentTimeMillis(): Long = dec4Millis
    }

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        store = InMemoryOnboardingStore()
        accountRepository = AccountRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            primaryCurrencyStore = store.currencyStore,
            timeProvider = fixedTime
        )
        budgetProfileRepository = BudgetProfileRepository(
            transactionRunner = store,
            budgetProfileDao = store.budgetProfileDao,
            timeProvider = fixedTime
        )
        cyclePrefsStore = FinancialCyclePreferencesStore()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `locale currency suggestion maps supported locales and falls back to NGN`() {
        assertEquals(SupportedCurrency.USD, OnboardingViewModel.suggestCurrencyForLocale(Locale.US))
        assertEquals(SupportedCurrency.GBP, OnboardingViewModel.suggestCurrencyForLocale(Locale.UK))
        assertEquals(SupportedCurrency.JPY, OnboardingViewModel.suggestCurrencyForLocale(Locale.JAPAN))
        assertEquals(
            SupportedCurrency.DEFAULT,
            OnboardingViewModel.suggestCurrencyForLocale(Locale("fr", "CH"))
        )
    }

    @Test
    fun `saving onboarding creates initial liquid accounts and budget profile without fake transactions`() =
        runTest(testDispatcher) {
            val viewModel = OnboardingViewModel(
                accountRepository = accountRepository,
                budgetProfileRepository = budgetProfileRepository,
                financialCyclePreferencesStore = cyclePrefsStore,
                timeProvider = fixedTime
            )

            val events = mutableListOf<OnboardingEvent>()
            val collectJob = launch(testDispatcher) {
                viewModel.events.collect { events.add(it) }
            }

            viewModel.selectCurrency(SupportedCurrency.USD)
            viewModel.updateCashAccountName("Pocket Cash")
            viewModel.updateCashOpeningBalance("150.00")
            viewModel.updateBankAccountName("Checking")
            viewModel.updateBankOpeningBalance("2000.00")
            viewModel.selectPayFrequency(BudgetPayFrequency.BIWEEKLY)
            viewModel.updateExpectedIncome("3000.00")
            viewModel.updateFixedCommitments("900.00")
            viewModel.updateSavingsTarget("500.00")

            viewModel.saveAndContinue()

            assertEquals(SupportedCurrency.USD, store.currencyStore.primaryCurrency.value)
            assertEquals(2, store.accounts.size)
            assertTrue(
                store.accounts.values.any {
                    it.type == AccountType.CASH && it.currentBalanceMinorUnits == 150_00L
                }
            )
            assertTrue(
                store.accounts.values.any {
                    it.type == AccountType.BANK && it.currentBalanceMinorUnits == 2000_00L
                }
            )
            assertEquals(0, store.transactions.size)

            val savedProfile = store.budgetProfiles["2026-12"]!!
            assertEquals(3000_00L, savedProfile.expectedMonthlyIncomeMinorUnits)
            assertEquals(900_00L, savedProfile.committedFixedBillsMinorUnits)
            assertEquals(500_00L, savedProfile.monthlySavingsTargetMinorUnits)
            assertEquals(BudgetPayFrequency.BIWEEKLY, cyclePrefsStore.preferences.value.payFrequency)
            assertTrue(cyclePrefsStore.preferences.value.onboardingCompletedOrDismissed)
            assertEquals(listOf(OnboardingEvent.Completed), events)

            collectJob.cancel()
        }

    @Test
    fun `existing accounts lock currency and skip onboarding creates no fictional data`() =
        runTest(testDispatcher) {
            store.currencyStore.setPrimaryCurrency(SupportedCurrency.GBP)
            store.accounts["acc-1"] = AccountEntity(
                id = "acc-1",
                name = "Existing Bank",
                type = AccountType.BANK,
                currencyCode = "GBP",
                openingBalanceMinorUnits = 500_00L,
                currentBalanceMinorUnits = 500_00L,
                createdAtEpochMillis = 100L,
                updatedAtEpochMillis = 100L
            )

            val viewModel = OnboardingViewModel(
                accountRepository = accountRepository,
                budgetProfileRepository = budgetProfileRepository,
                financialCyclePreferencesStore = cyclePrefsStore,
                timeProvider = fixedTime
            )

            val initialState = viewModel.uiState.value
            assertTrue(initialState.hasExistingAccounts)
            assertFalse(initialState.canChangeCurrency)
            assertEquals(SupportedCurrency.GBP, initialState.selectedCurrency)

            viewModel.selectCurrency(SupportedCurrency.USD)
            assertEquals(SupportedCurrency.GBP, viewModel.uiState.value.selectedCurrency)

            viewModel.skipSetup()
            assertEquals(1, store.accounts.size)
            assertEquals(0, store.transactions.size)
            assertNull(store.budgetProfiles["2026-12"])
            assertTrue(cyclePrefsStore.preferences.value.onboardingCompletedOrDismissed)
        }

    private class InMemoryOnboardingStore : TransactionRunner {
        val accounts = linkedMapOf<String, AccountEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        val ledgerEntries = linkedMapOf<String, LedgerEntryEntity>()
        val reconciliations = linkedMapOf<String, ReconciliationRecordEntity>()
        val budgetProfiles = linkedMapOf<String, BudgetProfileEntity>()

        private val accountsFlow = MutableStateFlow<List<AccountEntity>>(emptyList())
        private val budgetProfilesFlow = MutableStateFlow<Map<String, BudgetProfileEntity>>(emptyMap())

        val currencyStore = object : PrimaryCurrencyStore {
            private val state = MutableStateFlow(SupportedCurrency.DEFAULT)
            override val primaryCurrency: StateFlow<SupportedCurrency> = state.asStateFlow()
            override fun setPrimaryCurrency(currency: SupportedCurrency) {
                state.value = currency
            }
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val result = block()
            accountsFlow.value = accounts.values.toList()
            budgetProfilesFlow.value = budgetProfiles.toMap()
            return result
        }

        val accountDao = object : AccountDao {
            override fun observeActiveAccounts(): Flow<List<AccountEntity>> {
                accountsFlow.value = accounts.values.toList()
                return accountsFlow.map { list -> list.filter { !it.isArchived } }
            }

            override fun observeAllAccounts(): Flow<List<AccountEntity>> {
                accountsFlow.value = accounts.values.toList()
                return accountsFlow
            }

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

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override suspend fun getTransactionById(transactionId: String): TransactionEntity? = null
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> = emptyList()
            override suspend fun getAllTransactions(): List<TransactionEntity> = emptyList()
            override suspend fun getTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override suspend fun countTransactionsForAccount(accountId: String): Int = 0
            override suspend fun countTransactionsForCategory(categoryId: String): Int = 0
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int = 0
            override suspend fun insertTransaction(transaction: TransactionEntity) = Unit
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) = Unit
            override suspend fun updateTransaction(transaction: TransactionEntity) = Unit
            override suspend fun deleteTransactionById(transactionId: String) = Unit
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
    }
}
