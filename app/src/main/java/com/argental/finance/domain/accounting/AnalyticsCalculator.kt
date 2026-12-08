package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth

enum class AnalyticsHorizon(
    val months: Int,
    val label: String
) {
    THREE_MONTHS(months = 3, label = "3M"),
    SIX_MONTHS(months = 6, label = "6M"),
    TWELVE_MONTHS(months = 12, label = "12M")
}

sealed interface LiquidRunwayResult {
    val liquidCash: Money
    val baselineWindowStartMonth: YearMonth
    val baselineWindowEndMonth: YearMonth

    data class InsufficientHistory(
        override val liquidCash: Money,
        override val baselineWindowStartMonth: YearMonth,
        override val baselineWindowEndMonth: YearMonth,
        val completedMonthsTracked: Int,
        val requiredCompletedMonths: Int = 3,
        val earliestTrackedMonth: YearMonth?
    ) : LiquidRunwayResult

    data class NoConsumptionBaseline(
        override val liquidCash: Money,
        override val baselineWindowStartMonth: YearMonth,
        override val baselineWindowEndMonth: YearMonth,
        val completedMonthsTracked: Int = 3
    ) : LiquidRunwayResult

    data class Depleted(
        override val liquidCash: Money,
        override val baselineWindowStartMonth: YearMonth,
        override val baselineWindowEndMonth: YearMonth,
        val averageMonthlyConsumption: Money,
        val zeroConsumptionMonthsInWindow: Int
    ) : LiquidRunwayResult

    data class Available(
        override val liquidCash: Money,
        override val baselineWindowStartMonth: YearMonth,
        override val baselineWindowEndMonth: YearMonth,
        val averageMonthlyConsumption: Money,
        val threeMonthTotalConsumption: Money,
        val runwayMonthsTenths: Long,
        val estimatedDays: Long,
        val zeroConsumptionMonthsInWindow: Int
    ) : LiquidRunwayResult
}

data class MonthlyAnalyticsPoint(
    val yearMonth: YearMonth,
    val pulse: MonthlyPulseSummary,
    val endOfPeriodPosition: AccountPositionSummary,
    val isCurrentIncompleteMonth: Boolean
)

data class SubcategoryBreakdownItem(
    val id: String,
    val name: String,
    val amount: Money,
    val shareOfTotalBasisPoints: Long?,
    val shareOfParentBasisPoints: Long?,
    val transactionCount: Int,
    val isArchived: Boolean
)

data class CategoryBreakdownItem(
    val id: String,
    val name: String,
    val economicClassification: EconomicClassification?,
    val amount: Money,
    val shareBasisPoints: Long?,
    val transactionCount: Int,
    val isArchived: Boolean,
    val isUnclassified: Boolean,
    val subcategories: List<SubcategoryBreakdownItem>
)

data class SpendingPatternsSummary(
    val previousCompletedMonth: YearMonth,
    val priorCompletedMonth: YearMonth,
    val previousCompletedMonthConsumption: Money,
    val priorCompletedMonthConsumption: Money,
    val monthOverMonthDelta: Money,
    val monthOverMonthDeltaBasisPoints: Long?,
    val topExpenseCategory: CategoryBreakdownItem?,
    val topIncomeCategory: CategoryBreakdownItem?,
    val highestConsumptionMonth: MonthlyAnalyticsPoint?,
    val bestNetSavingsMonth: MonthlyAnalyticsPoint?
)

data class AnalyticsSummary(
    val todayEpochDay: Long,
    val currentYearMonth: YearMonth,
    val selectedHorizon: AnalyticsHorizon,
    val focusedMonth: YearMonth?,
    val hasAnyTransactions: Boolean,
    val hasActiveAccounts: Boolean,
    val currentPosition: AccountPositionSummary,
    val runway: LiquidRunwayResult,
    val monthlySeries: List<MonthlyAnalyticsPoint>,
    val horizonPulse: MonthlyPulseSummary,
    val scopePulse: MonthlyPulseSummary,
    val scopeIncomeBreakdown: List<CategoryBreakdownItem>,
    val scopeExpenseBreakdown: List<CategoryBreakdownItem>,
    val spendingPatterns: SpendingPatternsSummary,
    val netWorthChangeOverHorizon: Money,
    val netWorthChangeBasisPoints: Long?
)

object AnalyticsCalculator {

