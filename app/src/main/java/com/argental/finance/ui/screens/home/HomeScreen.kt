package com.argental.finance.ui.screens.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.accounting.HomeRecentTransactionItem
import com.argental.finance.domain.accounting.MonthlyPulseCalculator
import com.argental.finance.domain.accounting.MonthlyPulseSummary
import com.argental.finance.domain.accounting.SafeDailySpendResult
import com.argental.finance.domain.accounting.SafeDailySpendUnavailableReason
import com.argental.finance.domain.accounting.YesterdaySpendOutcome
import com.argental.finance.domain.model.FlowType
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val MONTH_YEAR_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
private val SHORT_MONTH_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onOpenTransactions: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    onOpenBudgetSetup: (fromHome: Boolean) -> Unit = {},
    onOpenRecurringSchedules: (confirmScheduleId: String?) -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currency = uiState.primaryCurrency
    val selectedMonthLabel = remember(uiState.selectedYearMonth) {
        uiState.selectedYearMonth.format(MONTH_YEAR_FORMATTER)
    }

    var hasLaunchedInitialOnboarding by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(uiState.isLoading, uiState.shouldLaunchFirstTimeOnboarding) {
        if (!uiState.isLoading && uiState.shouldLaunchFirstTimeOnboarding && !hasLaunchedInitialOnboarding) {
            hasLaunchedInitialOnboarding = true
            onOpenBudgetSetup(false)
        }
    }

    if (uiState.isLoading) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "header_month", contentType = "header_month") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Economic Pulse",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            MonthSelectorCard(
                selectedMonthLabel = selectedMonthLabel,
                isCurrentMonth = uiState.isViewingCurrentMonth,
                canGoNext = uiState.canNavigateNextMonth,
                onPreviousMonth = viewModel::selectPreviousMonth,
                onNextMonth = viewModel::selectNextMonth,
                onResetToCurrentMonth = viewModel::resetToCurrentMonth
            )
        }

        if (uiState.errorMessage != null) {
            item(key = "error_banner", contentType = "error_banner") {
                HomeErrorBanner(
                    message = uiState.errorMessage!!,
                    onDismiss = viewModel::dismissError
                )
            }
        }

        item(key = "safe_daily_spend", contentType = "safe_daily_spend") {
            SafeDailySpendHeroCard(
                result = uiState.safeDailySpend,
                currency = currency,
                onConfigureBudget = { onOpenBudgetSetup(true) }
            )
        }

        item(key = "current_position", contentType = "current_position") {
            CurrentPositionSection(
                summary = uiState.positionSummary,
                currency = currency,
                hasActiveAccounts = uiState.hasActiveAccounts,
                onGoToAccounts = onOpenAccounts
            )
        }

        item(key = "monthly_kpis", contentType = "monthly_kpis") {
            MonthlyKpiCard(
                monthLabel = selectedMonthLabel,
                pulse = uiState.monthlyPulse,
                currency = currency
            )
        }

        item(key = "spending_breakdown", contentType = "spending_breakdown") {
            SpendingBreakdownCard(
                monthLabel = selectedMonthLabel,
                pulse = uiState.monthlyPulse,
                currency = currency
            )
        }

        item(key = "commitments_overview", contentType = "commitments_overview") {
            CommitmentsOverviewCard(
                overview = uiState.commitmentsOverview,
                currency = currency,
                onManageCommitments = { onOpenRecurringSchedules(null) },
                onConfirmCommitment = { scheduleId -> onOpenRecurringSchedules(scheduleId) }
            )
        }

        item(key = "latest_header", contentType = "latest_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Latest 5 Transactions",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                TextButton(
                    onClick = onOpenTransactions,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("View All")
                }
            }
        }

        if (uiState.latestTransactions.isEmpty()) {
            item(key = "latest_empty", contentType = "latest_empty") {
                SectionCard {
                    Text(
                        text = "No transactions recorded yet. Tap + to add your first transaction.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(
                items = uiState.latestTransactions,
                key = { it.id },
                contentType = { "latest_transaction" }
            ) { item ->
                LatestTransactionRowCard(
                    item = item,
                    todayEpochDay = uiState.todayEpochDay,
                    currency = currency,
                    onClick = onOpenTransactions
                )
            }
        }

        item(key = "bottom_spacer", contentType = "bottom_spacer") {
            Spacer(modifier = Modifier.height(84.dp))
        }
    }
}

