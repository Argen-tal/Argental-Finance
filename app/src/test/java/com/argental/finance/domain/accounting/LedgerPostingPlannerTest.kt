package com.argental.finance.domain.accounting

import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LedgerPostingPlannerTest {

    private val bank = account("acc-bank", "Main Bank", AccountType.BANK, 100_000_00L)
    private val cash = account("acc-cash", "Wallet Cash", AccountType.CASH, 20_000_00L)
    private val credit = account("acc-credit", "Credit Card", AccountType.CREDIT, 30_000_00L)
    private val loan = account("acc-loan", "Personal Loan", AccountType.DEBT_LIABILITY, 50_000_00L)

    private val salaryCat = CategoryEntity(
        id = "cat-salary",
        name = "Salary",
        parentCategoryId = null,
        flowType = FlowType.INCOME,
        economicClassification = null
    )
    private val foodCat = CategoryEntity(
        id = "cat-food",
        name = "Groceries",
        parentCategoryId = "cat-food-parent",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    )
    private val interestCat = CategoryEntity(
        id = "cat-interest",
        name = "Loan Interest",
        parentCategoryId = "cat-debt-parent",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    )

    private val day20kNoonMillis = noonLocalMillis(20_000L)

    @Test
    fun `income debits asset account and balances ledger`() {
        val result = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-1",
            draft = TransactionDraft(
                flowType = FlowType.INCOME,
                amountMinorUnits = 50_000_00L,
                sourceAccountId = bank.id,
                categoryId = salaryCat.id,
                occurredDateEpochDay = 20_000L
            ),
            sourceAccount = bank,
            destinationAccount = null,
            category = salaryCat,
            nowEpochMillis = day20kNoonMillis
        )
        val planned = (result as AccountingResult.Success).value
        assertTrue(LedgerPostingPlanner.verifyTransactionBalanced(planned.ledgerEntries))
        assertEquals(50_000_00L, planned.accountBalanceDeltas[bank.id])
    }

    @Test
    fun `expense on credit card increases positive liability owed`() {
        val result = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-2",
            draft = TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 5_000_00L,
                sourceAccountId = credit.id,
                categoryId = foodCat.id,
                occurredDateEpochDay = 20_000L
            ),
            sourceAccount = credit,
            destinationAccount = null,
            category = foodCat,
            nowEpochMillis = day20kNoonMillis
        )
        val planned = (result as AccountingResult.Success).value
        assertTrue(LedgerPostingPlanner.verifyTransactionBalanced(planned.ledgerEntries))
        assertEquals(5_000_00L, planned.accountBalanceDeltas[credit.id])

        val reconstructed = LedgerPostingPlanner.reconstructBalance(
            accountType = AccountType.CREDIT,
            openingBalanceMinorUnits = credit.openingBalanceMinorUnits,
            totalDebitsMinorUnits = 0L,
            totalCreditsMinorUnits = 5_000_00L
        )
        assertEquals(35_000_00L, reconstructed)
    }

    @Test
    fun `internal transfer preserves total liquid cash and balances debits and credits`() {
        val result = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-3",
            draft = TransactionDraft(
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 10_000_00L,
                sourceAccountId = bank.id,
                destinationAccountId = cash.id,
                occurredDateEpochDay = 20_000L
            ),
            sourceAccount = bank,
            destinationAccount = cash,
            category = null,
            nowEpochMillis = day20kNoonMillis
        )
        val planned = (result as AccountingResult.Success).value
        assertTrue(LedgerPostingPlanner.verifyTransactionBalanced(planned.ledgerEntries))
        assertEquals(-10_000_00L, planned.accountBalanceDeltas[bank.id])
        assertEquals(10_000_00L, planned.accountBalanceDeltas[cash.id])
        assertEquals(0L, (planned.accountBalanceDeltas[bank.id] ?: 0L) + (planned.accountBalanceDeltas[cash.id] ?: 0L))
    }

    @Test
    fun `debt payment with interest splits principal repayment and interest expense atomically`() {
        val result = LedgerPostingPlanner.planDebtPaymentWithInterest(
            principalTransactionId = "tx-p",
            interestTransactionId = "tx-i",
            linkedGroupId = "grp-1",
            draft = DebtPaymentDraft(
                principalMinorUnits = 15_000_00L,
                interestMinorUnits = 2_000_00L,
                paymentAccountId = bank.id,
                liabilityAccountId = loan.id,
                interestCategoryId = interestCat.id,
                occurredDateEpochDay = 20_000L,
                note = "December loan installment"
            ),
            paymentAccount = bank,
            liabilityAccount = loan,
            interestCategory = interestCat,
            nowEpochMillis = day20kNoonMillis
        )
        val plannedList = (result as AccountingResult.Success).value
        assertEquals(2, plannedList.size)
        val principal = plannedList[0]
        val interest = plannedList[1]
        assertEquals(FlowType.DEBT_PRINCIPAL_REPAYMENT, principal.transaction.flowType)
        assertFalse(principal.transaction.flowType.affectsConsumptionTotals)
        assertEquals("grp-1", principal.transaction.linkedGroupId)
        assertEquals(-15_000_00L, principal.accountBalanceDeltas[loan.id])
        assertEquals(-15_000_00L, principal.accountBalanceDeltas[bank.id])

        assertEquals(FlowType.EXPENSE, interest.transaction.flowType)
        assertTrue(interest.transaction.flowType.affectsConsumptionTotals)
        assertEquals("grp-1", interest.transaction.linkedGroupId)
        assertEquals(-2_000_00L, interest.accountBalanceDeltas[bank.id])
        assertNull(interest.accountBalanceDeltas[loan.id])
    }

    @Test
    fun `reconciliation adjustment creates explicit Unreconciled Cash Leak matching actual balance`() {
        val result = LedgerPostingPlanner.planReconciliationAdjustment(
            transactionId = "tx-rec",
            reconciliationRecordId = "rec-1",
            account = cash,
            actualBalanceMinorUnits = 17_500_00L,
            occurredDateEpochDay = 20_000L,
            nowEpochMillis = day20kNoonMillis
        )
        val plannedRec = (result as AccountingResult.Success).value
        assertEquals(-2_500_00L, plannedRec.record.discrepancyMinorUnits)
        val adjustment = plannedRec.adjustment
        assertNotNull(adjustment)
        assertEquals(TransactionOrigin.RECONCILIATION_ADJUSTMENT, adjustment!!.transaction.origin)
        assertEquals(LedgerPostingPlanner.RECONCILIATION_LABEL, adjustment.transaction.note)
        assertTrue(LedgerPostingPlanner.verifyTransactionBalanced(adjustment.ledgerEntries))
        assertEquals(-2_500_00L, adjustment.accountBalanceDeltas[cash.id])
        assertEquals(
            17_500_00L,
            LedgerPostingPlanner.reconstructBalance(
                accountType = AccountType.CASH,
                openingBalanceMinorUnits = cash.openingBalanceMinorUnits,
                totalDebitsMinorUnits = 0L,
                totalCreditsMinorUnits = 2_500_00L
            )
        )
    }

    @Test
    fun `rejects invalid transfers debt repayments and category mismatches`() {
        val sameAccount = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-bad1",
            draft = TransactionDraft(
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 1000L,
                sourceAccountId = bank.id,
                destinationAccountId = bank.id,
                occurredDateEpochDay = 20_000L
            ),
            sourceAccount = bank,
            destinationAccount = bank,
            category = null,
            nowEpochMillis = day20kNoonMillis
        )
        assertEquals(AccountingError.SameTransferAccounts, (sameAccount as AccountingResult.Failure).error)

        val transferToLoan = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-bad2",
            draft = TransactionDraft(
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 1000L,
                sourceAccountId = bank.id,
                destinationAccountId = loan.id,
                occurredDateEpochDay = 20_000L
            ),
            sourceAccount = bank,
            destinationAccount = loan,
            category = null,
            nowEpochMillis = day20kNoonMillis
        )
        assertTrue((transferToLoan as AccountingResult.Failure).error is AccountingError.InvalidAccountForFlowType)

        val wrongCat = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-bad3",
            draft = TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 1000L,
                sourceAccountId = bank.id,
                categoryId = salaryCat.id,
                occurredDateEpochDay = 20_000L
            ),
            sourceAccount = bank,
            destinationAccount = null,
            category = salaryCat,
            nowEpochMillis = day20kNoonMillis
        )
        assertTrue((wrongCat as AccountingResult.Failure).error is AccountingError.CategoryFlowMismatch)
    }

    @Test
    fun `rejects future occurredDateEpochDay across single transaction debt payment and reconciliation`() {
        val singleFuture = LedgerPostingPlanner.planSingleTransaction(
            transactionId = "tx-fut-1",
            draft = TransactionDraft(
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 1_000_00L,
                sourceAccountId = bank.id,
                categoryId = foodCat.id,
                occurredDateEpochDay = 20_001L
            ),
            sourceAccount = bank,
            destinationAccount = null,
            category = foodCat,
            nowEpochMillis = day20kNoonMillis
        )
        assertEquals(AccountingError.FutureDateNotAllowed, (singleFuture as AccountingResult.Failure).error)

        val debtFuture = LedgerPostingPlanner.planDebtPaymentWithInterest(
            principalTransactionId = "tx-fut-p",
            interestTransactionId = "tx-fut-i",
            linkedGroupId = "grp-fut",
            draft = DebtPaymentDraft(
                principalMinorUnits = 5_000_00L,
                interestMinorUnits = 500_00L,
                paymentAccountId = bank.id,
                liabilityAccountId = loan.id,
                interestCategoryId = interestCat.id,
                occurredDateEpochDay = 20_001L
            ),
            paymentAccount = bank,
            liabilityAccount = loan,
            interestCategory = interestCat,
            nowEpochMillis = day20kNoonMillis
        )
        assertEquals(AccountingError.FutureDateNotAllowed, (debtFuture as AccountingResult.Failure).error)

        val recFuture = LedgerPostingPlanner.planReconciliationAdjustment(
            transactionId = "tx-fut-rec",
            reconciliationRecordId = "rec-fut",
            account = cash,
            actualBalanceMinorUnits = 15_000_00L,
            occurredDateEpochDay = 20_001L,
            nowEpochMillis = day20kNoonMillis
        )
        assertEquals(AccountingError.FutureDateNotAllowed, (recFuture as AccountingResult.Failure).error)
    }

    @Test
    fun `reconstructBalance handles mixed asset and liability debits and credits`() {
        val assetBalance = LedgerPostingPlanner.reconstructBalance(
            accountType = AccountType.BANK,
            openingBalanceMinorUnits = 100_000L,
            totalDebitsMinorUnits = 50_000L,
            totalCreditsMinorUnits = 30_000L
        )
        assertEquals(120_000L, assetBalance)

        val liabilityBalance = LedgerPostingPlanner.reconstructBalance(
            accountType = AccountType.DEBT_LIABILITY,
            openingBalanceMinorUnits = 100_000L,
            totalDebitsMinorUnits = 30_000L,
            totalCreditsMinorUnits = 10_000L
        )
        assertEquals(80_000L, liabilityBalance)
    }

    private fun noonLocalMillis(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay)
            .atStartOfDay(ZoneId.systemDefault())
            .plusHours(12)
            .toInstant()
            .toEpochMilli()

    private fun account(
        id: String,
        name: String,
        type: AccountType,
        balance: Long
    ): AccountEntity {
        return AccountEntity(
            id = id,
            name = name,
            type = type,
            currencyCode = "NGN",
            openingBalanceMinorUnits = balance,
            currentBalanceMinorUnits = balance,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L
        )
    }
}