    private const val REQUIRED_RUNWAY_MONTHS = 3
    private val THREE = BigInteger.valueOf(3L)
    private val THIRTY = BigInteger.valueOf(30L)
    private val NINETY = BigInteger.valueOf(90L)
    private val TWO = BigInteger.valueOf(2L)

    fun calculate(
        allTransactions: List<TransactionEntity>,
        allAccounts: List<AccountEntity>,
        allCategories: List<CategoryEntity>,
        todayEpochDay: Long,
        horizon: AnalyticsHorizon = AnalyticsHorizon.SIX_MONTHS,
        focusedMonth: YearMonth? = null
    ): AnalyticsSummary {
        val todayLocalDate = LocalDate.ofEpochDay(todayEpochDay)
        val currentYearMonth = YearMonth.from(todayLocalDate)
        val categoriesById = allCategories.associateBy { it.id }
        val activeAccounts = allAccounts.filter { !it.isArchived }
        val currentPosition = AccountPositionCalculator.calculate(allAccounts, includeArchived = false)

        // Exclude any legacy future-dated rows from historical/MTD cash flow & runway baselines
        // while keeping current account balances and backward balance reconstruction exact.
        val effectiveTransactions = allTransactions.filter { it.occurredDateEpochDay <= todayEpochDay }
        val cashFlowTransactions = effectiveTransactions.filter { !isReconciliationTransaction(it) }
        val txsByMonth = cashFlowTransactions.groupBy { tx ->
            YearMonth.from(LocalDate.ofEpochDay(tx.occurredDateEpochDay))
        }
        val earliestTrackedMonth = txsByMonth.keys.minOrNull()

        val pulseCache = linkedMapOf<YearMonth, MonthlyPulseSummary>()
        fun pulseFor(yearMonth: YearMonth): MonthlyPulseSummary {
            return pulseCache.getOrPut(yearMonth) {
                MonthlyPulseCalculator.calculateMonthlyPulse(
                    monthTransactions = txsByMonth[yearMonth].orEmpty(),
                    categoriesById = categoriesById
                )
            }
        }

        val runway = calculateLiquidRunway(
            liquidCash = currentPosition.liquidCash,
            currentYearMonth = currentYearMonth,
            earliestTrackedMonth = earliestTrackedMonth,
            pulseProvider = ::pulseFor
        )

        val horizonMonths = (horizon.months - 1 downTo 0).map { offset ->
            currentYearMonth.minusMonths(offset.toLong())
        }
        val preHorizonMonth = horizonMonths.first().minusMonths(1L)
        val monthsToReconstruct = listOf(preHorizonMonth) + horizonMonths
        val historicalPositionsByMonth = reconstructMonthlyPositions(
            allTransactions = allTransactions,
            allAccounts = allAccounts,
            activeAccounts = activeAccounts,
            monthsChronological = monthsToReconstruct,
            currentYearMonth = currentYearMonth
        )

        val monthlySeries = horizonMonths.map { month ->
            MonthlyAnalyticsPoint(
                yearMonth = month,
                pulse = pulseFor(month),
                endOfPeriodPosition = historicalPositionsByMonth.getValue(month),
                isCurrentIncompleteMonth = month == currentYearMonth
            )
        }

        val validFocusedMonth = focusedMonth?.takeIf { it in horizonMonths }
        val horizonTransactions = horizonMonths.flatMap { month ->
            txsByMonth[month].orEmpty()
        }
        val horizonPulse = MonthlyPulseCalculator.calculateMonthlyPulse(
            monthTransactions = horizonTransactions,
            categoriesById = categoriesById
        )

        val scopeTransactions = if (validFocusedMonth != null) {
            txsByMonth[validFocusedMonth].orEmpty()
        } else {
            horizonTransactions
        }
        val scopePulse = if (validFocusedMonth != null) {
            pulseFor(validFocusedMonth)
        } else {
            horizonPulse
        }

        val scopeIncomeBreakdown = buildCategoryBreakdown(
            transactions = scopeTransactions,
            targetFlowType = FlowType.INCOME,
            totalBasisMinor = scopePulse.income.minorUnits,
            categoriesById = categoriesById
        )
        val scopeExpenseBreakdown = buildCategoryBreakdown(
            transactions = scopeTransactions,
            targetFlowType = FlowType.EXPENSE,
            totalBasisMinor = scopePulse.consumption.minorUnits,
            categoriesById = categoriesById
        )

        val prevCompletedMonth = currentYearMonth.minusMonths(1L)
        val priorCompletedMonth = currentYearMonth.minusMonths(2L)
        val prevPulse = pulseFor(prevCompletedMonth)
        val priorPulse = pulseFor(priorCompletedMonth)
        val momDelta = prevPulse.consumption - priorPulse.consumption
        val momDeltaBps = MonthlyPulseCalculator.computeRateBasisPoints(
            numeratorMinor = momDelta.minorUnits,
            denominatorMinor = priorPulse.consumption.minorUnits
        )

        val spendingPatterns = SpendingPatternsSummary(
            previousCompletedMonth = prevCompletedMonth,
            priorCompletedMonth = priorCompletedMonth,
            previousCompletedMonthConsumption = prevPulse.consumption,
            priorCompletedMonthConsumption = priorPulse.consumption,
            monthOverMonthDelta = momDelta,
            monthOverMonthDeltaBasisPoints = momDeltaBps,
            topExpenseCategory = scopeExpenseBreakdown.firstOrNull(),
            topIncomeCategory = scopeIncomeBreakdown.firstOrNull(),
            highestConsumptionMonth = monthlySeries
                .filter { it.pulse.consumption.isPositive }
                .maxByOrNull { it.pulse.consumption.minorUnits },
            bestNetSavingsMonth = monthlySeries
                .filter { it.pulse.income.isPositive || it.pulse.consumption.isPositive }
                .maxByOrNull { it.pulse.netSavings.minorUnits }
        )

        val preHorizonNetWorth = historicalPositionsByMonth.getValue(preHorizonMonth).netWorth
        val latestNetWorth = monthlySeries.last().endOfPeriodPosition.netWorth
        val netWorthDelta = latestNetWorth - preHorizonNetWorth
        val netWorthDeltaBps = MonthlyPulseCalculator.computeRateBasisPoints(
            numeratorMinor = netWorthDelta.minorUnits,
            denominatorMinor = preHorizonNetWorth.minorUnits
        )

        return AnalyticsSummary(
            todayEpochDay = todayEpochDay,
            currentYearMonth = currentYearMonth,
            selectedHorizon = horizon,
            focusedMonth = validFocusedMonth,
            hasAnyTransactions = effectiveTransactions.isNotEmpty(),
            hasActiveAccounts = activeAccounts.isNotEmpty(),
            currentPosition = currentPosition,
            runway = runway,
            monthlySeries = monthlySeries,
            horizonPulse = horizonPulse,
            scopePulse = scopePulse,
            scopeIncomeBreakdown = scopeIncomeBreakdown,
            scopeExpenseBreakdown = scopeExpenseBreakdown,
            spendingPatterns = spendingPatterns,
            netWorthChangeOverHorizon = netWorthDelta,
            netWorthChangeBasisPoints = netWorthDeltaBps
        )
    }

