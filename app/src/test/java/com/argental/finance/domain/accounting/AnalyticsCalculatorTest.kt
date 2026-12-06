package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class AnalyticsCalculatorTest {

    private val dec5 = LocalDate.of(2026, 12, 5)
    private val todayEpoch = dec5.toEpochDay()

    private val bankAcc = account(id = "acc-bank", name = "GTBank", type = AccountType.BANK, balance = 300_000_00L)
    private val cashAcc = account(id = "acc-cash", name = "Cash", type = AccountType.CASH, balance = 100_000_00L)
    private val creditAcc = account(id = "acc-credit", name = "Credit Card", type = AccountType.CREDIT, balance = 40_000_00L)
    private val loanAcc = account(id = "acc-loan", name = "Car Loan", type = AccountType.DEBT_LIABILITY, balance = 160_000_00L)
    private val archivedCashAcc = account(
        id = "acc-arch",
        name = "Old Wallet",
        type = AccountType.CASH,
        balance = 500_000_00L,
        isArchived = true
    )

    private val salaryCat = CategoryEntity(
        id = "cat-salary",
        name = "Salary",
        parentCategoryId = null,
        flowType = FlowType.INCOME,
        economicClassification = null
    )
    private val foodParent = CategoryEntity(
        id = "cat-food",
        name = "Food",
        parentCategoryId = null,
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    )
    private val groceriesSub = CategoryEntity(
        id = "cat-groceries",
        name = "Groceries",
        parentCategoryId = "cat-food",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    )
    private val diningSub = CategoryEntity(
        id = "cat-dining",
        name = "Dining",
        parentCategoryId = "cat-food",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    )
    private val interestCat = CategoryEntity(
        id = "cat-interest",
        name = "Loan Interest",
        parentCategoryId = null,
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    )

    private val allCategories = listOf(salaryCat, foodParent, groceriesSub, diningSub, interestCat)

    @Test
    fun `liquid runway requires three completed calendar months and excludes incomplete current month`() {
        // Earliest tx is Oct 10 (only Oct & Nov completed before Dec 5 -> Sep is missing history, NOT zero spend).
        val transactions = listOf(
            tx(id = "oct-exp", flow = FlowType.EXPENSE, amount = 50_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 10, 10)),
            tx(id = "nov-exp", flow = FlowType.EXPENSE, amount = 50_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 11, 15)),
            tx(id = "dec-exp", flow = FlowType.EXPENSE, amount = 900_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 12, 2))
        )

        val insufficient = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = listOf(bankAcc, cashAcc, archivedCashAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch
        )
        val runway = insufficient.runway as LiquidRunwayResult.InsufficientHistory
        assertEquals(2, runway.completedMonthsTracked)
        assertEquals(3, runway.requiredCompletedMonths)
        assertEquals(YearMonth.of(2026, 10), runway.earliestTrackedMonth)
        // Archived cash (500k) excluded; only active bank (300k) + cash (100k) = 400k
        assertEquals(Money(400_000_00L), runway.liquidCash)

        // Adding a Sep transaction completes the 3-month window [Sep, Oct, Nov] while Dec (900k) remains excluded
        val sufficient = AnalyticsCalculator.calculate(
            allTransactions = transactions + tx(
                id = "sep-exp",
                flow = FlowType.EXPENSE,
                amount = 50_000_00L,
                sourceId = bankAcc.id,
                catId = groceriesSub.id,
                date = LocalDate.of(2026, 9, 20)
            ),
            allAccounts = listOf(bankAcc, cashAcc, archivedCashAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch
        )
        val available = sufficient.runway as LiquidRunwayResult.Available
        assertEquals(Money(150_000_00L), available.threeMonthTotalConsumption)
        assertEquals(Money(50_000_00L), available.averageMonthlyConsumption)
        // 400k / 50k = 8.0 months (80 tenths), 240 days
        assertEquals(80L, available.runwayMonthsTenths)
        assertEquals("8.0 months", AnalyticsCalculator.formatRunwayMonths(available.runwayMonthsTenths))
        assertEquals(240L, available.estimatedDays)
        assertEquals(0, available.zeroConsumptionMonthsInWindow)
    }

    @Test
    fun `liquid runway includes genuine zero consumption months when tracked activity exists`() {
        // Sep & Nov had 90k + 90k spend; Oct had income only (genuine 0 consumption with recorded activity).
        val transactions = listOf(
            tx(id = "aug-inc", flow = FlowType.INCOME, amount = 100_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 8, 5)),
            tx(id = "sep-exp", flow = FlowType.EXPENSE, amount = 90_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 9, 10)),
            tx(id = "oct-inc", flow = FlowType.INCOME, amount = 100_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 10, 10)),
            tx(id = "nov-exp", flow = FlowType.EXPENSE, amount = 90_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 11, 10))
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = listOf(bankAcc, cashAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch
        )
        val available = summary.runway as LiquidRunwayResult.Available
        // (90k + 0 + 90k) / 3 = 60k average burn; 400k / 60k = 6.666 -> 6.7 months (67 tenths)
        assertEquals(Money(180_000_00L), available.threeMonthTotalConsumption)
        assertEquals(Money(60_000_00L), available.averageMonthlyConsumption)
        assertEquals(1, available.zeroConsumptionMonthsInWindow)
        assertEquals(67L, available.runwayMonthsTenths)
    }

    @Test
    fun `liquid runway returns InsufficientHistory when any baseline month has no recorded transactions`() {
        // Earliest tx is in Aug, Sep & Nov have expenses, but Oct has zero transactions -> Oct is unknown, NOT 0 spend.
        val transactions = listOf(
            tx(id = "aug-inc", flow = FlowType.INCOME, amount = 100_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 8, 5)),
            tx(id = "sep-exp", flow = FlowType.EXPENSE, amount = 90_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 9, 10)),
            tx(id = "nov-exp", flow = FlowType.EXPENSE, amount = 90_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 11, 10))
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = listOf(bankAcc, cashAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch
        )
        val insufficient = summary.runway as LiquidRunwayResult.InsufficientHistory
        assertEquals(2, insufficient.completedMonthsTracked)
        assertEquals(3, insufficient.requiredCompletedMonths)
        assertEquals(YearMonth.of(2026, 8), insufficient.earliestTrackedMonth)
    }

    @Test
    fun `liquid runway handles zero consumption baseline and depleted cash without divide by zero`() {
        // All 3 baseline months [Sep, Oct, Nov] have recorded activity with 0 consumption -> NoConsumptionBaseline
        val zeroBurnTxs = listOf(
            tx(id = "sep-inc", flow = FlowType.INCOME, amount = 50_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 9, 1)),
            tx(id = "oct-xfer", flow = FlowType.INTERNAL_TRANSFER, amount = 20_000_00L, sourceId = bankAcc.id, destId = cashAcc.id, date = LocalDate.of(2026, 10, 1)),
            tx(id = "nov-inc", flow = FlowType.INCOME, amount = 25_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 11, 15))
        )
        val noBurn = AnalyticsCalculator.calculate(
            allTransactions = zeroBurnTxs,
            allAccounts = listOf(bankAcc, cashAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch
        )
        assertTrue(noBurn.runway is LiquidRunwayResult.NoConsumptionBaseline)

        // Zero liquid cash with active consumption across 3 tracked months -> Depleted (0 months)
        val zeroCashBank = bankAcc.copy(currentBalanceMinorUnits = 0L)
        val burnTxs = listOf(
            tx(id = "sep-exp", flow = FlowType.EXPENSE, amount = 30_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 9, 10)),
            tx(id = "oct-inc", flow = FlowType.INCOME, amount = 10_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 10, 10)),
            tx(id = "nov-inc", flow = FlowType.INCOME, amount = 10_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 11, 10))
        )
        val depleted = AnalyticsCalculator.calculate(
            allTransactions = burnTxs,
            allAccounts = listOf(zeroCashBank),
            allCategories = allCategories,
            todayEpochDay = todayEpoch
        )
        val depletedRunway = depleted.runway as LiquidRunwayResult.Depleted
        assertEquals(Money(10_000_00L), depletedRunway.averageMonthlyConsumption)
        assertEquals(2, depletedRunway.zeroConsumptionMonthsInWindow)
    }

    @Test
    fun `savings rate handles zero income negative savings and excludes transfers and debt principal`() {
        val transactions = listOf(
            // Oct: zero income + 20k expense -> savings rate null
            tx(id = "oct-exp", flow = FlowType.EXPENSE, amount = 20_000_00L, sourceId = cashAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 10, 5)),
            // Nov: 100k income, 120k expense (100k groceries + 20k debt interest), 50k transfer, 30k principal -> consumption 120k, rate -20.0%
            tx(id = "nov-inc", flow = FlowType.INCOME, amount = 100_000_00L, sourceId = bankAcc.id, catId = salaryCat.id, date = LocalDate.of(2026, 11, 2)),
            tx(id = "nov-exp", flow = FlowType.EXPENSE, amount = 100_000_00L, sourceId = bankAcc.id, catId = diningSub.id, date = LocalDate.of(2026, 11, 8)),
            tx(id = "nov-int", flow = FlowType.EXPENSE, amount = 20_000_00L, sourceId = bankAcc.id, catId = interestCat.id, linkedGroupId = "g1", date = LocalDate.of(2026, 11, 12)),
            tx(id = "nov-prin", flow = FlowType.DEBT_PRINCIPAL_REPAYMENT, amount = 30_000_00L, sourceId = bankAcc.id, destId = loanAcc.id, linkedGroupId = "g1", date = LocalDate.of(2026, 11, 12)),
            tx(id = "nov-xfer", flow = FlowType.INTERNAL_TRANSFER, amount = 50_000_00L, sourceId = bankAcc.id, destId = cashAcc.id, date = LocalDate.of(2026, 11, 18))
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = listOf(bankAcc, cashAcc, loanAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS
        )

        val octPoint = summary.monthlySeries.first { it.yearMonth == YearMonth.of(2026, 10) }
        assertEquals(Money.ZERO, octPoint.pulse.income)
        assertEquals(Money(20_000_00L), octPoint.pulse.consumption)
        assertNull(octPoint.pulse.savingsRateBasisPoints)
        assertEquals("—", MonthlyPulseCalculator.formatBasisPointsPercent(octPoint.pulse.savingsRateBasisPoints))

        val novPoint = summary.monthlySeries.first { it.yearMonth == YearMonth.of(2026, 11) }
        assertEquals(Money(100_000_00L), novPoint.pulse.income)
        assertEquals(Money(120_000_00L), novPoint.pulse.consumption)
        assertEquals(Money(-20_000_00L), novPoint.pulse.netSavings)
        assertEquals(-2000L, novPoint.pulse.savingsRateBasisPoints)
        assertEquals("-20.0%", MonthlyPulseCalculator.formatBasisPointsPercent(novPoint.pulse.savingsRateBasisPoints))
    }

    @Test
    fun `category breakdown aggregates parent and subcategories and reconciles strictly`() {
        val transactions = listOf(
            tx(id = "t1", flow = FlowType.EXPENSE, amount = 30_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 11, 2)),
            tx(id = "t2", flow = FlowType.EXPENSE, amount = 10_000_00L, sourceId = cashAcc.id, catId = diningSub.id, date = LocalDate.of(2026, 11, 3)),
            // Direct transaction on parent Food category alongside child subcategories
            tx(id = "t3", flow = FlowType.EXPENSE, amount = 10_000_00L, sourceId = cashAcc.id, catId = foodParent.id, date = LocalDate.of(2026, 11, 4)),
            tx(id = "t4", flow = FlowType.EXPENSE, amount = 25_000_00L, sourceId = creditAcc.id, catId = interestCat.id, date = LocalDate.of(2026, 11, 5)),
            // Unclassified reconciliation expense
            tx(
                id = "t5",
                flow = FlowType.EXPENSE,
                amount = 25_000_00L,
                sourceId = cashAcc.id,
                catId = null,
                origin = TransactionOrigin.RECONCILIATION_ADJUSTMENT,
                date = LocalDate.of(2026, 11, 6)
            )
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = listOf(bankAcc, cashAcc, creditAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS,
            focusedMonth = YearMonth.of(2026, 11)
        )

        assertEquals(Money(100_000_00L), summary.scopePulse.consumption)
        assertEquals(3, summary.scopeExpenseBreakdown.size)
        assertEquals(
            summary.scopePulse.consumption.minorUnits,
            summary.scopeExpenseBreakdown.sumOf { it.amount.minorUnits }
        )

        val foodItem = summary.scopeExpenseBreakdown.first { it.id == foodParent.id }
        assertEquals(Money(50_000_00L), foodItem.amount)
        assertEquals(5000L, foodItem.shareBasisPoints)
        assertEquals(3, foodItem.subcategories.size)
        assertEquals(
            foodItem.amount.minorUnits,
            foodItem.subcategories.sumOf { it.amount.minorUnits }
        )
        assertEquals(groceriesSub.id, foodItem.subcategories[0].id)
        assertEquals(Money(30_000_00L), foodItem.subcategories[0].amount)
    }

    @Test
    fun `historical position reconstructs past net worth and liquid cash accurately`() {
        // Start of Oct: Bank 100k, Cash 50k, Credit 10k, Loan 100k -> Liquid=150k, Assets=150k, Liab=110k, NW=40k
        // Nov 10: Income +80k to Bank; Credit expense 20k -> Bank=180k, Cash=50k, Credit=30k, Loan=100k -> Liquid=230k, Liab=130k, NW=100k
        // Dec 2: Debt principal repayment 40k Bank->Loan + interest 5k from Bank; Transfer 20k Bank->Cash
        //        -> Bank=115k, Cash=70k, Credit=30k, Loan=60k -> Liquid=185k, Liab=90k, NW=95k
        val bankDec = bankAcc.copy(currentBalanceMinorUnits = 115_000_00L)
        val cashDec = cashAcc.copy(currentBalanceMinorUnits = 70_000_00L)
        val creditDec = creditAcc.copy(currentBalanceMinorUnits = 30_000_00L)
        val loanDec = loanAcc.copy(currentBalanceMinorUnits = 60_000_00L)
        val accounts = listOf(bankDec, cashDec, creditDec, loanDec)

        val transactions = listOf(
            tx(id = "nov-inc", flow = FlowType.INCOME, amount = 80_000_00L, sourceId = bankDec.id, catId = salaryCat.id, date = LocalDate.of(2026, 11, 10)),
            tx(id = "nov-crd", flow = FlowType.EXPENSE, amount = 20_000_00L, sourceId = creditDec.id, catId = diningSub.id, date = LocalDate.of(2026, 11, 15)),
            tx(id = "dec-prin", flow = FlowType.DEBT_PRINCIPAL_REPAYMENT, amount = 40_000_00L, sourceId = bankDec.id, destId = loanDec.id, linkedGroupId = "g1", date = LocalDate.of(2026, 12, 2)),
            tx(id = "dec-int", flow = FlowType.EXPENSE, amount = 5_000_00L, sourceId = bankDec.id, catId = interestCat.id, linkedGroupId = "g1", date = LocalDate.of(2026, 12, 2)),
            tx(id = "dec-xfer", flow = FlowType.INTERNAL_TRANSFER, amount = 20_000_00L, sourceId = bankDec.id, destId = cashDec.id, date = LocalDate.of(2026, 12, 3))
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = accounts,
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS
        )

        val octPos = summary.monthlySeries[0].endOfPeriodPosition
        assertEquals(Money(150_000_00L), octPos.liquidCash)
        assertEquals(Money(110_000_00L), octPos.totalLiabilities)
        assertEquals(Money(40_000_00L), octPos.netWorth)

        val novPos = summary.monthlySeries[1].endOfPeriodPosition
        assertEquals(Money(230_000_00L), novPos.liquidCash)
        assertEquals(Money(130_000_00L), novPos.totalLiabilities)
        assertEquals(Money(100_000_00L), novPos.netWorth)

        val decPos = summary.monthlySeries[2].endOfPeriodPosition
        val expectedCurrent = AccountPositionCalculator.calculate(accounts, includeArchived = false)
        assertEquals(expectedCurrent, decPos)
        assertEquals(Money(55_000_00L), summary.netWorthChangeOverHorizon)
    }

    @Test
    fun `historical reconstruction includes archived accounts while Now excludes them`() {
        // Active Bank ends at 350k (includes 50k transferred from Archived Old Wallet on Dec 2).
        // Old Wallet (archived) still holds 100k remaining balance; before Dec 2 it held 150k.
        val activeBank = bankAcc.copy(currentBalanceMinorUnits = 350_000_00L)
        val archivedOldWallet = archivedCashAcc.copy(currentBalanceMinorUnits = 100_000_00L)
        val accounts = listOf(activeBank, archivedOldWallet)
        val transactions = listOf(
            tx(
                id = "nov-inc-arch",
                flow = FlowType.INCOME,
                amount = 50_000_00L,
                sourceId = archivedOldWallet.id,
                catId = salaryCat.id,
                date = LocalDate.of(2026, 11, 10)
            ),
            tx(
                id = "dec-xfer-out",
                flow = FlowType.INTERNAL_TRANSFER,
                amount = 50_000_00L,
                sourceId = archivedOldWallet.id,
                destId = activeBank.id,
                date = LocalDate.of(2026, 12, 2)
            )
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = accounts,
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS
        )

        // Oct end (before Nov +50k to archived wallet and Dec 50k transfer): activeBank=300k, archived=100k -> 400k
        val octPos = summary.monthlySeries[0].endOfPeriodPosition
        assertEquals(Money(400_000_00L), octPos.netWorth)

        // Nov end (after Nov +50k income to archived wallet, before Dec transfer): activeBank=300k, archived=150k -> 450k
        val novPos = summary.monthlySeries[1].endOfPeriodPosition
        assertEquals(Money(450_000_00L), novPos.netWorth)

        // Dec (Now): excludes archived balance (100k), includes only activeBank (350k)
        val decPos = summary.monthlySeries[2].endOfPeriodPosition
        assertEquals(Money(350_000_00L), decPos.netWorth)
        assertEquals(summary.currentPosition, decPos)
    }

    @Test
    fun `net worth change over horizon starts from pre-horizon month end and best savings ignores inactive months`() {
        // Pre-horizon Sep ends with Bank=100k. Oct adds +20k -> Oct=120k. Nov has +20k inc & 20k exp (net 0).
        // Dec has transfer only (no income/consumption). Bank ends Dec at 120k -> change from Sep-end (100k) to Dec (120k) = +20k.
        val bankEnd = bankAcc.copy(currentBalanceMinorUnits = 120_000_00L)
        val cashEnd = cashAcc.copy(currentBalanceMinorUnits = 20_000_00L)
        val accounts = listOf(bankEnd, cashEnd)
        val transactions = listOf(
            tx(id = "oct-inc", flow = FlowType.INCOME, amount = 20_000_00L, sourceId = bankEnd.id, catId = salaryCat.id, date = LocalDate.of(2026, 10, 5)),
            tx(id = "nov-inc", flow = FlowType.INCOME, amount = 10_000_00L, sourceId = bankEnd.id, catId = salaryCat.id, date = LocalDate.of(2026, 11, 2)),
            tx(id = "nov-exp", flow = FlowType.EXPENSE, amount = 10_000_00L, sourceId = bankEnd.id, catId = groceriesSub.id, date = LocalDate.of(2026, 11, 10)),
            tx(id = "dec-xfer", flow = FlowType.INTERNAL_TRANSFER, amount = 20_000_00L, sourceId = bankEnd.id, destId = cashEnd.id, date = LocalDate.of(2026, 12, 1))
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = accounts,
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS
        )

        // Pre-horizon Sep-end NW: Bank=120k, Cash=0k (total 120k). Oct adds +20k (Oct-end=140k).
        // Dec-now total is Bank 120k + Cash 20k = 140k, so 3M change = Dec(140k) - Sep(120k) = +20k
        // (whereas comparing Oct-end 140k to Dec 140k would falsely report 0).
        assertEquals(Money(20_000_00L), summary.netWorthChangeOverHorizon)
        // Best net savings month should pick Oct (+20k), never transfer-only Dec (0)
        assertEquals(YearMonth.of(2026, 10), summary.spendingPatterns.bestNetSavingsMonth?.yearMonth)

        // When no horizon month has income or consumption (transfers only), bestNetSavingsMonth is null
        val transferOnlySummary = AnalyticsCalculator.calculate(
            allTransactions = listOf(
                tx(id = "dec-xfer-only", flow = FlowType.INTERNAL_TRANSFER, amount = 20_000_00L, sourceId = bankEnd.id, destId = cashEnd.id, date = LocalDate.of(2026, 12, 1))
            ),
            allAccounts = accounts,
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS
        )
        assertNull(transferOnlySummary.spendingPatterns.bestNetSavingsMonth)
    }

    @Test
    fun `legacy future dated transactions are excluded from cash flow without breaking current position`() {
        val transactions = listOf(
            tx(id = "sep-exp", flow = FlowType.EXPENSE, amount = 30_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 9, 10)),
            tx(id = "oct-exp", flow = FlowType.EXPENSE, amount = 30_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 10, 10)),
            tx(id = "nov-exp", flow = FlowType.EXPENSE, amount = 30_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 11, 10)),
            tx(id = "dec-future", flow = FlowType.EXPENSE, amount = 50_000_00L, sourceId = bankAcc.id, catId = groceriesSub.id, date = LocalDate.of(2026, 12, 20))
        )

        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = listOf(bankAcc),
            allCategories = allCategories,
            todayEpochDay = todayEpoch,
            horizon = AnalyticsHorizon.THREE_MONTHS
        )

        assertEquals(Money(60_000_00L), summary.horizonPulse.consumption) // Oct + Nov only; Dec 20 excluded
        assertEquals(summary.currentPosition, summary.monthlySeries.last().endOfPeriodPosition)
        assertTrue(summary.runway is LiquidRunwayResult.Available)
    }

    private fun account(
        id: String,
        name: String,
        type: AccountType,
        balance: Long,
        isArchived: Boolean = false
    ): AccountEntity = AccountEntity(
        id = id,
        name = name,
        type = type,
        currencyCode = "NGN",
        openingBalanceMinorUnits = balance,
        currentBalanceMinorUnits = balance,
        isArchived = isArchived,
        createdAtEpochMillis = 100L,
        updatedAtEpochMillis = 100L
    )

    private fun tx(
        id: String,
        flow: FlowType,
        amount: Long,
        sourceId: String,
        destId: String? = null,
        catId: String? = null,
        origin: TransactionOrigin = TransactionOrigin.STANDARD,
        linkedGroupId: String? = null,
        date: LocalDate
    ): TransactionEntity = TransactionEntity(
        id = id,
        flowType = flow,
        amountMinorUnits = amount,
        sourceAccountId = sourceId,
        destinationAccountId = destId,
        categoryId = catId,
        occurredDateEpochDay = date.toEpochDay(),
        origin = origin,
        linkedGroupId = linkedGroupId,
        createdAtEpochMillis = 200L,
        updatedAtEpochMillis = 200L
    )
}