@Composable
private fun CommitmentsOverviewCard(
    overview: HomeCommitmentsOverview,
    currency: SupportedCurrency,
    onManageCommitments: () -> Unit,
    onConfirmCommitment: (String) -> Unit
) {
    val semantic = ArgentalTheme.semanticColors

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Fixed Commitments",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val subtitle = when {
                    !overview.hasAnySchedules -> "Recurring obligations & bills"
                    overview.totalActionableCount > 0 -> buildString {
                        if (overview.overdueCount > 0) {
                            append("${overview.overdueCount} overdue")
                        }
                        if (overview.overdueCount > 0 && overview.dueTodayCount > 0) {
                            append(" • ")
                        }
                        if (overview.dueTodayCount > 0) {
                            append("${overview.dueTodayCount} due today")
                        }
                    }
                    overview.upcomingCount > 0 -> "${overview.upcomingCount} upcoming • None due today"
                    else -> "${overview.pausedCount} paused • None active"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (overview.overdueCount > 0) {
                        semantic.negative
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            TextButton(
                onClick = onManageCommitments,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("Manage")
            }
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        if (!overview.hasAnySchedules) {
            Text(
                text = "Schedule rent, utilities, internet, school fees, or loan repayments. Commitments never deduct funds until you confirm payment.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            FilledTonalButton(onClick = onManageCommitments) {
                Text("Set Up Commitments")
            }
        } else if (overview.dueItemsPreview.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
                overview.dueItemsPreview.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val dueText = if (item.isOverdue) {
                                "Overdue ${item.daysOverdue}d • ${MoneyFormatter.format(item.amount, currency)}"
                            } else {
                                "Due Today • ${MoneyFormatter.format(item.amount, currency)}"
                            }
                            Text(
                                text = dueText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (item.isOverdue) {
                                    semantic.negative
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        TextButton(
                            onClick = { onConfirmCommitment(item.scheduleId) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Text("Confirm")
                        }
                    }
                }
            }
        } else if (overview.nextUpcoming != null) {
            val nextDateLabel = remember(overview.nextUpcoming.nextDueEpochDay) {
                LocalDate.ofEpochDay(overview.nextUpcoming.nextDueEpochDay)
                    .format(SHORT_MONTH_DAY_FORMATTER)
            }
            Text(
                text = "Next due: ${overview.nextUpcoming.title} (${MoneyFormatter.format(overview.nextUpcoming.amount, currency)}) on $nextDateLabel",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                text = "All recurring schedules are currently paused. Tap Manage to resume or add new commitments.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SafeDailySpendHeroCard(
    result: SafeDailySpendResult,
    currency: SupportedCurrency,
    onConfigureBudget: () -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val periodRangeLabel = remember(result.period.startEpochDay, result.period.endEpochDay) {
        val start = LocalDate.ofEpochDay(result.period.startEpochDay).format(SHORT_MONTH_DAY_FORMATTER)
        val end = LocalDate.ofEpochDay(result.period.endEpochDay).format(SHORT_MONTH_DAY_FORMATTER)
        "$start – $end"
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Safe Daily Spend",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${result.period.payFrequency.displayName} • $periodRangeLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (result is SafeDailySpendResult.Calculated) {
                TextButton(
                    onClick = onConfigureBudget,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Edit Budget")
                }
            }
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        when (result) {
            is SafeDailySpendResult.Unavailable -> {
                val message = when (result.reason) {
                    SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE ->
                        "Set your expected income, fixed commitments, and savings target to calculate your daily spending allowance."
                    SafeDailySpendUnavailableReason.MISSING_OR_ZERO_INCOME ->
                        "Safe Daily Spend is unavailable while expected period income is zero. Update your budget profile to activate it."
                }
                Text(
                    text = "Unavailable",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                FilledTonalButton(onClick = onConfigureBudget) {
                    Text(
                        if (result.reason == SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE) {
                            "Set Up Budget"
                        } else {
                            "Update Income"
                        }
                    )
                }
            }

            is SafeDailySpendResult.Calculated -> {
                val heroColor = when {
                    result.isPoolExhausted || result.isTodayOverspent -> semantic.negative
                    result.safeToSpendToday.isPositive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                }

                Text(
                    text = MoneyFormatter.format(result.safeToSpendToday, currency),
                    style = MaterialTheme.typography.displaySmall,
                    color = heroColor
                )
                Text(
                    text = "Available today • Day ${result.period.elapsedDayNumber} of ${result.period.totalDays} (${result.period.daysRemainingIncludingToday} days left)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (result.isPoolExhausted) {
                    Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val deficitLabel = if (result.poolDeficitAmount.isPositive) {
                            "Pool deficit: ${MoneyFormatter.format(result.poolDeficitAmount, currency)}. Allowance clamped to zero."
                        } else {
                            "Variable spending pool is exhausted for this period."
                        }
                        Text(
                            text = deficitLabel,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(ArgentalSpacing.sm)
                        )
                    }
                } else if (result.isTodayOverspent) {
                    Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Today's allowance exceeded by ${MoneyFormatter.format(result.todayOverspendAmount, currency)}. Remaining pool (${MoneyFormatter.format(result.remainingVariablePoolNow, currency)}) carries forward.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(ArgentalSpacing.sm)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                YesterdayStatusBanner(
                    outcome = result.yesterdayOutcome,
                    currency = currency
                )

                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

                CalculationBreakdownLine(
                    label = "Expected Income",
                    value = MoneyFormatter.format(result.expectedIncome, currency)
                )
                CalculationBreakdownLine(
                    label = if (result.fixedOverrun.isPositive) {
                        "Fixed Committed (+${MoneyFormatter.format(result.fixedOverrun, currency)} overrun)"
                    } else if (result.unpaidFixedReserved.isPositive) {
                        "Fixed Committed (${MoneyFormatter.format(result.unpaidFixedReserved, currency)} still reserved)"
                    } else {
                        "Fixed Committed (Fully paid)"
                    },
                    value = "-${MoneyFormatter.format(result.effectiveFixedDeduction, currency)}"
                )
                if (result.savingsTarget.isPositive) {
                    CalculationBreakdownLine(
                        label = "Savings Target Reserved",
                        value = "-${MoneyFormatter.format(result.savingsTarget, currency)}"
                    )
                }
                CalculationBreakdownLine(
                    label = "Variable Spent in Period (${MoneyFormatter.format(result.totalVariableSpentToday, currency)} today)",
                    value = "-${MoneyFormatter.format(result.totalVariableSpentInPeriod, currency)}"
                )
                CalculationBreakdownLine(
                    label = "Remaining Variable Pool",
                    value = MoneyFormatter.format(result.remainingVariablePoolNow, currency),
                    emphasize = true,
                    valueColor = if (result.remainingVariablePoolNow.isNegative) {
                        semantic.negative
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )

                if (result.actualIncomeInPeriod > result.expectedIncome) {
                    val extra = result.actualIncomeInPeriod - result.expectedIncome
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Additional income (${MoneyFormatter.format(extra, currency)}) received above baseline is held safely outside daily spend.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun YesterdayStatusBanner(
    outcome: YesterdaySpendOutcome,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val (bgColor, textColor, label) = when (outcome) {
        YesterdaySpendOutcome.FirstDayOfPeriod -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Period starts today — no prior day in this cycle."
        )

        is YesterdaySpendOutcome.Surplus -> Triple(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            MaterialTheme.colorScheme.onPrimaryContainer,
            "Yesterday: +${MoneyFormatter.format(outcome.surplusAmount, currency)} surplus (spent ${MoneyFormatter.format(outcome.yesterdaySpent, currency)} of ${MoneyFormatter.format(outcome.yesterdayAllowance, currency)})"
        )

        is YesterdaySpendOutcome.OnTarget -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Yesterday: On target (${MoneyFormatter.format(outcome.yesterdaySpent, currency)} spent)"
        )

        is YesterdaySpendOutcome.Deficit -> Triple(
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
            semantic.negative,
            "Yesterday: -${MoneyFormatter.format(outcome.deficitAmount, currency)} deficit (spent ${MoneyFormatter.format(outcome.yesterdaySpent, currency)} vs ${MoneyFormatter.format(outcome.yesterdayAllowance, currency)})"
        )
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = bgColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            modifier = Modifier.padding(horizontal = ArgentalSpacing.sm, vertical = 6.dp)
        )
    }
}

@Composable
private fun CalculationBreakdownLine(
    label: String,
    value: String,
    emphasize: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (emphasize) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
            color = if (emphasize) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
        Text(
            text = value,
            style = if (emphasize) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
            fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Medium,
            color = valueColor
        )
    }
}

@Composable
private fun MonthSelectorCard(
    selectedMonthLabel: String,
    isCurrentMonth: Boolean,
    canGoNext: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onResetToCurrentMonth: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.sm, vertical = ArgentalSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onPreviousMonth) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Previous month"
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = selectedMonthLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isCurrentMonth) {
                        Text(
                            text = "Current Month",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onNextMonth,
                    enabled = canGoNext
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Next month"
                    )
                }
            }
            if (!isCurrentMonth) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    TextButton(
                        onClick = onResetToCurrentMonth,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                    ) {
                        Text("Return to Current Month")
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeErrorBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss error"
                )
            }
        }
    }
}