    fun formatRunwayMonths(runwayMonthsTenths: Long): String {
        if (runwayMonthsTenths <= 0L) return "< 0.1 months"
        val whole = runwayMonthsTenths / 10L
        val tenth = runwayMonthsTenths % 10L
        val unit = if (whole == 1L && tenth == 0L) "month" else "months"
        return "$whole.$tenth $unit"
    }

    private fun calculateLiquidRunway(
        liquidCash: Money,
        currentYearMonth: YearMonth,
        earliestTrackedMonth: YearMonth?,
        pulseProvider: (YearMonth) -> MonthlyPulseSummary
    ): LiquidRunwayResult {
        val windowStart = currentYearMonth.minusMonths(REQUIRED_RUNWAY_MONTHS.toLong())
        val windowEnd = currentYearMonth.minusMonths(1L)
        val completedMonths = listOf(
            windowStart,
            windowStart.plusMonths(1L),
            windowEnd
        )

        // Conservative tracking rule: every one of the 3 completed baseline months must have
        // at least one ordinary transaction so unrecorded months (or adjustment-only months)
        // are never treated as zero spend.
        val pulses = completedMonths.map { pulseProvider(it) }
        val completedMonthsTracked = pulses.count { it.transactionCountInMonth > 0 }
        if (completedMonthsTracked < REQUIRED_RUNWAY_MONTHS) {
            return LiquidRunwayResult.InsufficientHistory(
                liquidCash = liquidCash,
                baselineWindowStartMonth = windowStart,
                baselineWindowEndMonth = windowEnd,
                completedMonthsTracked = completedMonthsTracked,
                requiredCompletedMonths = REQUIRED_RUNWAY_MONTHS,
                earliestTrackedMonth = earliestTrackedMonth
            )
        }

        var threeMonthTotalMinor = 0L
        var zeroConsumptionMonths = 0
        for (pulse in pulses) {
            val monthConsumption = pulse.consumption.minorUnits
            if (monthConsumption == 0L) {
                zeroConsumptionMonths++
            }
            threeMonthTotalMinor = java.lang.Math.addExact(threeMonthTotalMinor, monthConsumption)
        }

        if (threeMonthTotalMinor <= 0L) {
            return LiquidRunwayResult.NoConsumptionBaseline(
                liquidCash = liquidCash,
                baselineWindowStartMonth = windowStart,
                baselineWindowEndMonth = windowEnd,
                completedMonthsTracked = REQUIRED_RUNWAY_MONTHS
            )
        }

        val averageMonthlyMinor = roundPositiveDivide(
            numerator = BigInteger.valueOf(threeMonthTotalMinor),
            denominator = THREE
        )
        val averageMonthlyConsumption = Money(averageMonthlyMinor)

        if (liquidCash.minorUnits <= 0L) {
            return LiquidRunwayResult.Depleted(
                liquidCash = liquidCash,
                baselineWindowStartMonth = windowStart,
                baselineWindowEndMonth = windowEnd,
                averageMonthlyConsumption = averageMonthlyConsumption,
                zeroConsumptionMonthsInWindow = zeroConsumptionMonths
            )
        }

        val cashBig = BigInteger.valueOf(liquidCash.minorUnits)
        val totalBig = BigInteger.valueOf(threeMonthTotalMinor)

        // Compute months in tenths directly from (liquidCash * 3) / threeMonthTotalConsumption to avoid double rounding.
        val runwayTenths = roundPositiveDivide(cashBig * THIRTY, totalBig)
        val estimatedDays = roundPositiveDivide(cashBig * NINETY, totalBig)

        return LiquidRunwayResult.Available(
            liquidCash = liquidCash,
            baselineWindowStartMonth = windowStart,
            baselineWindowEndMonth = windowEnd,
            averageMonthlyConsumption = averageMonthlyConsumption,
            threeMonthTotalConsumption = Money(threeMonthTotalMinor),
            runwayMonthsTenths = runwayTenths,
            estimatedDays = estimatedDays,
            zeroConsumptionMonthsInWindow = zeroConsumptionMonths
        )
    }

