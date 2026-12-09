package com.argental.finance.data.repository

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
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TransactionRepositoryTest {

    private lateinit var store: InMemoryLedgerStore
    private lateinit var repository: TransactionRepository

    private val bankId = "acc-bank"
    private val cashId = "acc-cash"
    private val creditId = "acc-credit"
    private val loanId = "acc-loan"
    private val salaryCategoryId = "cat-salary"
    private val foodCategoryId = "cat-food"
    private val transportCategoryId = "cat-transport"
    private val interestCategoryId = "cat-interest"

    @Before
    fun setup() {
        store = InMemoryLedgerStore()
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
            name = "Term Loan",
            type = AccountType.DEBT_LIABILITY,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 50_000_00L,
            currentBalanceMinorUnits = 50_000_00L,
            createdAtEpochMillis = 100L,
            updatedAtEpochMillis = 100L
        )

        store.categories[salaryCategoryId] = CategoryEntity(
            id = salaryCategoryId,
            name = "Salary",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null
        )
        store.categories[foodCategoryId] = CategoryEntity(
            id = foodCategoryId,
            name = "Groceries",
            parentCategoryId = "cat-food-parent",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
        )
        store.categories[transportCategoryId] = CategoryEntity(
            id = transportCategoryId,
            name = "Transport",
            parentCategoryId = "cat-transport-parent",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
        )
        store.categories[interestCategoryId] = CategoryEntity(
            id = interestCategoryId,
            name = "Loan Interest",
            parentCategoryId = "cat-debt-parent",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED
        )

        var tick = LocalDate.ofEpochDay(20_020L)
            .atStartOfDay(ZoneId.systemDefault())
            .plusHours(12)
            .toInstant()
            .toEpochMilli()
        val fakeTime = object : TimeProvider {
            override fun currentTimeMillis(): Long {
                tick += 10L
                return tick
            }
        }

        repository = TransactionRepository(
            transactionRunner = store,
            accountDao = store.accountDao,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            ledgerEntryDao = store.ledgerEntryDao,
            reconciliationDao = store.reconciliationDao,
            timeProvider = fakeTime
        )
    }

    @Test
    fun `create edit duplicate and delete maintain zero ledger drift`() = runTest {
        val incomeRes = repository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.INCOME,
                amountMinorUnits = 80_000_00L,
                sourceAccountId = bankId,
                categoryId = salaryCategoryId,
                occurredDateEpochDay = 20_000L,
                note = "Monthly salary"
            )
        )
        val incomeTx = (incomeRes as AccountingResult.Success).value
        assertEquals(180_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

        val expenseRes = repository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 15_000_00L,
                sourceAccountId = bankId,
                categoryId = foodCategoryId,
                occurredDateEpochDay = 20_001L,
                note = "Market run"
            )
        )
        val expenseTx = (expenseRes as AccountingResult.Success).value
        assertEquals(165_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

        // Edit expense: switch payment account from Bank to Cash and change amount to 5,000 NGN
        val editRes = repository.editTransaction(
            transactionId = expenseTx.id,
            updatedDraft = TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 5_000_00L,
                sourceAccountId = cashId,
                categoryId = transportCategoryId,
                occurredDateEpochDay = 20_002L,
                note = "Fuel"
            )
        )
        assertTrue(editRes is AccountingResult.Success)
        assertEquals(180_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(15_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(2, store.ledgerEntries.values.count { it.transactionId == expenseTx.id })

        // Duplicate edited transaction onto a new date
        val dupRes = repository.duplicateTransaction(expenseTx.id, targetDateEpochDay = 20_003L)
        val dupTx = (dupRes as AccountingResult.Success).value
        assertEquals(10_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)

        // Delete original and duplicated expenses; bank and cash must match post-income state
        assertTrue(repository.deleteTransaction(expenseTx.id) is AccountingResult.Success)
        assertTrue(repository.deleteTransaction(dupTx.id) is AccountingResult.Success)
        assertEquals(20_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(180_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)

        // Delete income; all balances return to exact opening balances
        assertTrue(repository.deleteTransaction(incomeTx.id) is AccountingResult.Success)
        assertEquals(100_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(0, store.ledgerEntries.size)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })
    }

    @Test
    fun `split debt payment edit duplicate and group deletion keep liability and ledger consistent`() = runTest {
        val payResult = repository.recordDebtPaymentWithInterest(
            DebtPaymentDraft(
                principalMinorUnits = 20_000_00L,
                interestMinorUnits = 3_000_00L,
                paymentAccountId = bankId,
                liabilityAccountId = loanId,
                interestCategoryId = interestCategoryId,
                occurredDateEpochDay = 20_010L,
                note = "Loan installment"
            )
        )
        val txs = (payResult as AccountingResult.Success).value
        assertEquals(2, txs.size)
        val groupId = txs.first().linkedGroupId!!
        assertEquals(77_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(30_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })

        // Edit linked split: switch payment to Cash, target Credit Card, change amounts/date/note
        val editSplitRes = repository.editDebtPaymentSplit(
            linkedGroupId = groupId,
            updatedDraft = DebtPaymentDraft(
                principalMinorUnits = 6_000_00L,
                interestMinorUnits = 1_500_00L,
                paymentAccountId = cashId,
                liabilityAccountId = creditId,
                interestCategoryId = interestCategoryId,
                occurredDateEpochDay = 20_012L,
                note = "Card payoff"
            )
        )
        val editedTxs = (editSplitRes as AccountingResult.Success).value
        assertEquals(2, editedTxs.size)
        assertEquals(groupId, editedTxs[0].linkedGroupId)
        assertEquals(groupId, editedTxs[1].linkedGroupId)
        assertEquals(100_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertEquals(50_000_00L, store.accounts.getValue(loanId).currentBalanceMinorUnits)
        assertEquals(12_500_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(4_000_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })

        // Duplicate split onto a new date -> new independent linkedGroupId without mutating original
        val dupSplitRes = repository.duplicateDebtPaymentSplit(
            linkedGroupId = groupId,
            targetDateEpochDay = 20_015L
        )
        val dupTxs = (dupSplitRes as AccountingResult.Success).value
        assertEquals(2, dupTxs.size)
        val newGroupId = dupTxs.first().linkedGroupId!!
        assertNotEquals(groupId, newGroupId)
        assertEquals(20_015L, dupTxs[0].occurredDateEpochDay)
        assertEquals(5_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })

        // Deleting duplicate removes only the new split
        assertTrue(repository.deleteTransaction(dupTxs.first().id) is AccountingResult.Success)
        assertEquals(12_500_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(4_000_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)

        // Edit original split to reduce interest to zero -> collapses cleanly to 1 unlinked principal row
        val zeroInterestRes = repository.editDebtPaymentSplit(
            linkedGroupId = groupId,
            updatedDraft = DebtPaymentDraft(
                principalMinorUnits = 4_000_00L,
                interestMinorUnits = 0L,
                paymentAccountId = cashId,
                liabilityAccountId = creditId,
                interestCategoryId = null,
                occurredDateEpochDay = 20_012L,
                note = "Principal only now"
            )
        )
        val singlePrincipalList = (zeroInterestRes as AccountingResult.Success).value
        assertEquals(1, singlePrincipalList.size)
        assertNull(singlePrincipalList.single().linkedGroupId)
        assertEquals(16_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(6_000_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })

        // Delete remaining principal transaction -> all balances back to opening
        assertTrue(repository.deleteTransaction(singlePrincipalList.single().id) is AccountingResult.Success)
        assertEquals(0, store.transactions.size)
        assertEquals(0, store.ledgerEntries.size)
        assertEquals(20_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(10_000_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })
    }

    @Test
    fun `rejects future occurredDateEpochDay across create edit duplicate and reconciliation without side effects`() =
        runTest {
            val validTx = (
                repository.recordTransaction(
                    TransactionDraft(
                        flowType = FlowType.EXPENSE,
                        amountMinorUnits = 5_000_00L,
                        sourceAccountId = bankId,
                        categoryId = foodCategoryId,
                        occurredDateEpochDay = 20_020L,
                        note = "Today expense"
                    )
                ) as AccountingResult.Success
            ).value
            val validSplit = (
                repository.recordDebtPaymentWithInterest(
                    DebtPaymentDraft(
                        principalMinorUnits = 4_000_00L,
                        interestMinorUnits = 500_00L,
                        paymentAccountId = bankId,
                        liabilityAccountId = loanId,
                        interestCategoryId = interestCategoryId,
                        occurredDateEpochDay = 20_020L,
                        note = "Today loan payment"
                    )
                ) as AccountingResult.Success
            ).value

            val bankBefore = store.accounts.getValue(bankId).currentBalanceMinorUnits
            val loanBefore = store.accounts.getValue(loanId).currentBalanceMinorUnits
            val txCountBefore = store.transactions.size
            val ledgerCountBefore = store.ledgerEntries.size

            val futureCreate = repository.recordTransaction(
                TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 2_000_00L,
                    sourceAccountId = bankId,
                    categoryId = foodCategoryId,
                    occurredDateEpochDay = 20_021L
                )
            )
            assertEquals(AccountingError.FutureDateNotAllowed, (futureCreate as AccountingResult.Failure).error)

            val futureDebt = repository.recordDebtPaymentWithInterest(
                DebtPaymentDraft(
                    principalMinorUnits = 2_000_00L,
                    interestMinorUnits = 200_00L,
                    paymentAccountId = bankId,
                    liabilityAccountId = loanId,
                    interestCategoryId = interestCategoryId,
                    occurredDateEpochDay = 20_021L
                )
            )
            assertEquals(AccountingError.FutureDateNotAllowed, (futureDebt as AccountingResult.Failure).error)

            val futureEdit = repository.editTransaction(
                transactionId = validTx.id,
                updatedDraft = TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 7_000_00L,
                    sourceAccountId = bankId,
                    categoryId = foodCategoryId,
                    occurredDateEpochDay = 20_021L,
                    note = "Should fail"
                )
            )
            assertEquals(AccountingError.FutureDateNotAllowed, (futureEdit as AccountingResult.Failure).error)

            val futureDuplicate = repository.duplicateTransaction(validTx.id, targetDateEpochDay = 20_021L)
            assertEquals(AccountingError.FutureDateNotAllowed, (futureDuplicate as AccountingResult.Failure).error)

            val futureDuplicateSplit = repository.duplicateDebtPaymentSplit(
                linkedGroupId = validSplit.first().linkedGroupId!!,
                targetDateEpochDay = 20_021L
            )
            assertEquals(AccountingError.FutureDateNotAllowed, (futureDuplicateSplit as AccountingResult.Failure).error)

            val futureRec = repository.recordReconciliationAdjustment(
                accountId = cashId,
                actualBalanceMinorUnits = 18_000_00L,
                occurredDateEpochDay = 20_021L
            )
            assertEquals(AccountingError.FutureDateNotAllowed, (futureRec as AccountingResult.Failure).error)

            assertEquals(bankBefore, store.accounts.getValue(bankId).currentBalanceMinorUnits)
            assertEquals(loanBefore, store.accounts.getValue(loanId).currentBalanceMinorUnits)
            assertEquals(txCountBefore, store.transactions.size)
            assertEquals(ledgerCountBefore, store.ledgerEntries.size)
            assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })
        }

    @Test
    fun `failed mid-flight database operation rolls back all partial writes`() = runTest {
        store.failOnNextLedgerInsert = true
        var thrown: Throwable? = null
        try {
            repository.recordTransaction(
                TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = 12_000_00L,
                    sourceAccountId = bankId,
                    categoryId = foodCategoryId,
                    occurredDateEpochDay = 20_005L,
                    note = "Should roll back"
                )
            )
        } catch (e: Throwable) {
            thrown = e
        }

        assertTrue(thrown is IllegalStateException)
        assertEquals(0, store.transactions.size)
        assertEquals(0, store.ledgerEntries.size)
        assertEquals(100_000_00L, store.accounts.getValue(bankId).currentBalanceMinorUnits)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })
    }

    @Test
    fun `reconciliation adjustment updates balance explicitly and resists silent edit or delete`() = runTest {
        val expenseRes = repository.recordTransaction(
            TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 2_000_00L,
                sourceAccountId = cashId,
                categoryId = foodCategoryId,
                occurredDateEpochDay = 20_000L,
                note = "Lunch"
            )
        )
        assertTrue(expenseRes is AccountingResult.Success)
        assertEquals(18_000_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)

        val recRes = repository.recordReconciliationAdjustment(
            accountId = cashId,
            actualBalanceMinorUnits = 16_500_00L,
            occurredDateEpochDay = 20_001L
        )
        val record = (recRes as AccountingResult.Success).value
        assertEquals(18_000_00L, record.calculatedBalanceMinorUnits)
        assertEquals(16_500_00L, record.actualBalanceMinorUnits)
        assertEquals(-1_500_00L, record.discrepancyMinorUnits)
        assertEquals(ReconciliationStatus.ADJUSTMENT_POSTED, record.status)
        assertEquals(16_500_00L, store.accounts.getValue(cashId).currentBalanceMinorUnits)
        assertEquals(2, store.transactions.size)

        val adjustmentId = record.adjustmentTransactionId!!
        val adjustmentTx = store.transactions.getValue(adjustmentId)
        assertEquals(FlowType.RECONCILIATION_ADJUSTMENT, adjustmentTx.flowType)
        assertEquals(TransactionOrigin.RECONCILIATION_ADJUSTMENT, adjustmentTx.origin)
        assertEquals(LedgerPostingPlanner.RECONCILIATION_LABEL, adjustmentTx.note)
        assertEquals(LedgerDirection.CREDIT, adjustmentTx.reconciliationAccountDirection)

        val editAttempt = repository.editTransaction(
            transactionId = adjustmentId,
            updatedDraft = TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 500_00L,
                sourceAccountId = cashId,
                categoryId = foodCategoryId,
                occurredDateEpochDay = 20_001L
            )
        )
        assertEquals(
            AccountingError.ImmutableReconciliationAdjustment,
            (editAttempt as AccountingResult.Failure).error
        )

        val deleteAttempt = repository.deleteTransaction(adjustmentId)
        assertEquals(
            AccountingError.ImmutableReconciliationAdjustment,
            (deleteAttempt as AccountingResult.Failure).error
        )
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })
    }

    @Test
    fun `reconciliation history preserves distinct pre-reconciliation recorded balance actual balance and discrepancy`() =
        runTest {
            // Cash starts at 20,000.00 -> user enters 16,500.00 (discrepancy -3,500.00)
            val firstRec = (
                repository.recordReconciliationAdjustment(
                    accountId = cashId,
                    actualBalanceMinorUnits = 16_500_00L,
                    occurredDateEpochDay = 20_001L,
                    reason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
                    note = "Evening count"
                ) as AccountingResult.Success
            ).value

            // Subsequent cash count finds 18,000.00 vs 16,500.00 recorded (discrepancy +1,500.00)
            val secondRec = (
                repository.recordReconciliationAdjustment(
                    accountId = cashId,
                    actualBalanceMinorUnits = 18_000_00L,
                    occurredDateEpochDay = 20_002L,
                    reason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
                    note = "Morning count"
                ) as AccountingResult.Success
            ).value

            // Credit liability starts at 10,000.00 -> user enters 14,500.00 owed (discrepancy +4,500.00)
            val creditRec = (
                repository.recordReconciliationAdjustment(
                    accountId = creditId,
                    actualBalanceMinorUnits = 14_500_00L,
                    occurredDateEpochDay = 20_002L,
                    reason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
                    note = "Statement check"
                ) as AccountingResult.Success
            ).value

            val cashHistory = repository.observeReconciliationsForAccount(cashId).first()
            assertEquals(2, cashHistory.size)

            assertEquals(secondRec.id, cashHistory[0].id)
            assertEquals(16_500_00L, cashHistory[0].calculatedBalanceMinorUnits)
            assertEquals(18_000_00L, cashHistory[0].actualBalanceMinorUnits)
            assertEquals(1_500_00L, cashHistory[0].discrepancyMinorUnits)

            assertEquals(firstRec.id, cashHistory[1].id)
            assertEquals(20_000_00L, cashHistory[1].calculatedBalanceMinorUnits)
            assertEquals(16_500_00L, cashHistory[1].actualBalanceMinorUnits)
            assertEquals(-3_500_00L, cashHistory[1].discrepancyMinorUnits)

            // Reversing the second adjustment retains its original recorded vs actual figures
            assertTrue(
                repository.reverseReconciliationAdjustment(
                    reconciliationRecordId = secondRec.id,
                    reversalDateEpochDay = 20_003L
                ) is AccountingResult.Success
            )
            val allHistory = repository.observeAllReconciliations().first()
            val reversedEntry = allHistory.first { it.id == secondRec.id }
            assertEquals(ReconciliationStatus.REVERSED, reversedEntry.status)
            assertEquals(16_500_00L, reversedEntry.calculatedBalanceMinorUnits)
            assertEquals(18_000_00L, reversedEntry.actualBalanceMinorUnits)
            assertEquals(1_500_00L, reversedEntry.discrepancyMinorUnits)

            val savedCreditEntry = allHistory.first { it.id == creditRec.id }
            assertEquals(10_000_00L, savedCreditEntry.calculatedBalanceMinorUnits)
            assertEquals(14_500_00L, savedCreditEntry.actualBalanceMinorUnits)
            assertEquals(4_500_00L, savedCreditEntry.discrepancyMinorUnits)
        }

    @Test
    fun `zero difference reconciliation verifies without financial posting and updates metadata`() = runTest {
        val result = repository.recordReconciliationAdjustment(
            accountId = bankId,
            actualBalanceMinorUnits = 100_000_00L,
            occurredDateEpochDay = 20_005L,
            reason = ReconciliationReason.BALANCE_MATCHED,
            note = "Statement matches"
        )
        val record = (result as AccountingResult.Success).value
        assertEquals(ReconciliationStatus.MATCHED, record.status)
        assertEquals(100_000_00L, record.calculatedBalanceMinorUnits)
        assertEquals(100_000_00L, record.actualBalanceMinorUnits)
        assertEquals(0L, record.discrepancyMinorUnits)
        assertNull(record.adjustmentTransactionId)
        assertEquals(0, store.transactions.size)
        assertEquals(0, store.ledgerEntries.size)
        assertEquals(100_000_00L, store.accounts.getValue(bankId).lastReconciledBalanceMinorUnits)
        assertNotNull(store.accounts.getValue(bankId).lastReconciledAtEpochMillis)

        // Matched record cannot be reversed because there is no adjustment to reverse
        val reverseMatched = repository.reverseReconciliationAdjustment(record.id, 20_005L)
        assertEquals(AccountingError.NoAdjustmentToReverse, (reverseMatched as AccountingResult.Failure).error)
    }

    @Test
    fun `reconciliation reversal restores balance refreshes metadata and blocks duplicate reversals`() = runTest {
        // First verify matched baseline on Credit Card at 10,000 NGN
        val firstMatch = (repository.recordReconciliationAdjustment(
            accountId = creditId,
            actualBalanceMinorUnits = 10_000_00L,
            occurredDateEpochDay = 20_001L,
            reason = ReconciliationReason.BALANCE_MATCHED
        ) as AccountingResult.Success).value

        // Post unidentified higher debt adjustment to 14,500 NGN
        val adjRecord = (repository.recordReconciliationAdjustment(
            accountId = creditId,
            actualBalanceMinorUnits = 14_500_00L,
            occurredDateEpochDay = 20_002L,
            reason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
            note = "Card balance check",
            expectedRecordedBalanceMinorUnits = 10_000_00L
        ) as AccountingResult.Success).value
        assertEquals(14_500_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
        assertEquals(14_500_00L, store.accounts.getValue(creditId).lastReconciledBalanceMinorUnits)

        // Stale expected balance must be rejected safely
        val staleRes = repository.recordReconciliationAdjustment(
            accountId = creditId,
            actualBalanceMinorUnits = 15_000_00L,
            occurredDateEpochDay = 20_003L,
            reason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
            expectedRecordedBalanceMinorUnits = 10_000_00L
        )
        assertTrue((staleRes as AccountingResult.Failure).error is AccountingError.StaleReconciliationBalance)

        // Reverse the adjustment safely
        val reversed = (repository.reverseReconciliationAdjustment(
            reconciliationRecordId = adjRecord.id,
            reversalDateEpochDay = 20_003L,
            note = "Found missing purchase receipt"
        ) as AccountingResult.Success).value

        assertEquals(ReconciliationStatus.REVERSED, reversed.status)
        assertNotNull(reversed.reversalTransactionId)
        assertNotNull(reversed.reversedAtEpochMillis)
        assertEquals(10_000_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
        assertEquals(firstMatch.actualBalanceMinorUnits, store.accounts.getValue(creditId).lastReconciledBalanceMinorUnits)
        assertEquals(2, store.transactions.size)
        assertTrue(repository.verifyAllAccountsIntegrity().all { it.isConsistent })

        // Duplicate reversal must fail cleanly
        val dupReverse = repository.reverseReconciliationAdjustment(adjRecord.id, 20_003L)
        assertEquals(AccountingError.ReconciliationAlreadyReversed, (dupReverse as AccountingResult.Failure).error)
        assertEquals(10_000_00L, store.accounts.getValue(creditId).currentBalanceMinorUnits)
    }

    private class InMemoryLedgerStore : TransactionRunner {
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

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val snapAccounts = LinkedHashMap(accounts)
            val snapCategories = LinkedHashMap(categories)
            val snapTransactions = LinkedHashMap(transactions)
            val snapLedger = LinkedHashMap(ledgerEntries)
            val snapRecs = LinkedHashMap(reconciliations)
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
        }

        val accountDao = object : AccountDao {
            override fun observeActiveAccounts(): Flow<List<AccountEntity>> =
                accountsFlow.map { list -> list.filter { !it.isArchived } }
            override fun observeAllAccounts(): Flow<List<AccountEntity>> = accountsFlow
            override fun observeAccountById(accountId: String): Flow<AccountEntity?> =
                accountsFlow.map { list -> list.firstOrNull { it.id == accountId } }
            override suspend fun getAccountById(accountId: String): AccountEntity? =
                accounts[accountId]
            override suspend fun getAllAccounts(): List<AccountEntity> = accounts.values.toList()
            override suspend fun insertAccount(account: AccountEntity) {
                require(!accounts.containsKey(account.id))
                accounts[account.id] = account
            }
            override suspend fun updateAccount(account: AccountEntity) {
                accounts[account.id] = account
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
            override suspend fun getCategoryById(categoryId: String): CategoryEntity? =
                categories[categoryId]
            override suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity> =
                categories.values.filter { it.parentCategoryId == parentCategoryId }
            override suspend fun getCategoryCount(): Int = categories.size
            override suspend fun insertCategory(category: CategoryEntity) {
                categories[category.id] = category
            }
            override suspend fun insertCategories(categories: List<CategoryEntity>) {
                categories.forEach { this@InMemoryLedgerStore.categories.putIfAbsent(it.id, it) }
            }
            override suspend fun updateCategory(category: CategoryEntity) {
                categories[category.id] = category
            }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) {
                val current = categories.getValue(categoryId)
                categories[categoryId] = current.copy(isArchived = isArchived)
            }
            override suspend fun deleteCategoryById(categoryId: String) {
                categories.remove(categoryId)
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
                if (failOnNextLedgerInsert) {
                    failOnNextLedgerInsert = false
                    throw IllegalStateException("Simulated SQLite failure during ledger insertion")
                }
                for (entry in entries) {
                    ledgerEntries[entry.id] = entry
                }
            }
            override suspend fun deleteEntriesForTransaction(transactionId: String) {
                val keysToRemove = ledgerEntries.values
                    .filter { it.transactionId == transactionId }
                    .map { it.id }
                keysToRemove.forEach { ledgerEntries.remove(it) }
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
                    list.filter { it.sourceAccountId == accountId || it.destinationAccountId == accountId }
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
            override suspend fun insertTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
            }
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
                transactions.forEach { this@InMemoryLedgerStore.transactions[it.id] = it }
            }
            override suspend fun updateTransaction(transaction: TransactionEntity) {
                transactions[transaction.id] = transaction
            }
            override suspend fun deleteTransactionById(transactionId: String) {
                transactions.remove(transactionId)
                ledgerEntryDao.deleteEntriesForTransaction(transactionId)
            }
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {
                val ids = transactions.values
                    .filter { it.linkedGroupId == linkedGroupId }
                    .map { it.id }
                ids.forEach { deleteTransactionById(it) }
            }
        }

        val reconciliationDao = object : ReconciliationDao {
            override fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list ->
                    list.filter { it.accountId == accountId }
                        .sortedByDescending { it.reconciledAtEpochMillis }
                }
            override fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>> =
                reconciliationsFlow.map { list ->
                    list.sortedByDescending { it.reconciledAtEpochMillis }
                }
            override suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity? =
                reconciliations[recordId]
            override suspend fun getReconciliationByAdjustmentTransactionId(
                transactionId: String
            ): ReconciliationRecordEntity? =
                reconciliations.values.firstOrNull { it.adjustmentTransactionId == transactionId }
            override suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity? =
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
            }
            override suspend fun markReconciliationReversed(
                recordId: String,
                reversedAtEpochMillis: Long,
                reversalTransactionId: String
            ): Int {
                val current = reconciliations[recordId] ?: return 0
                if (current.status != ReconciliationStatus.ADJUSTMENT_POSTED ||
                    current.reversalTransactionId != null
                ) {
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
