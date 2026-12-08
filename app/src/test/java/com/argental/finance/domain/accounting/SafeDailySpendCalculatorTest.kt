package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.BudgetProfileEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.FinancialCyclePreferences
import com.argental.finance.domain.model.BudgetPayFrequency
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.TransactionOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SafeDailySpendCalculatorTest {

    private val fixedCategory = CategoryEntity(
        id = "cat-rent",
        name = "Rent",
        parentCategoryId = "cat-housing",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    )

    private val interestCategory = CategoryEntity(
        id = "cat-sub-loan-interest",
        name = "Loan / Credit Interest",
        parentCategoryId = "cat-parent-debt-interest",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED,
        isSystem = true
    )

    private val essentialCategory = CategoryEntity(
        id = "cat-food",
        name = "Groceries",
        parentCategoryId = "cat-food-parent",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    )

    private val discretionaryCategory = CategoryEntity(
        id = "cat-fun",
        name = "Dining Out",
        parentCategoryId = "cat-lifestyle",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    )

    private val categoriesById = listOf(
        fixedCategory,
        interestCategory,
        essentialCategory,
        discretionaryCategory
    ).associateBy { it.id }

    private fun profile(
        expectedIncome: Long,
        fixedBills: Long,
        savingsTarget: Long
    ) = BudgetProfileEntity(
        yearMonth = "2026-12",
        expectedMonthlyIncomeMinorUnits = expectedIncome,
        committedFixedBillsMinorUnits = fixedBills,
        monthlySavingsTargetMinorUnits = savingsTarget,
        updatedAtEpochMillis = 1L
    )

    private fun tx(
        id: String,
        flowType: FlowType,
        amount: Long,
        categoryId: String?,
        date: LocalDate,
        origin: TransactionOrigin = TransactionOrigin.STANDARD,
        reconciliationAccountDirection: LedgerDirection? = null
    ) = TransactionEntity(
        id = id,
        flowType = flowType,
        amountMinorUnits = amount,
        sourceAccountId = "acc-bank",
        destinationAccountId = if (flowType == FlowType.INTERNAL_TRANSFER || flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) "acc-dest" else null,
        categoryId = categoryId,
        occurredDateEpochDay = date.toEpochDay(),
        origin = origin,
        createdAtEpochMillis = 1L,
        updatedAtEpochMillis = 1L,
        reconciliationAccountDirection = reconciliationAccountDirection
    )

    @Test
    fun `missing profile or zero income returns explicit unavailable state`() {
        val today = LocalDate.of(2026, 12, 4).toEpochDay()
        val prefs = FinancialCyclePreferences()

        val noProfile = SafeDailySpendCalculator.calculate(
            budgetProfile = null,
            cyclePreferences = prefs,
            todayEpochDay = today,
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        )
        assertTrue(noProfile is SafeDailySpendResult.Unavailable)
        assertEquals(
            SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE,
            (noProfile as SafeDailySpendResult.Unavailable).reason
        )

        val zeroIncome = SafeDailySpendCalculator.calculate(
            budgetProfile = profile(expectedIncome = 0L, fixedBills = 50_000_00L, savingsTarget = 0L),
            cyclePreferences = prefs,
            todayEpochDay = today,
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        )
        assertTrue(zeroIncome is SafeDailySpendResult.Unavailable)
        assertEquals(
            SafeDailySpendUnavailableReason.MISSING_OR_ZERO_INCOME,
            (zeroIncome as SafeDailySpendResult.Unavailable).reason
        )
    }

    @Test
    fun `custom monthly biweekly and weekly periods cross calendar boundaries without reset`() {
        // Custom day 25th checked on Dec 3 -> Nov 25 .. Dec 24 (30 days)
        val dec3 = LocalDate.of(2026, 12, 3)
        val customPeriod = SafeDailySpendCalculator.resolvePeriod(
            todayEpochDay = dec3.toEpochDay(),
            preferences = FinancialCyclePreferences(
                payFrequency = BudgetPayFrequency.MONTHLY_CUSTOM_DAY,
                customStartDayOfMonth = 25
            )
        )
        assertEquals(LocalDate.of(2026, 11, 25).toEpochDay(), customPeriod.startEpochDay)
        assertEquals(LocalDate.of(2026, 12, 24).toEpochDay(), customPeriod.endEpochDay)
        assertEquals(30, customPeriod.totalDays)
        assertEquals(9, customPeriod.elapsedDayNumber)
        assertEquals(22, customPeriod.daysRemainingIncludingToday)

        // Custom day 31st clamps safely in February (non-leap year 2026)
        val feb15 = LocalDate.of(2026, 2, 15)
        val clampedPeriod = SafeDailySpendCalculator.resolvePeriod(
            todayEpochDay = feb15.toEpochDay(),
            preferences = FinancialCyclePreferences(
                payFrequency = BudgetPayFrequency.MONTHLY_CUSTOM_DAY,
                customStartDayOfMonth = 31
            )
        )
        assertEquals(LocalDate.of(2026, 1, 31).toEpochDay(), clampedPeriod.startEpochDay)
        assertEquals(LocalDate.of(2026, 2, 27).toEpochDay(), clampedPeriod.endEpochDay)

        // Biweekly anchored Nov 23 -> Nov 23 .. Dec 6 (14 days) when today is Dec 2
        val biweekly = SafeDailySpendCalculator.resolvePeriod(
            todayEpochDay = LocalDate.of(2026, 12, 2).toEpochDay(),
            preferences = FinancialCyclePreferences(
                payFrequency = BudgetPayFrequency.BIWEEKLY,
                cycleAnchorEpochDay = LocalDate.of(2026, 11, 23).toEpochDay()
            )
        )
        assertEquals(LocalDate.of(2026, 11, 23).toEpochDay(), biweekly.startEpochDay)
        assertEquals(LocalDate.of(2026, 12, 6).toEpochDay(), biweekly.endEpochDay)
        assertEquals(14, biweekly.totalDays)

        // Weekly anchored Nov 30 -> Nov 30 .. Dec 6 (7 days)
        val weekly = SafeDailySpendCalculator.resolvePeriod(
            todayEpochDay = LocalDate.of(2026, 12, 2).toEpochDay(),
            preferences = FinancialCyclePreferences(
                payFrequency = BudgetPayFrequency.WEEKLY,
                cycleAnchorEpochDay = LocalDate.of(2026, 11, 30).toEpochDay()
            )
        )
        assertEquals(LocalDate.of(2026, 11, 30).toEpochDay(), weekly.startEpochDay)
        assertEquals(LocalDate.of(2026, 12, 6).toEpochDay(), weekly.endEpochDay)
        assertEquals(7, weekly.totalDays)
    }

    @Test
    fun `paying fixed commitment does not double subtract while overrun shrinks variable pool`() {
        val today = LocalDate.of(2026, 12, 1)
        val prefs = FinancialCyclePreferences(payFrequency = BudgetPayFrequency.MONTHLY_CALENDAR)
        // Pool: 300k income - 80k fixed - 30k savings = 190k
        val budget = profile(
            expectedIncome = 300_000_00L,
            fixedBills = 80_000_00L,
            savingsTarget = 30_000_00L
        )

        // Paid 50k rent (under 80k fixed budget) -> 30k remains reserved, pool stays 190k
        val underBudget = SafeDailySpendCalculator.calculate(
            budgetProfile = budget,
            cyclePreferences = prefs,
            todayEpochDay = today.toEpochDay(),
            periodTransactions = listOf(
                tx("1", FlowType.EXPENSE, 50_000_00L, fixedCategory.id, today)
            ),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated

        assertEquals(50_000_00L, underBudget.actualFixedExpenses.minorUnits)
        assertEquals(30_000_00L, underBudget.unpaidFixedReserved.minorUnits)
        assertEquals(0L, underBudget.fixedOverrun.minorUnits)
        assertEquals(80_000_00L, underBudget.effectiveFixedDeduction.minorUnits)
        assertEquals(190_000_00L, underBudget.variablePoolTotal.minorUnits)

        // Add 45k fixed overrun (total fixed = 95k > 80k) -> 15k overrun shrinks pool to 175k
        val overrun = SafeDailySpendCalculator.calculate(
            budgetProfile = budget,
            cyclePreferences = prefs,
            todayEpochDay = today.toEpochDay(),
            periodTransactions = listOf(
                tx("1", FlowType.EXPENSE, 50_000_00L, fixedCategory.id, today),
                tx("2", FlowType.EXPENSE, 45_000_00L, fixedCategory.id, today)
            ),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated

        assertEquals(95_000_00L, overrun.actualFixedExpenses.minorUnits)
        assertEquals(0L, overrun.unpaidFixedReserved.minorUnits)
        assertEquals(15_000_00L, overrun.fixedOverrun.minorUnits)
        assertEquals(95_000_00L, overrun.effectiveFixedDeduction.minorUnits)
        assertEquals(175_000_00L, overrun.variablePoolTotal.minorUnits)
    }

    @Test
    fun `transfers debt principal and reconciliation adjustments are excluded while loan interest counts in fixed consumption`() {
        val today = LocalDate.of(2026, 12, 1)
        val prefs = FinancialCyclePreferences(payFrequency = BudgetPayFrequency.MONTHLY_CALENDAR)
        // Pool: 310k - 80k fixed - 30k savings = 200k
        val budget = profile(
            expectedIncome = 310_000_00L,
            fixedBills = 80_000_00L,
            savingsTarget = 30_000_00L
        )

        val res = SafeDailySpendCalculator.calculate(
            budgetProfile = budget,
            cyclePreferences = prefs,
            todayEpochDay = today.toEpochDay(),
            periodTransactions = listOf(
                // Savings transfer must NOT shrink pool beyond savingsTarget
                tx("tr1", FlowType.INTERNAL_TRANSFER, 30_000_00L, null, today),
                // Debt principal repayment must NOT count as consumption
                tx("dp1", FlowType.DEBT_PRINCIPAL_REPAYMENT, 40_000_00L, null, today),
                // Reconciliation adjustment must NEVER distort fixed or variable spend
                tx(
                    id = "rec1",
                    flowType = FlowType.RECONCILIATION_ADJUSTMENT,
                    amount = 25_000_00L,
                    categoryId = null,
                    date = today,
                    origin = TransactionOrigin.RECONCILIATION_ADJUSTMENT,
                    reconciliationAccountDirection = LedgerDirection.CREDIT
                ),
                // Interest IS FIXED_COMMITTED consumption (paid within 80k fixed budget)
                tx("int1", FlowType.EXPENSE, 10_000_00L, interestCategory.id, today),
                // Variable essential & discretionary & unclassified expenses
                tx("v1", FlowType.EXPENSE, 5_000_00L, essentialCategory.id, today),
                tx("d1", FlowType.EXPENSE, 3_000_00L, discretionaryCategory.id, today),
                tx("u1", FlowType.EXPENSE, 2_000_00L, "missing-cat", today)
            ),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated

        assertEquals(10_000_00L, res.actualFixedExpenses.minorUnits)
        assertEquals(70_000_00L, res.unpaidFixedReserved.minorUnits)
        assertEquals(200_000_00L, res.variablePoolTotal.minorUnits)
        assertEquals(30_000_00L, res.internalTransfersExcluded.minorUnits)
        assertEquals(40_000_00L, res.debtPrincipalRepaymentsExcluded.minorUnits)
        assertEquals(10_000_00L, res.totalVariableSpentToday.minorUnits)
        assertEquals(190_000_00L, res.remainingVariablePoolNow.minorUnits)
    }

    @Test
    fun `daily rollover boosts allowance after zero spend day and yesterday deficit reduces subsequent days`() {
        val anchor = LocalDate.of(2026, 11, 25)
        val prefs = FinancialCyclePreferences(
            payFrequency = BudgetPayFrequency.BIWEEKLY,
            cycleAnchorEpochDay = anchor.toEpochDay()
        )
        val budget = profile(
            expectedIncome = 14_000_00L,
            fixedBills = 0L,
            savingsTarget = 0L
        )

        // Day 1 (Nov 25): FirstDayOfPeriod, 14 days left -> 1,000/day
        val day1 = SafeDailySpendCalculator.calculate(
            budgetProfile = budget,
            cyclePreferences = prefs,
            todayEpochDay = anchor.toEpochDay(),
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated
        assertEquals(YesterdaySpendOutcome.FirstDayOfPeriod, day1.yesterdayOutcome)
        assertEquals(1_000_00L, day1.startOfTodayDailyAllowance.minorUnits)

        // Day 2 (Nov 26) after 0 spend on Day 1: yesterday surplus = 1,000, today = 14,000 / 13 = 1,076.92
        val day2 = SafeDailySpendCalculator.calculate(
            budgetProfile = budget,
            cyclePreferences = prefs,
            todayEpochDay = anchor.plusDays(1).toEpochDay(),
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated
        assertTrue(day2.yesterdayOutcome is YesterdaySpendOutcome.Surplus)
        assertEquals(1_000_00L, (day2.yesterdayOutcome as YesterdaySpendOutcome.Surplus).surplusAmount.minorUnits)
        assertEquals(14_000_00L / 13L, day2.startOfTodayDailyAllowance.minorUnits)

        // Suppose user overspent on Day 2 (Nov 26) by spending 4,000 (allowance was 1,076.92)
        val day2OverspendTx = tx("ov1", FlowType.EXPENSE, 4_000_00L, discretionaryCategory.id, anchor.plusDays(1))

        // Day 3 (Nov 27): 12 days remaining, pool left = 10,000 -> 10,000 / 12 = 833.33/day; yesterday deficit = 4,000 - 1,076.92
        val day3 = SafeDailySpendCalculator.calculate(
            budgetProfile = budget,
            cyclePreferences = prefs,
            todayEpochDay = anchor.plusDays(2).toEpochDay(),
            periodTransactions = listOf(day2OverspendTx),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated
        assertTrue(day3.yesterdayOutcome is YesterdaySpendOutcome.Deficit)
        val expectedDeficit = 4_000_00L - (14_000_00L / 13L)
        assertEquals(expectedDeficit, (day3.yesterdayOutcome as YesterdaySpendOutcome.Deficit).deficitAmount.minorUnits)
        assertEquals(10_000_00L / 12L, day3.startOfTodayDailyAllowance.minorUnits)
    }

    @Test
    fun `negative or exhausted variable pool clamps allowance to zero with explicit deficit`() {
        val today = LocalDate.of(2026, 12, 4)
        val prefs = FinancialCyclePreferences(payFrequency = BudgetPayFrequency.MONTHLY_CALENDAR)
        // Commitments + savings exceed income: 100k - 80k - 30k = -10k pool
        val overCommitted = profile(
            expectedIncome = 100_000_00L,
            fixedBills = 80_000_00L,
            savingsTarget = 30_000_00L
        )
        val res = SafeDailySpendCalculator.calculate(
            budgetProfile = overCommitted,
            cyclePreferences = prefs,
            todayEpochDay = today.toEpochDay(),
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated

        assertEquals(0L, res.startOfTodayDailyAllowance.minorUnits)
        assertEquals(0L, res.safeToSpendToday.minorUnits)
        assertTrue(res.isPoolExhausted)
        assertFalse(res.isTodayOverspent)
        assertEquals(10_000_00L, res.poolDeficitAmount.minorUnits)
    }

    @Test
    fun `supports 0 2 and 3 decimal currency minor unit precision cleanly`() {
        val dec1 = LocalDate.of(2026, 12, 1)
        val prefs = FinancialCyclePreferences(payFrequency = BudgetPayFrequency.WEEKLY, cycleAnchorEpochDay = dec1.toEpochDay())

        // 0-decimal (JPY): 7,000 JPY over 7 days = 1,000 JPY/day
        val jpyRes = SafeDailySpendCalculator.calculate(
            budgetProfile = profile(expectedIncome = 7_000L, fixedBills = 0L, savingsTarget = 0L),
            cyclePreferences = prefs,
            todayEpochDay = dec1.toEpochDay(),
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated
        assertEquals("¥1,000", MoneyFormatter.format(jpyRes.safeToSpendToday, SupportedCurrency.JPY))

        // 2-decimal (USD): $70.00 (7,000 cents) over 7 days = $10.00/day
        val usdRes = SafeDailySpendCalculator.calculate(
            budgetProfile = profile(expectedIncome = 7_000L, fixedBills = 0L, savingsTarget = 0L),
            cyclePreferences = prefs,
            todayEpochDay = dec1.toEpochDay(),
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated
        assertEquals("$10.00", MoneyFormatter.format(usdRes.safeToSpendToday, SupportedCurrency.USD))

        // 3-decimal (KWD): KD 70.000 (70,000 fils) over 7 days = KD 10.000/day
        val kwdRes = SafeDailySpendCalculator.calculate(
            budgetProfile = profile(expectedIncome = 70_000L, fixedBills = 0L, savingsTarget = 0L),
            cyclePreferences = prefs,
            todayEpochDay = dec1.toEpochDay(),
            periodTransactions = emptyList(),
            categoriesById = categoriesById
        ) as SafeDailySpendResult.Calculated
        assertEquals("KD 10.000", MoneyFormatter.format(kwdRes.safeToSpendToday, SupportedCurrency.KWD))
    }
}