    private fun buildCategoryBreakdown(
        transactions: List<TransactionEntity>,
        targetFlowType: FlowType,
        totalBasisMinor: Long,
        categoriesById: Map<String, CategoryEntity>
    ): List<CategoryBreakdownItem> {
        val matching = transactions.filter {
            it.flowType == targetFlowType && !isReconciliationTransaction(it)
        }
        if (matching.isEmpty()) return emptyList()

        data class SubAccumulator(
            val id: String,
            val name: String,
            val isArchived: Boolean,
            var totalMinor: Long = 0L,
            var count: Int = 0
        )

        data class ParentAccumulator(
            val id: String,
            val name: String,
            val economicClassification: EconomicClassification?,
            val isArchived: Boolean,
            val isUnclassified: Boolean,
            var totalMinor: Long = 0L,
            var directMinor: Long = 0L,
            var directCount: Int = 0,
            var totalCount: Int = 0,
            val children: LinkedHashMap<String, SubAccumulator> = linkedMapOf()
        )

        val parents = linkedMapOf<String, ParentAccumulator>()

        for (tx in matching) {
            val category = tx.categoryId?.let { categoriesById[it] }
            if (category == null) {
                val unclassified = parents.getOrPut(UNCLASSIFIED_KEY) {
                    ParentAccumulator(
                        id = UNCLASSIFIED_KEY,
                        name = "Unclassified",
                        economicClassification = null,
                        isArchived = false,
                        isUnclassified = true
                    )
                }
                unclassified.totalMinor = java.lang.Math.addExact(unclassified.totalMinor, tx.amountMinorUnits)
                unclassified.totalCount++
                continue
            }

            val parentEntity = category.parentCategoryId?.let { categoriesById[it] } ?: category
            val isChild = parentEntity.id != category.id
            val parentAcc = parents.getOrPut(parentEntity.id) {
                ParentAccumulator(
                    id = parentEntity.id,
                    name = parentEntity.name,
                    economicClassification = if (targetFlowType == FlowType.EXPENSE) {
                        parentEntity.economicClassification ?: category.economicClassification
                    } else {
                        null
                    },
                    isArchived = parentEntity.isArchived,
                    isUnclassified = false
                )
            }
            parentAcc.totalMinor = java.lang.Math.addExact(parentAcc.totalMinor, tx.amountMinorUnits)
            parentAcc.totalCount++

            if (isChild) {
                val childAcc = parentAcc.children.getOrPut(category.id) {
                    SubAccumulator(
                        id = category.id,
                        name = category.name,
                        isArchived = category.isArchived
                    )
                }
                childAcc.totalMinor = java.lang.Math.addExact(childAcc.totalMinor, tx.amountMinorUnits)
                childAcc.count++
            } else {
                parentAcc.directMinor = java.lang.Math.addExact(parentAcc.directMinor, tx.amountMinorUnits)
                parentAcc.directCount++
            }
        }

        return parents.values
            .map { parent ->
                val rawChildren = parent.children.values.toMutableList()
                if (rawChildren.isNotEmpty() && parent.directMinor > 0L) {
                    rawChildren.add(
                        SubAccumulator(
                            id = "${parent.id}:direct",
                            name = "${parent.name} (General)",
                            isArchived = parent.isArchived,
                            totalMinor = parent.directMinor,
                            count = parent.directCount
                        )
                    )
                }

                val subItems = rawChildren
                    .sortedWith(
                        compareByDescending<SubAccumulator> { it.totalMinor }
                            .thenBy { it.name.lowercase() }
                    )
                    .map { child ->
                        SubcategoryBreakdownItem(
                            id = child.id,
                            name = child.name,
                            amount = Money(child.totalMinor),
                            shareOfTotalBasisPoints = MonthlyPulseCalculator.computeRateBasisPoints(
                                numeratorMinor = child.totalMinor,
                                denominatorMinor = totalBasisMinor
                            ),
                            shareOfParentBasisPoints = MonthlyPulseCalculator.computeRateBasisPoints(
                                numeratorMinor = child.totalMinor,
                                denominatorMinor = parent.totalMinor
                            ),
                            transactionCount = child.count,
                            isArchived = child.isArchived
                        )
                    }

                CategoryBreakdownItem(
                    id = parent.id,
                    name = parent.name,
                    economicClassification = parent.economicClassification,
                    amount = Money(parent.totalMinor),
                    shareBasisPoints = MonthlyPulseCalculator.computeRateBasisPoints(
                        numeratorMinor = parent.totalMinor,
                        denominatorMinor = totalBasisMinor
                    ),
                    transactionCount = parent.totalCount,
                    isArchived = parent.isArchived,
                    isUnclassified = parent.isUnclassified,
                    subcategories = subItems
                )
            }
            .sortedWith(
                compareByDescending<CategoryBreakdownItem> { it.amount.minorUnits }
                    .thenBy { it.name.lowercase() }
            )
    }

