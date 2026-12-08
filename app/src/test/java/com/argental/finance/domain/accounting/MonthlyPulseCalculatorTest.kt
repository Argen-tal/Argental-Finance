package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.TransactionOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthlyPulseCalculatorTest {

    private val salaryCat = CategoryEntity(
        id = "cat-salary",
        name = "Salary",
        parentCategoryId = null,
        flowType = FlowType.INCOME,
        economicClassification = null
    )
    private val rentCat = CategoryEntity(
        id = "cat-rent",
        name = "Rent",
        parentCategoryId = "cat-housing",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    )
    private val interestCat = CategoryEntity(
        id = "cat-interest",
        name = "Loan / Credit Interest",
        parentCategoryId = "cat-debt-interest",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED,
        isSystem = true
    )
    private val groceriesCat = CategoryEntity(
        id = "cat-groceries",
        name = "Groceries",
        parentCategoryId = "cat-food",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    )
    private val diningCat = CategoryEntity(
        id = "cat-dining",
        name = "Dining Out",
        parentCategoryId = "cat-leisure",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    )

    private val categoriesById = listOf(
        salaryCat,
        rentCat,
        interestCat,
        groceriesCat,
        diningCat
    ).associateBy { it.id }

    @Test
    fun `calculates income consumption savings rate and breakdown excluding transfers and debt principal`() {
        val monthTxs = listOf(
            tx(id = "t1", flow = FlowType.INCOME, amount = 100_000_00L, catId = salaryCat.id),
            tx(id = "t2", flow = FlowType.EXPENSE, amount = 30_000_00L, catId = rentCat.id),
            tx(id = "t3", flow = FlowType.EXPENSE, amount = 20_000_00L, catId = groceriesCat.id),
            tx(id = "t4", flow = FlowType.EXPENSE, amount = 10_000_00L, catId = diningCat.id),
            // Interest component of a split debt payment counts as FIXED_COMMITTED consumption
            tx(id = "t5", flow = FlowType.EXPENSE, amount = 5_000_00L, catId = interestCat.id, linkedGroupId = "grp-1"),
            // Principal component must NOT count as consumption
            tx(id = "t6", flow = FlowType.DEBT_PRINCIPAL_REPAYMENT, amount = 25_000_00L, destId = "acc-loan", linkedGroupId = "grp-1"),
            // Transfer must NOT count as income or consumption
            tx(id = "t7", flow = FlowType.INTERNAL_TRANSFER, amount = 40_000_00L, destId = "acc-cash")
        )

        val summary = MonthlyPulseCalculator.calculateMonthlyPulse(monthTxs, categoriesById)

        assertEquals(Money(100_000_00L), summary.income)
        assertEquals(Money(65_000_00L), summary.consumption)
        assertEquals(Money(35_000_00L), summary.netSavings)
        assertEquals(3500L, summary.savingsRateBasisPoints)
        assertEquals("35.0%", MonthlyPulseCalculator.formatBasisPointsPercent(summary.savingsRateBasisPoints))

        assertEquals(Money(35_000_00L), summary.fixedCommitted)
        assertEquals(Money(20_000_00L), summary.variableEssential)
        assertEquals(Money(10_000_00L), summary.discretionary)
        assertEquals(Money.ZERO, summary.unclassifiedConsumption)
        assertFalse(summary.hasUnclassifiedDiscrepancy)
        assertTrue(summary.isReconciledWithBreakdown)
    }

    @Test
    fun `reconciliation adjustments are completely excluded from income consumption savings rate and transaction count`() {
        val monthTxs = listOf(
            tx(id = "t1", flow = FlowType.INCOME, amount = 100_000_00L, catId = salaryCat.id),
            tx(id = "t2", flow = FlowType.EXPENSE, amount = 40_000_00L, catId = groceriesCat.id),
            tx(
                id = "rec-up",
                flow = FlowType.RECONCILIATION_ADJUSTMENT,
                amount = 25_000_00L,
                origin = TransactionOrigin.RECONCILIATION_ADJUSTMENT,
                reconciliationAccountDirection = LedgerDirection.DEBIT
            ),
            tx(
                id = "rec-down",
                flow = FlowType.RECONCILIATION_ADJUSTMENT,
                amount = 15_000_00L,
                origin = TransactionOrigin.RECONCILIATION_ADJUSTMENT,
                reconciliationAccountDirection = LedgerDirection.CREDIT
            )
        )

        val summary = MonthlyPulseCalculator.calculateMonthlyPulse(monthTxs, categoriesById)

        assertEquals(Money(100_000_00L), summary.income)
        assertEquals(Money(40_000_00L), summary.consumption)
        assertEquals(Money(60_000_00L), summary.netSavings)
        assertEquals(6000L, summary.savingsRateBasisPoints)
        assertEquals(2, summary.transactionCountInMonth)
        assertEquals(Money.ZERO, summary.unclassifiedConsumption)
        assertFalse(summary.hasUnclassifiedDiscrepancy)
    }

    @Test
    fun `zero income yields null savings rate regardless of consumption and negative savings is preserved`() {
        val noIncomeSummary = MonthlyPulseCalculator.calculateMonthlyPulse(
            monthTransactions = listOf(
                tx(id = "t1", flow = FlowType.EXPENSE, amount = 15_000_00L, catId = groceriesCat.id)
            ),
            categoriesById = categoriesById
        )
        assertEquals(Money.ZERO, noIncomeSummary.income)
        assertEquals(Money(15_000_00L), noIncomeSummary.consumption)
        assertNull(noIncomeSummary.savingsRateBasisPoints)
        assertEquals("—", MonthlyPulseCalculator.formatBasisPointsPercent(noIncomeSummary.savingsRateBasisPoints))

        val overspentSummary = MonthlyPulseCalculator.calculateMonthlyPulse(
            monthTransactions = listOf(
                tx(id = "t2", flow = FlowType.INCOME, amount = 50_000_00L, catId = salaryCat.id),
                tx(id = "t3", flow = FlowType.EXPENSE, amount = 60_000_00L, catId = diningCat.id)
            ),
            categoriesById = categoriesById
        )
        assertEquals(Money(-10_000_00L), overspentSummary.netSavings)
        assertEquals(-2000L, overspentSummary.savingsRateBasisPoints)
        assertEquals("-20.0%", MonthlyPulseCalculator.formatBasisPointsPercent(overspentSummary.savingsRateBasisPoints))
    }

    @Test
    fun `unclassified or missing category expenses surface explicitly without breaking total consumption parity`() {
        val monthTxs = listOf(
            tx(id = "t1", flow = FlowType.EXPENSE, amount = 10_000_00L, catId = groceriesCat.id),
            tx(id = "t2", flow = FlowType.EXPENSE, amount = 2_500_00L, catId = "missing-category-id"),
            tx(id = "t3", flow = FlowType.EXPENSE, amount = 1_500_00L, catId = null, origin = TransactionOrigin.STANDARD)
        )

        val summary = MonthlyPulseCalculator.calculateMonthlyPulse(monthTxs, categoriesById)

        assertEquals(Money(14_000_00L), summary.consumption)
        assertEquals(Money(10_000_00L), summary.variableEssential)
        assertEquals(Money(4_000_00L), summary.unclassifiedConsumption)
        assertTrue(summary.hasUnclassifiedDiscrepancy)
        assertTrue(summary.isReconciledWithBreakdown)
    }

    @Test
    fun `latest unified transactions collapses debt split sets reconciliation delta and limits to five descending items`() {
        val bank = AccountEntity(
            id = "acc-bank",
            name = "GTBank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 0L,
            currentBalanceMinorUnits = 0L,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L
        )
        val loan = AccountEntity(
            id = "acc-loan",
            name = "Auto Loan",
            type = AccountType.DEBT_LIABILITY,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 0L,
            currentBalanceMinorUnits = 0L,
            isArchived = true,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L
        )
        val accountsById = mapOf(bank.id to bank, loan.id to loan)

        val txs = listOf(
            tx(id = "old", flow = FlowType.EXPENSE, amount = 500_00L, catId = diningCat.id, epochDay = 10L),
            tx(id = "a", flow = FlowType.EXPENSE, amount = 1_000_00L, catId = groceriesCat.id, epochDay = 11L),
            tx(id = "b", flow = FlowType.INCOME, amount = 20_000_00L, catId = salaryCat.id, epochDay = 12L),
            tx(id = "c", flow = FlowType.INTERNAL_TRANSFER, amount = 3_000_00L, destId = "acc-bank", epochDay = 13L),
            tx(id = "d", flow = FlowType.EXPENSE, amount = 4_000_00L, catId = rentCat.id, epochDay = 14L),
            tx(
                id = "rec",
                flow = FlowType.RECONCILIATION_ADJUSTMENT,
                amount = 1_250_00L,
                epochDay = 14L,
                origin = TransactionOrigin.RECONCILIATION_ADJUSTMENT,
                reconciliationAccountDirection = LedgerDirection.CREDIT
            ).copy(createdAtEpochMillis = 14_500L),
            tx(id = "split-p", flow = FlowType.DEBT_PRINCIPAL_REPAYMENT, amount = 10_000_00L, destId = loan.id, epochDay = 15L, note = "Car loan", linkedGroupId = "grp-split"),
            tx(id = "split-i", flow = FlowType.EXPENSE, amount = 2_000_00L, catId = interestCat.id, epochDay = 15L, note = "Car loan (Interest)", linkedGroupId = "grp-split")
        )

        val latest = MonthlyPulseCalculator.buildLatestUnifiedTransactions(txs, accountsById, categoriesById, limit = 5)

        assertEquals(5, latest.size)
        assertTrue(latest[0].isCombinedDebtSplit)
        assertEquals(Money(12_000_00L), latest[0].totalAmount)
        assertTrue(latest[0].hasArchivedReference)
        assertEquals("rec", latest[1].id)
        assertEquals(-1_250_00L, latest[1].reconciliationSignedDeltaMinorUnits)
        assertTrue(latest.none { it.id == "old" })
    }

    private fun tx(
        id: String,
        flow: FlowType,
        amount: Long,
        catId: String? = null,
        destId: String? = null,
        epochDay: Long = 20_000L,
        note: String = "",
        linkedGroupId: String? = null,
        origin: TransactionOrigin = TransactionOrigin.STANDARD,
        reconciliationAccountDirection: LedgerDirection? = null
    ): TransactionEntity {
        return TransactionEntity(
            id = id,
            flowType = flow,
            amountMinorUnits = amount,
            sourceAccountId = "acc-bank",
            destinationAccountId = destId,
            categoryId = catId,
            occurredDateEpochDay = epochDay,
            note = note,
            origin = origin,
            linkedGroupId = linkedGroupId,
            recurringScheduleId = null,
            createdAtEpochMillis = epochDay * 1000L,
            updatedAtEpochMillis = epochDay * 1000L,
            reconciliationAccountDirection = reconciliationAccountDirection
        )
    }
}
