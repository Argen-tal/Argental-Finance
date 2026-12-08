package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.BudgetProfileEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.FinancialCyclePreferences
import com.argental.finance.domain.model.BudgetPayFrequency
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import java.time.LocalDate
import java.time.YearMonth

data class FinancialPeriod(
    val payFrequency: BudgetPayFrequency,
    val startEpochDay: Long,
    val endEpochDay: Long,
    val todayEpochDay: Long,
    val totalDays: Int,
    val elapsedDayNumber: Int,
    val daysRemainingIncludingToday: Int
)

enum class SafeDailySpendUnavailableReason {
    NO_BUDGET_PROFILE,
    MISSING_OR_ZERO_INCOME
}

sealed interface YesterdaySpendOutcome {
    data object FirstDayOfPeriod : YesterdaySpendOutcome

    data class Surplus(
        val surplusAmount: Money,
        val yesterdayAllowance: Money,
        val yesterdaySpent: Money
    ) : YesterdaySpendOutcome

    data class OnTarget(
        val yesterdayAllowance: Money,
        val yesterdaySpent: Money
    ) : YesterdaySpendOutcome

    data class Deficit(
        val deficitAmount: Money,
        val yesterdayAllowance: Money,
        val yesterdaySpent: Money
    ) : YesterdaySpendOutcome
}

sealed interface SafeDailySpendResult {
    val period: FinancialPeriod

    data class Unavailable(
        override val period: FinancialPeriod,
        val reason: SafeDailySpendUnavailableReason
    ) : SafeDailySpendResult

    data class Calculated(
        override val period: FinancialPeriod,
        val expectedIncome: Money,
        val actualIncomeInPeriod: Money,
        val committedFixedBudget: Money,
        val actualFixedExpenses: Money,
        val unpaidFixedReserved: Money,
        val fixedOverrun: Money,
        val effectiveFixedDeduction: Money,
        val savingsTarget: Money,
        val variablePoolTotal: Money,
        val variableEssentialSpent: Money,
        val discretionarySpent: Money,
        val unclassifiedVariableSpent: Money,
        val totalVariableSpentBeforeToday: Money,
        val totalVariableSpentToday: Money,
        val totalVariableSpentInPeriod: Money,
        val remainingVariablePoolNow: Money,
        val startOfTodayDailyAllowance: Money,
        val safeToSpendToday: Money,
        val isPoolExhausted: Boolean,
        val poolDeficitAmount: Money,
        val isTodayOverspent: Boolean,
        val todayOverspendAmount: Money,
        val internalTransfersExcluded: Money,
        val debtPrincipalRepaymentsExcluded: Money,
        val yesterdayOutcome: YesterdaySpendOutcome
    ) : SafeDailySpendResult
}

object SafeDailySpendCalculator {

    fun resolvePeriod(
        todayEpochDay: Long,
        preferences: FinancialCyclePreferences
    ): FinancialPeriod {
        val today = LocalDate.ofEpochDay(todayEpochDay)
        val (startEpochDay, endEpochDay) = when (preferences.payFrequency) {
            BudgetPayFrequency.MONTHLY_CALENDAR,
            BudgetPayFrequency.IRREGULAR -> {
                val month = YearMonth.from(today)
                month.atDay(1).toEpochDay() to month.atEndOfMonth().toEpochDay()
            }

            BudgetPayFrequency.MONTHLY_CUSTOM_DAY -> {
                val targetDay = preferences.customStartDayOfMonth.coerceIn(1, 31)
                val thisMonth = YearMonth.from(today)
                val thisMonthAnchor = clampedDate(thisMonth, targetDay)
                val periodStartDate = if (!today.isBefore(thisMonthAnchor)) {
                    thisMonthAnchor
                } else {
                    clampedDate(thisMonth.minusMonths(1), targetDay)
                }
                val nextStartDate = clampedDate(YearMonth.from(periodStartDate).plusMonths(1), targetDay)
                periodStartDate.toEpochDay() to nextStartDate.minusDays(1).toEpochDay()
            }

            BudgetPayFrequency.BIWEEKLY -> {
                val offset = Math.floorMod(todayEpochDay - preferences.cycleAnchorEpochDay, 14L)
                val start = todayEpochDay - offset
                start to (start + 13L)
            }

            BudgetPayFrequency.WEEKLY -> {
                val offset = Math.floorMod(todayEpochDay - preferences.cycleAnchorEpochDay, 7L)
                val start = todayEpochDay - offset
                start to (start + 6L)
            }
        }

        val totalDays = (endEpochDay - startEpochDay + 1L).toInt().coerceAtLeast(1)
        val elapsedDayNumber = (todayEpochDay - startEpochDay + 1L).toInt().coerceIn(1, totalDays)
        val daysRemainingIncludingToday = (endEpochDay - todayEpochDay + 1L).toInt().coerceAtLeast(1)

        return FinancialPeriod(
            payFrequency = preferences.payFrequency,
            startEpochDay = startEpochDay,
            endEpochDay = endEpochDay,
            todayEpochDay = todayEpochDay,
            totalDays = totalDays,
            elapsedDayNumber = elapsedDayNumber,
            daysRemainingIncludingToday = daysRemainingIncludingToday
        )
    }