    /**
     * Reconstructs period-end financial positions by walking backward from current account balances.
     *
     * Reconciliation adjustments are included here so Assets, Liabilities, and Net Worth reflect
     * each adjustment from its effective reconciliation date (`occurredDateEpochDay`) onward.
     */
    private fun reconstructMonthlyPositions(
        allTransactions: List<TransactionEntity>,
        allAccounts: List<AccountEntity>,
        activeAccounts: List<AccountEntity>,
        monthsChronological: List<YearMonth>,
        currentYearMonth: YearMonth
    ): Map<YearMonth, AccountPositionSummary> {
        val accountsById = allAccounts.associateBy { it.id }
        val balances = LinkedHashMap<String, Long>(allAccounts.size)
        for (account in allAccounts) {
            balances[account.id] = account.currentBalanceMinorUnits
        }

        val sortedDesc = allTransactions.sortedByDescending { it.occurredDateEpochDay }
        var txIndex = 0
        val result = LinkedHashMap<YearMonth, AccountPositionSummary>(monthsChronological.size)

        for (month in monthsChronological.asReversed()) {
            if (month == currentYearMonth) {
                result[month] = computePositionFromBalances(activeAccounts, balances)
                continue
            }

            val checkpointEpochDay = month.atEndOfMonth().toEpochDay()
            while (txIndex < sortedDesc.size && sortedDesc[txIndex].occurredDateEpochDay > checkpointEpochDay) {
                reverseTransactionEffect(
                    tx = sortedDesc[txIndex],
                    accountsById = accountsById,
                    balances = balances
                )
                txIndex++
            }
            result[month] = computePositionFromBalances(allAccounts, balances)
        }

        return result
    }