@Composable
private fun CurrentPositionSection(
    summary: AccountPositionSummary,
    currency: SupportedCurrency,
    hasActiveAccounts: Boolean,
    onGoToAccounts: () -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val netWorthColor = if (summary.netWorth.isNegative) {
        semantic.negative
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    SectionCard(title = "Current Position") {
        if (!hasActiveAccounts) {
            Text(
                text = "No accounts configured yet. Add your accounts to track Net Worth and Liquid Cash.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            FilledTonalButton(onClick = onGoToAccounts) {
                Text("Go to Accounts")
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Net Worth",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = MoneyFormatter.format(summary.netWorth, currency),
                        style = MaterialTheme.typography.titleLarge,
                        color = netWorthColor
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Liquid Cash",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = MoneyFormatter.format(summary.liquidCash, currency),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (summary.totalLiabilities.isPositive) {
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Assets: ${MoneyFormatter.format(summary.totalAssets, currency)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Liabilities: ${MoneyFormatter.format(summary.totalLiabilities, currency)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.negative
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthlyKpiCard(
    monthLabel: String,
    pulse: MonthlyPulseSummary,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val savingsRateText = MonthlyPulseCalculator.formatBasisPointsPercent(pulse.savingsRateBasisPoints)
    val savingsRateColor = when {
        pulse.savingsRateBasisPoints == null -> MaterialTheme.colorScheme.onSurfaceVariant
        pulse.savingsRateBasisPoints < 0L -> semantic.negative
        pulse.savingsRateBasisPoints > 0L -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    SectionCard(title = "Monthly Cash Flow • $monthLabel") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
        ) {
            KpiMetricColumn(
                label = "Income",
                value = MoneyFormatter.format(pulse.income, currency),
                valueColor = if (pulse.income.isPositive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
            KpiMetricColumn(
                label = "Consumption",
                value = MoneyFormatter.format(pulse.consumption, currency),
                valueColor = if (pulse.consumption.isPositive) {
                    semantic.negative
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
            KpiMetricColumn(
                label = "Savings Rate",
                value = savingsRateText,
                valueColor = savingsRateColor,
                modifier = Modifier.weight(0.85f)
            )
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        val netSavingsColor = when {
            pulse.netSavings.isNegative -> semantic.negative
            pulse.netSavings.isPositive -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Net Savings",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = MoneyFormatter.format(pulse.netSavings, currency),
                style = MaterialTheme.typography.titleSmall,
                color = netSavingsColor
            )
        }

        if (pulse.transactionCountInMonth == 0) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "No transactions recorded in $monthLabel.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun KpiMetricColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SpendingBreakdownCard(
    monthLabel: String,
    pulse: MonthlyPulseSummary,
    currency: SupportedCurrency
) {
    SectionCard(title = "Spending Breakdown • $monthLabel") {
        Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
            ClassificationRow(
                label = "Fixed / Committed",
                amount = pulse.fixedCommitted,
                totalConsumption = pulse.consumption,
                currency = currency,
                barColor = MaterialTheme.colorScheme.primary
            )
            ClassificationRow(
                label = "Variable Essential",
                amount = pulse.variableEssential,
                totalConsumption = pulse.consumption,
                currency = currency,
                barColor = MaterialTheme.colorScheme.secondary
            )
            ClassificationRow(
                label = "Discretionary",
                amount = pulse.discretionary,
                totalConsumption = pulse.consumption,
                currency = currency,
                barColor = MaterialTheme.colorScheme.tertiary
            )

            if (pulse.hasUnclassifiedDiscrepancy) {
                ClassificationRow(
                    label = "Unclassified",
                    amount = pulse.unclassifiedConsumption,
                    totalConsumption = pulse.consumption,
                    currency = currency,
                    barColor = MaterialTheme.colorScheme.error
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Discrepancy detected: ${MoneyFormatter.format(pulse.unclassifiedConsumption, currency)} in expenses lack a category classification and are surfaced under Unclassified.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(ArgentalSpacing.sm)
                    )
                }
            }

            if (pulse.consumption.isPositive) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Total Consumption",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = MoneyFormatter.format(pulse.consumption, currency),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassificationRow(
    label: String,
    amount: Money,
    totalConsumption: Money,
    currency: SupportedCurrency,
    barColor: Color
) {
    val shareBps = MonthlyPulseCalculator.computeRateBasisPoints(
        numeratorMinor = amount.minorUnits,
        denominatorMinor = totalConsumption.minorUnits
    )
    val sharePercentText = if (totalConsumption.isZero) {
        "0.0%"
    } else {
        MonthlyPulseCalculator.formatBasisPointsPercent(shareBps)
    }
    val progress = ((shareBps ?: 0L).coerceIn(0L, 10_000L)) / 10_000f

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${MoneyFormatter.format(amount, currency)} ($sharePercentText)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
        )
    }
}

@Composable
private fun LatestTransactionRowCard(
    item: HomeRecentTransactionItem,
    todayEpochDay: Long,
    currency: SupportedCurrency,
    onClick: () -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val formattedAmount = MoneyFormatter.format(item.totalAmount, currency)
    val (amountDisplay, amountColor) = when (item.flowType) {
        FlowType.INCOME -> "+$formattedAmount" to MaterialTheme.colorScheme.primary
        FlowType.EXPENSE -> "-$formattedAmount" to semantic.negative
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "-$formattedAmount" to MaterialTheme.colorScheme.onSurface
        FlowType.INTERNAL_TRANSFER -> formattedAmount to MaterialTheme.colorScheme.onSurfaceVariant
        FlowType.RECONCILIATION_ADJUSTMENT -> {
            val signed = item.reconciliationSignedDeltaMinorUnits
            when {
                signed != null && signed > 0L -> "+$formattedAmount" to semantic.neutralMuted
                signed != null && signed < 0L -> "-$formattedAmount" to semantic.neutralMuted
                else -> formattedAmount to semantic.neutralMuted
            }
        }
    }

    val dateLabel = remember(item.occurredDateEpochDay, todayEpochDay) {
        when (item.occurredDateEpochDay) {
            todayEpochDay -> "Today"
            todayEpochDay - 1L -> "Yesterday"
            else -> LocalDate.ofEpochDay(item.occurredDateEpochDay)
                .format(SHORT_MONTH_DAY_FORMATTER)
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = flowIcon(item.flowType),
                contentDescription = null,
                tint = amountColor,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (item.hasArchivedReference) {
                        "$dateLabel • ${item.subtitle} (Archived Ref)"
                    } else {
                        "$dateLabel • ${item.subtitle}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.isCombinedDebtSplit) {
                    Text(
                        text = "Principal ${MoneyFormatter.format(item.principalAmount, currency)} • Interest ${MoneyFormatter.format(item.interestAmount, currency)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
            Text(
                text = amountDisplay,
                style = MaterialTheme.typography.titleSmall,
                color = amountColor
            )
        }
    }
}

private fun flowIcon(flowType: FlowType): ImageVector {
    return when (flowType) {
        FlowType.EXPENSE -> Icons.Outlined.ArrowUpward
        FlowType.INCOME -> Icons.Outlined.ArrowDownward
        FlowType.INTERNAL_TRANSFER -> Icons.Outlined.SwapHoriz
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> Icons.Outlined.AccountBalanceWallet
        FlowType.RECONCILIATION_ADJUSTMENT -> Icons.Outlined.FactCheck
    }
}