    fun calculate(
        budgetProfile: BudgetProfileEntity?,
        cyclePreferences: FinancialCyclePreferences,
        todayEpochDay: Long,
        periodTransactions: List<TransactionEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): SafeDailySpendResult {
        val period = resolvePeriod(todayEpochDay, cyclePreferences)
        if (budgetProfile == null) {
            return SafeDailySpendResult.Unavailable(
                period = period,
                reason = SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE
            )
        }

        val expectedIncomeMinor = budgetProfile.expectedMonthlyIncomeMinorUnits
        if (expectedIncomeMinor <= 0L) {
            return SafeDailySpendResult.Unavailable(
                period = period,
                reason = SafeDailySpendUnavailableReason.MISSING_OR_ZERO_INCOME
            )
        }

        val yesterdayEpochDay = todayEpochDay - 1L
        var actualIncomeMinor = 0L
        var actualFixedMinor = 0L
        var variableEssentialMinor = 0L
        var discretionaryMinor = 0L
        var unclassifiedVariableMinor = 0L
        var variableBeforeYesterdayMinor = 0L
        var variableYesterdayMinor = 0L
        var variableTodayMinor = 0L
        var internalTransfersMinor = 0L
        var debtPrincipalMinor = 0L

        for (tx in periodTransactions) {
            if (tx.occurredDateEpochDay < period.startEpochDay || tx.occurredDateEpochDay > todayEpochDay) {
                continue
            }
            if (tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                continue
            }

            val amount = tx.amountMinorUnits
            when (tx.flowType) {
                FlowType.INCOME -> {
                    actualIncomeMinor = Math.addExact(actualIncomeMinor, amount)
                }

                FlowType.INTERNAL_TRANSFER -> {
                    internalTransfersMinor = Math.addExact(internalTransfersMinor, amount)
                }

                FlowType.DEBT_PRINCIPAL_REPAYMENT -> {
                    debtPrincipalMinor = Math.addExact(debtPrincipalMinor, amount)
                }

                FlowType.RECONCILIATION_ADJUSTMENT -> Unit

                FlowType.EXPENSE -> {
                    val classification = tx.categoryId?.let { categoriesById[it]?.economicClassification }
                    when (classification) {
                        EconomicClassification.FIXED_COMMITTED -> {
                            actualFixedMinor = Math.addExact(actualFixedMinor, amount)
                        }

                        EconomicClassification.VARIABLE_ESSENTIAL,
                        EconomicClassification.DISCRETIONARY,
                        null -> {
                            when (classification) {
                                EconomicClassification.VARIABLE_ESSENTIAL -> {
                                    variableEssentialMinor = Math.addExact(variableEssentialMinor, amount)
                                }

                                EconomicClassification.DISCRETIONARY -> {
                                    discretionaryMinor = Math.addExact(discretionaryMinor, amount)
                                }

                                null -> {
                                    unclassifiedVariableMinor = Math.addExact(unclassifiedVariableMinor, amount)
                                }

                                EconomicClassification.FIXED_COMMITTED -> Unit
                            }

                            when {
                                tx.occurredDateEpochDay < yesterdayEpochDay -> {
                                    variableBeforeYesterdayMinor = Math.addExact(
                                        variableBeforeYesterdayMinor,
                                        amount
                                    )
                                }

                                tx.occurredDateEpochDay == yesterdayEpochDay -> {
                                    variableYesterdayMinor = Math.addExact(variableYesterdayMinor, amount)
                                }

                                tx.occurredDateEpochDay == todayEpochDay -> {
                                    variableTodayMinor = Math.addExact(variableTodayMinor, amount)
                                }
                            }
                        }
                    }
                }
            }
        }

        val committedFixedMinor = budgetProfile.committedFixedBillsMinorUnits.coerceAtLeast(0L)
        val savingsTargetMinor = budgetProfile.monthlySavingsTargetMinorUnits.coerceAtLeast(0L)

        // Reserve unpaid fixed commitments while never double-subtracting paid fixed expenses.
        // Overruns (actualFixedMinor > committedFixedMinor) shrink the variable pool.
        val unpaidFixedReservedMinor = (committedFixedMinor - actualFixedMinor).coerceAtLeast(0L)
        val fixedOverrunMinor = (actualFixedMinor - committedFixedMinor).coerceAtLeast(0L)
        val effectiveFixedDeductionMinor = maxOf(committedFixedMinor, actualFixedMinor)

        val variablePoolTotalMinor = Math.subtractExact(
            Math.subtractExact(expectedIncomeMinor, effectiveFixedDeductionMinor),
            savingsTargetMinor
        )

        val totalVariableBeforeTodayMinor = Math.addExact(
            variableBeforeYesterdayMinor,
            variableYesterdayMinor
        )
        val totalVariableInPeriodMinor = Math.addExact(
            totalVariableBeforeTodayMinor,
            variableTodayMinor
        )

        val remainingPoolStartOfTodayMinor = Math.subtractExact(
            variablePoolTotalMinor,
            totalVariableBeforeTodayMinor
        )
        val remainingPoolNowMinor = Math.subtractExact(
            variablePoolTotalMinor,
            totalVariableInPeriodMinor
        )

        val daysRemaining = period.daysRemainingIncludingToday.toLong()
        val startOfTodayDailyAllowanceMinor = if (remainingPoolStartOfTodayMinor <= 0L) {
            0L
        } else {
            remainingPoolStartOfTodayMinor / daysRemaining
        }

        val isPoolExhausted = remainingPoolNowMinor <= 0L
        val poolDeficitMinor = if (remainingPoolNowMinor < 0L) -remainingPoolNowMinor else 0L

        val isTodayOverspent = !isPoolExhausted && variableTodayMinor > startOfTodayDailyAllowanceMinor
        val todayOverspendMinor = if (isTodayOverspent) {
            Math.subtractExact(variableTodayMinor, startOfTodayDailyAllowanceMinor)
        } else {
            0L
        }

        val safeToSpendTodayMinor = when {
            isPoolExhausted -> 0L
            variableTodayMinor >= startOfTodayDailyAllowanceMinor -> 0L
            else -> Math.subtractExact(startOfTodayDailyAllowanceMinor, variableTodayMinor)
        }

        val yesterdayOutcome = if (todayEpochDay <= period.startEpochDay) {
            YesterdaySpendOutcome.FirstDayOfPeriod
        } else {
            val remainingPoolStartOfYesterdayMinor = Math.subtractExact(
                variablePoolTotalMinor,
                variableBeforeYesterdayMinor
            )
            val daysRemainingYesterday = (period.daysRemainingIncludingToday + 1).toLong()
            val yesterdayAllowanceMinor = if (remainingPoolStartOfYesterdayMinor <= 0L) {
                0L
            } else {
                remainingPoolStartOfYesterdayMinor / daysRemainingYesterday
            }
            val deltaMinor = Math.subtractExact(yesterdayAllowanceMinor, variableYesterdayMinor)
            when {
                deltaMinor > 0L -> YesterdaySpendOutcome.Surplus(
                    surplusAmount = Money(deltaMinor),
                    yesterdayAllowance = Money(yesterdayAllowanceMinor),
                    yesterdaySpent = Money(variableYesterdayMinor)
                )

                deltaMinor < 0L -> YesterdaySpendOutcome.Deficit(
                    deficitAmount = Money(-deltaMinor),
                    yesterdayAllowance = Money(yesterdayAllowanceMinor),
                    yesterdaySpent = Money(variableYesterdayMinor)
                )

                else -> YesterdaySpendOutcome.OnTarget(
                    yesterdayAllowance = Money(yesterdayAllowanceMinor),
                    yesterdaySpent = Money(variableYesterdayMinor)
                )
            }
        }

        return SafeDailySpendResult.Calculated(
            period = period,
            expectedIncome = Money(expectedIncomeMinor),
            actualIncomeInPeriod = Money(actualIncomeMinor),
            committedFixedBudget = Money(committedFixedMinor),
            actualFixedExpenses = Money(actualFixedMinor),
            unpaidFixedReserved = Money(unpaidFixedReservedMinor),
            fixedOverrun = Money(fixedOverrunMinor),
            effectiveFixedDeduction = Money(effectiveFixedDeductionMinor),
            savingsTarget = Money(savingsTargetMinor),
            variablePoolTotal = Money(variablePoolTotalMinor),
            variableEssentialSpent = Money(variableEssentialMinor),
            discretionarySpent = Money(discretionaryMinor),
            unclassifiedVariableSpent = Money(unclassifiedVariableMinor),
            totalVariableSpentBeforeToday = Money(totalVariableBeforeTodayMinor),
            totalVariableSpentToday = Money(variableTodayMinor),
            totalVariableSpentInPeriod = Money(totalVariableInPeriodMinor),
            remainingVariablePoolNow = Money(remainingPoolNowMinor),
            startOfTodayDailyAllowance = Money(startOfTodayDailyAllowanceMinor),
            safeToSpendToday = Money(safeToSpendTodayMinor),
            isPoolExhausted = isPoolExhausted,
            poolDeficitAmount = Money(poolDeficitMinor),
            isTodayOverspent = isTodayOverspent,
            todayOverspendAmount = Money(todayOverspendMinor),
            internalTransfersExcluded = Money(internalTransfersMinor),
            debtPrincipalRepaymentsExcluded = Money(debtPrincipalMinor),
            yesterdayOutcome = yesterdayOutcome
        )
    }

    private fun clampedDate(yearMonth: YearMonth, targetDay: Int): LocalDate {
        return yearMonth.atDay(targetDay.coerceAtMost(yearMonth.lengthOfMonth()))
    }
}