    private fun reverseTransactionEffect(
        tx: TransactionEntity,
        accountsById: Map<String, AccountEntity>,
        balances: MutableMap<String, Long>
    ) {
        val amount = tx.amountMinorUnits
        when (tx.flowType) {
            FlowType.INCOME -> {
                val src = accountsById[tx.sourceAccountId] ?: return
                if (src.id in balances) {
                    val reverseDelta = if (src.type.isAsset) {
                        java.lang.Math.negateExact(amount)
                    } else {
                        amount
                    }
                    balances[src.id] = java.lang.Math.addExact(balances.getValue(src.id), reverseDelta)
                }
            }

            FlowType.EXPENSE -> {
                val src = accountsById[tx.sourceAccountId] ?: return
                if (src.id in balances) {
                    val reverseDelta = if (src.type.isAsset) {
                        amount
                    } else {
                        java.lang.Math.negateExact(amount)
                    }
                    balances[src.id] = java.lang.Math.addExact(balances.getValue(src.id), reverseDelta)
                }
            }

            FlowType.INTERNAL_TRANSFER -> {
                if (tx.sourceAccountId in balances) {
                    balances[tx.sourceAccountId] = java.lang.Math.addExact(
                        balances.getValue(tx.sourceAccountId),
                        amount
                    )
                }
                val destId = tx.destinationAccountId
                if (destId != null && destId in balances) {
                    balances[destId] = java.lang.Math.subtractExact(
                        balances.getValue(destId),
                        amount
                    )
                }
            }

            FlowType.DEBT_PRINCIPAL_REPAYMENT -> {
                if (tx.sourceAccountId in balances) {
                    balances[tx.sourceAccountId] = java.lang.Math.addExact(
                        balances.getValue(tx.sourceAccountId),
                        amount
                    )
                }
                val destId = tx.destinationAccountId
                if (destId != null && destId in balances) {
                    balances[destId] = java.lang.Math.addExact(
                        balances.getValue(destId),
                        amount
                    )
                }
            }

            FlowType.RECONCILIATION_ADJUSTMENT -> {
                val src = accountsById[tx.sourceAccountId] ?: return
                if (src.id in balances) {
                    val direction = tx.reconciliationAccountDirection ?: return
                    val appliedDelta = LedgerPostingPlanner.signedAccountDelta(
                        accountType = src.type,
                        direction = direction,
                        amountMinorUnits = amount
                    )
                    val reverseDelta = java.lang.Math.negateExact(appliedDelta)
                    balances[src.id] = java.lang.Math.addExact(balances.getValue(src.id), reverseDelta)
                }
            }
        }
    }

    private fun computePositionFromBalances(
        accounts: List<AccountEntity>,
        balances: Map<String, Long>
    ): AccountPositionSummary {
        var liquidCashMinor = 0L
        var totalAssetsMinor = 0L
        var totalLiabilitiesMinor = 0L

        for (account in accounts) {
            val balance = balances[account.id] ?: account.currentBalanceMinorUnits
            if (account.type.isLiquidCash) {
                liquidCashMinor = java.lang.Math.addExact(liquidCashMinor, balance)
            }
            if (account.type.isAsset) {
                totalAssetsMinor = java.lang.Math.addExact(totalAssetsMinor, balance)
            } else {
                totalLiabilitiesMinor = java.lang.Math.addExact(totalLiabilitiesMinor, balance)
            }
        }

        val netWorthMinor = java.lang.Math.subtractExact(totalAssetsMinor, totalLiabilitiesMinor)
        return AccountPositionSummary(
            liquidCash = Money(liquidCashMinor),
            totalAssets = Money(totalAssetsMinor),
            totalLiabilities = Money(totalLiabilitiesMinor),
            netWorth = Money(netWorthMinor)
        )
    }

    private fun roundPositiveDivide(
        numerator: BigInteger,
        denominator: BigInteger
    ): Long {
        if (numerator <= BigInteger.ZERO) return 0L
        val quotient = numerator / denominator
        val remainder = numerator % denominator
        val rounded = if (remainder * TWO >= denominator) quotient + BigInteger.ONE else quotient
        return rounded.longValueExact()
    }

    private fun isReconciliationTransaction(tx: TransactionEntity): Boolean {
        return tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
            tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT
    }

    private const val UNCLASSIFIED_KEY = "__unclassified__"
}
