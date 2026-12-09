package com.argental.finance.data.repository

import com.argental.finance.core.money.Money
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
import com.argental.finance.domain.accounting.AccountingResult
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AccountRepositoryTest {

    private lateinit var store: InMemoryAccountStore
    private lateinit var currencyStore: FakePrimaryCurrencyStore
    private lateinit var accountRepository: AccountRepository
    private lateinit var transactionRepository: TransactionRepository

    @Before
    fun setup() {
        store = InMemoryAccountStore()
        currencyStore = FakePrimaryCurrencyStore()
        store.categories["cat-food"] = CategoryEntity(
            id = "cat-food",
            name = "Food",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
        )

        var tick = LocalDate.ofEpochDay(20_020L)
            .atStartOfDay(ZoneId.systemDefault())
            .plusHours(12)
            .toInstant()
            .toEpochMilli()
        val timeProvider = object : TimeProvider {
            override fun currentTimeMillis(): Long {
                tick += 5L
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
            timeProvider = timeProvider
        )
        transactionRepository = TransactionRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            timeProvider = timeProvider
        )
    }

    @Test
    fun `creates all five account types in default NGN and computes position summary`() = runTest {
        val cash = (accountRepository.createAccount("Wallet", AccountType.CASH, 10_000_00L) as AccountActionResult.Success).value
        val bank = (accountRepository.createAccount("Zenith", AccountType.BANK, 100_000_00L) as AccountActionResult.Success).value
        val momo = (accountRepository.createAccount("OPay", AccountType.MOBILE_MONEY, 25_000_00L) as AccountActionResult.Success).value
        val credit = (accountRepository.createAccount("Visa Credit", AccountType.CREDIT, 15_000_00L) as AccountActionResult.Success).value
        val loan = (accountRepository.createAccount("Car Loan", AccountType.DEBT_LIABILITY, 40_000_00L) as AccountActionResult.Success).value

        assertEquals("NGN", cash.currencyCode)
        assertEquals("NGN", bank.currencyCode)
        assertEquals("NGN", momo.currencyCode)
        assertEquals("NGN", credit.currencyCode)
        assertEquals("NGN", loan.currencyCode)

        val summary = accountRepository.observeActivePositionSummary().first()
        assertEquals(Money(135_000_00L), summary.liquidCash)
        assertEquals(Money(135_000_00L), summary.totalAssets)
        assertEquals(Money(55_000_00L), summary.totalLiabilities)
        assertEquals(Money(80_000_00L), summary.netWorth)
    }

    @Test
    fun `supports selecting primary currency before accounts exist and locks it afterward`() = runTest {
        val changeResult = accountRepository.setPrimaryCurrency(SupportedCurrency.JPY)
        assertEquals(SupportedCurrency.JPY, (changeResult as AccountActionResult.Success).value)
        assertEquals(SupportedCurrency.JPY, accountRepository.observePrimaryCurrency().value)

        val account = (accountRepository.createAccount("Yen Wallet", AccountType.CASH, 50_000L) as AccountActionResult.Success).value
        assertEquals("JPY", account.currencyCode)

        val lockedResult = accountRepository.setPrimaryCurrency(SupportedCurrency.USD)
        assertEquals(
            AccountActionError.CurrencyLockedWithExistingAccounts,
            (lockedResult as AccountActionResult.Failure).error
        )
        assertEquals(SupportedCurrency.JPY, accountRepository.observePrimaryCurrency().value)
    }

    @Test
    fun `rejects blank duplicate and negative opening balance accounts`() = runTest {
        val blank = accountRepository.createAccount("   ", AccountType.CASH, 0L)
        assertEquals(AccountActionError.BlankName, (blank as AccountActionResult.Failure).error)

        val negative = accountRepository.createAccount("Cash", AccountType.CASH, -1L)
        assertEquals(
            AccountActionError.NegativeOpeningBalance,
            (negative as AccountActionResult.Failure).error
        )

        assertTrue(accountRepository.createAccount("GTBank", AccountType.BANK, 50_000L) is AccountActionResult.Success)
        val duplicate = accountRepository.createAccount(" gtbank ", AccountType.MOBILE_MONEY, 0L)
        assertTrue((duplicate as AccountActionResult.Failure).error is AccountActionError.DuplicateName)
    }

    @Test
    fun `rename and archive preserve balances and exclude archived accounts from active position`() = runTest {
        val bank = (accountRepository.createAccount("Main Bank", AccountType.BANK, 80_000_00L) as AccountActionResult.Success).value
        val cash = (accountRepository.createAccount("Cash", AccountType.CASH, 20_000_00L) as AccountActionResult.Success).value

        val txResult = transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 5_000_00L,
                sourceAccountId = bank.id,
                categoryId = "cat-food",
                occurredDateEpochDay = 20_000L
            )
        )
        assertTrue(txResult is AccountingResult.Success)

        val renamed = (accountRepository.renameAccount(bank.id, "Savings Bank") as AccountActionResult.Success).value
        assertEquals("Savings Bank", renamed.name)
        assertEquals(80_000_00L, renamed.openingBalanceMinorUnits)
        assertEquals(75_000_00L, renamed.currentBalanceMinorUnits)

        assertTrue(accountRepository.setArchived(bank.id, true) is AccountActionResult.Success)
        val archivedSummary = accountRepository.observeActivePositionSummary().first()
        assertEquals(Money(20_000_00L), archivedSummary.liquidCash)
        assertEquals(Money(20_000_00L), archivedSummary.netWorth)
        assertEquals(75_000_00L, store.accounts.getValue(bank.id).currentBalanceMinorUnits)

        assertTrue(accountRepository.setArchived(bank.id, false) is AccountActionResult.Success)
        val restoredSummary = accountRepository.observeActivePositionSummary().first()
        assertEquals(Money(95_000_00L), restoredSummary.liquidCash)
        assertEquals(Money(95_000_00L), restoredSummary.netWorth)
        assertEquals(1, store.ledgerEntries.values.count { it.accountId == bank.id })
        assertEquals(cash.id, store.accounts.getValue(cash.id).id)
    }

    @Test
    fun `prevents deletion when account has transaction or ledger history`() = runTest {
        val unused = (accountRepository.createAccount("Temp Cash", AccountType.CASH, 0L) as AccountActionResult.Success).value
        val used = (accountRepository.createAccount("Used Bank", AccountType.BANK, 50_000_00L) as AccountActionResult.Success).value

        assertTrue(accountRepository.deleteUnusedAccount(unused.id) is AccountActionResult.Success)
        assertEquals(1, store.accounts.size)

        val txResult = transactionRepository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 1_000_00L,
                sourceAccountId = used.id,
                categoryId = "cat-food",
                occurredDateEpochDay = 20_000L
            )
        )
        assertTrue(txResult is AccountingResult.Success)

        val deleteUsed = accountRepository.deleteUnusedAccount(used.id)
        assertTrue((deleteUsed as AccountActionResult.Failure).error is AccountActionError.AccountHasHistory)
        assertEquals(1, store.accounts.size)
    }

    private class FakePrimaryCurrencyStore : PrimaryCurrencyStore {
        private val state = MutableStateFlow(SupportedCurrency.DEFAULT)
        override val primaryCurrency: StateFlow<SupportedCurrency> = state.asStateFlow()
        override fun setPrimaryCurrency(currency: SupportedCurrency) {
            state.value = currency
        }
    }

    private class InMemoryAccountStore : TransactionRunner {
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

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val result = block()
            accountsFlow.value = accounts.values.toList()
            categoriesFlow.value = categories.values.toList()
            transactionsFlow.value = transactions.values.toList()
            ledgerFlow.value = ledgerEntries.values.toList()
            reconciliationsFlow.value = reconciliations.values.toList()
            return result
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
            override suspend fun deleteCategoryById(categoryId: String) {
                categories.remove(categoryId)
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
            override suspend fun countTransactionsForAccount(accountId: String): Int =
                transactions.values.count { it.sourceAccountId == accountId || it.destinationAccountId == accountId }
            override suspend fun countTransactionsForCategory(categoryId: String): Int = 0
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int = 0
            override suspend fun insertTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {}
            override suspend fun updateTransaction(transaction: TransactionEntity) { transactions[transaction.id] = transaction }
            override suspend fun deleteTransactionById(transactionId: String) { transactions.remove(transactionId) }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {}
        }

        val ledgerEntryDao = object : LedgerEntryDao {
            override suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.transactionId == transactionId }
            override suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity> =
                ledgerEntries.values.filter { it.accountId == accountId }
            override fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>> = ledgerFlow
            override suspend fun insertEntries(entries: List<LedgerEntryEntity>) {
                entries.forEach { ledgerEntries[it.id] = it }
            }
            override suspend fun deleteEntriesForTransaction(transactionId: String) {}
            override suspend fun getAccountLedgerTotals(accountId: String): AccountLedgerTotals {
                var debits = 0L
                var credits = 0L
                for (entry in ledgerEntries.values) {
                    if (entry.accountId != accountId) continue
                    if (entry.direction == LedgerDirection.DEBIT) debits += entry.amountMinorUnits
                    else credits += entry.amountMinorUnits
                }
                return AccountLedgerTotals(debits, credits)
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
    }
}
