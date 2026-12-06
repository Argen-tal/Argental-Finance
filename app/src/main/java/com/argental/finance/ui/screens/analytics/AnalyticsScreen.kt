package com.argental.finance.ui.screens.analytics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.domain.accounting.AnalyticsCalculator
import com.argental.finance.domain.accounting.AnalyticsHorizon
import com.argental.finance.domain.accounting.AnalyticsSummary
import com.argental.finance.domain.accounting.CategoryBreakdownItem
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.accounting.LiquidRunwayResult
import com.argental.finance.domain.accounting.MonthlyAnalyticsPoint
import com.argental.finance.domain.accounting.MonthlyPulseCalculator
import com.argental.finance.domain.accounting.MonthlyPulseSummary
import com.argental.finance.domain.accounting.SpendingPatternsSummary
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import kotlinx.coroutines.flow.first
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val MONTH_YEAR_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
private val SHORT_MONTH_YEAR_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy")
private val SHORT_MONTH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM")

@Composable
fun AnalyticsScreen(
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = hiltViewModel()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTodayIfNeeded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    if (uiState.isLoading) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val summary = uiState.summary
    val currency = uiState.primaryCurrency

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "analytics_header", contentType = "analytics_header") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Analytics",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Cash flow trends, category attribution, net worth trajectory, and liquid runway.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            HorizonSelectorRow(
                selectedHorizon = uiState.selectedHorizon,
                onSelectHorizon = viewModel::selectHorizon
            )
        }

        if (uiState.errorMessage != null) {
            item(key = "analytics_error", contentType = "analytics_error") {
                AnalyticsErrorBanner(
                    message = uiState.errorMessage!!,
                    onDismiss = viewModel::dismissError
                )
            }
        }

        if (summary == null) {
            item(key = "analytics_unavailable", contentType = "analytics_empty") {
                SectionCard(title = "Economic Intelligence") {
                    Text(
                        text = "Analytics data is currently unavailable.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item(key = "bottom_spacer", contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(84.dp))
            }
            return@LazyColumn
        }

        item(key = "liquid_runway", contentType = "liquid_runway") {
            LiquidRunwayCard(
                runway = summary.runway,
                hasActiveAccounts = summary.hasActiveAccounts,
                currency = currency
            )
        }

        if (!summary.hasAnyTransactions) {
            if (summary.hasActiveAccounts) {
                item(key = "current_position_snapshot", contentType = "current_position_snapshot") {
                    CurrentFinancialPositionCard(
                        position = summary.currentPosition,
                        currency = currency
                    )
                }
                item(key = "analytics_no_history", contentType = "analytics_empty") {
                    SectionCard(title = "Spending & Cash Flow Intelligence") {
                        Text(
                            text = "Record income and expenses to unlock cash flow trends, category breakdowns, and net worth history. Transfers and debt principal repayments never distort consumption.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                item(key = "analytics_no_accounts", contentType = "analytics_empty") {
                    SectionCard(title = "Set Up Accounts to Begin") {
                        Text(
                            text = "Add your cash, bank, or liability accounts in Accounts to track current financial position, net worth, and liquid runway.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            item(key = "bottom_spacer", contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(84.dp))
            }
            return@LazyColumn
        }

        item(key = "cash_flow_trend", contentType = "cash_flow_trend") {
            CashFlowTrendCard(
                summary = summary,
                currency = currency,
                onSelectMonth = viewModel::selectFocusedMonth
            )
        }

        item(key = "scope_banner_and_patterns", contentType = "spending_patterns") {
            SpendingPatternsCard(
                summary = summary,
                currency = currency,
                onClearFocusedMonth = { viewModel.selectFocusedMonth(null) }
            )
        }

        item(key = "expense_breakdown_header", contentType = "breakdown_header") {
            val scopeLabel = scopeDisplayLabel(summary)
            BreakdownSectionHeader(
                title = "Where Money Goes",
                subtitle = "$scopeLabel • Excludes transfers & debt principal",
                totalAmount = summary.scopePulse.consumption,
                currency = currency,
                isNegativeSemantic = true
            )
        }

        if (summary.scopeExpenseBreakdown.isEmpty()) {
            item(key = "expense_breakdown_empty", contentType = "breakdown_empty") {
                SectionCard {
                    Text(
                        text = "No consumption expenses recorded in ${scopeDisplayLabel(summary)}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(
                items = summary.scopeExpenseBreakdown,
                key = { "exp_${it.id}" },
                contentType = { "category_breakdown_row" }
            ) { item ->
                ExpandableCategoryRowCard(
                    item = item,
                    currency = currency,
                    barColor = if (item.isUnclassified) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    isExpanded = item.id in uiState.expandedExpenseCategoryIds,
                    onToggleExpand = { viewModel.toggleExpenseCategoryExpanded(item.id) }
                )
            }
        }

        item(key = "income_breakdown_header", contentType = "breakdown_header") {
            val scopeLabel = scopeDisplayLabel(summary)
            BreakdownSectionHeader(
                title = "Where Money Comes From",
                subtitle = "$scopeLabel • Excludes internal transfers",
                totalAmount = summary.scopePulse.income,
                currency = currency,
                isNegativeSemantic = false
            )
        }

        if (summary.scopeIncomeBreakdown.isEmpty()) {
            item(key = "income_breakdown_empty", contentType = "breakdown_empty") {
                SectionCard {
                    Text(
                        text = "No income recorded in ${scopeDisplayLabel(summary)}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(
                items = summary.scopeIncomeBreakdown,
                key = { "inc_${it.id}" },
                contentType = { "category_breakdown_row" }
            ) { item ->
                ExpandableCategoryRowCard(
                    item = item,
                    currency = currency,
                    barColor = MaterialTheme.colorScheme.primary,
                    isExpanded = item.id in uiState.expandedIncomeCategoryIds,
                    onToggleExpand = { viewModel.toggleIncomeCategoryExpanded(item.id) }
                )
            }
        }

        item(key = "net_worth_trajectory", contentType = "net_worth_trajectory") {
            NetWorthTrajectoryCard(
                summary = summary,
                currency = currency
            )
        }

        item(key = "bottom_spacer", contentType = "bottom_spacer") {
            Spacer(modifier = Modifier.height(84.dp))
        }
    }
}

@Composable
private fun HorizonSelectorRow(
    selectedHorizon: AnalyticsHorizon,
    onSelectHorizon: (AnalyticsHorizon) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
    ) {
        AnalyticsHorizon.entries.forEach { horizon ->
            val selected = horizon == selectedHorizon
            FilterChip(
                selected = selected,
                onClick = { onSelectHorizon(horizon) },
                label = {
                    Text(
                        text = horizon.label,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    }
}

@Composable
private fun CurrentFinancialPositionCard(
    position: AccountPositionSummary,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    SectionCard(title = "Current Financial Position") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Current Net Worth",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = MoneyFormatter.format(position.netWorth, currency),
                style = MaterialTheme.typography.headlineSmall,
                color = if (position.netWorth.isNegative) semantic.negative else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
        ) {
            MetricColumn(
                label = "Total Assets",
                value = MoneyFormatter.format(position.totalAssets, currency),
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            MetricColumn(
                label = "Liabilities",
                value = MoneyFormatter.format(position.totalLiabilities, currency),
                valueColor = if (position.totalLiabilities.isPositive) semantic.negative else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            MetricColumn(
                label = "Liquid Cash",
                value = MoneyFormatter.format(position.liquidCash, currency),
                valueColor = if (position.liquidCash.isNegative) semantic.negative else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        Text(
            text = "Reflects active account starting balances before historical transactions.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AnalyticsErrorBanner(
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
private fun LiquidRunwayCard(
    runway: LiquidRunwayResult,
    hasActiveAccounts: Boolean,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val windowLabel = remember(runway.baselineWindowStartMonth, runway.baselineWindowEndMonth) {
        val start = runway.baselineWindowStartMonth.format(SHORT_MONTH_YEAR_FORMATTER)
        val end = runway.baselineWindowEndMonth.format(SHORT_MONTH_YEAR_FORMATTER)
        "$start – $end"
    }

    SectionCard(title = "Liquid Financial Runway") {
        when (runway) {
            is LiquidRunwayResult.InsufficientHistory -> {
                Text(
                    text = "Insufficient History",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${runway.completedMonthsTracked} of ${runway.requiredCompletedMonths} baseline months have recorded activity ($windowLabel).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                LinearProgressIndicator(
                    progress = {
                        runway.completedMonthsTracked.toFloat() /
                            runway.requiredCompletedMonths.coerceAtLeast(1).toFloat()
                    },
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                Text(
                    text = "Liquid Runway requires at least one recorded transaction in each of the last 3 completed calendar months (excluding the current incomplete month). Inactive months are never assumed to have zero spending.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            is LiquidRunwayResult.NoConsumptionBaseline -> {
                Text(
                    text = "No Consumption Baseline",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Recorded activity across $windowLabel (all ${runway.completedMonthsTracked} completed baseline months) shows ${MoneyFormatter.format(Money.ZERO, currency)} in consumption, so monthly runway cannot be divided by a burn rate.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            is LiquidRunwayResult.Depleted -> {
                Text(
                    text = "0.0 months",
                    style = MaterialTheme.typography.displaySmall,
                    color = semantic.negative
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (runway.liquidCash.isNegative) {
                        "Active liquid cash balances are negative against your 3-month average burn."
                    } else {
                        "Active liquid cash is zero against your 3-month average monthly consumption."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                RunwayBreakdownMetrics(
                    liquidCash = runway.liquidCash,
                    avgMonthlyBurn = runway.averageMonthlyConsumption,
                    windowLabel = windowLabel,
                    zeroConsumptionMonths = runway.zeroConsumptionMonthsInWindow,
                    currency = currency
                )
            }

            is LiquidRunwayResult.Available -> {
                val heroColor = when {
                    runway.runwayMonthsTenths < 10L -> semantic.negative
                    runway.runwayMonthsTenths < 30L -> semantic.caution
                    else -> MaterialTheme.colorScheme.primary
                }
                Text(
                    text = AnalyticsCalculator.formatRunwayMonths(runway.runwayMonthsTenths),
                    style = MaterialTheme.typography.displaySmall,
                    color = heroColor
                )
                Text(
                    text = "~${runway.estimatedDays} days at your 3-month average consumption ($windowLabel)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                RunwayBreakdownMetrics(
                    liquidCash = runway.liquidCash,
                    avgMonthlyBurn = runway.averageMonthlyConsumption,
                    windowLabel = windowLabel,
                    zeroConsumptionMonths = runway.zeroConsumptionMonthsInWindow,
                    currency = currency
                )
            }
        }

        if (runway is LiquidRunwayResult.InsufficientHistory || runway is LiquidRunwayResult.NoConsumptionBaseline) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (hasActiveAccounts) "Current Liquid Cash" else "Liquid Cash (No active accounts)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
                Text(
                    text = MoneyFormatter.format(runway.liquidCash, currency),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RunwayBreakdownMetrics(
    liquidCash: Money,
    avgMonthlyBurn: Money,
    windowLabel: String,
    zeroConsumptionMonths: Int,
    currency: SupportedCurrency
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Liquid Cash",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = MoneyFormatter.format(liquidCash, currency),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "3-Mo Avg Consumption",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = MoneyFormatter.format(avgMonthlyBurn, currency),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
    val note = if (zeroConsumptionMonths > 0) {
        "Baseline: $windowLabel (includes $zeroConsumptionMonths tracked zero-consumption month${if (zeroConsumptionMonths == 1) "" else "s"})."
    } else {
        "Baseline: $windowLabel (completed months only; transfers & principal excluded)."
    }
    Text(
        text = note,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun CashFlowTrendCard(
    summary: AnalyticsSummary,
    currency: SupportedCurrency,
    onSelectMonth: (YearMonth?) -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val horizonPulse = summary.horizonPulse
    val savingsRateText = MonthlyPulseCalculator.formatBasisPointsPercent(horizonPulse.savingsRateBasisPoints)
    val savingsRateColor = when {
        horizonPulse.savingsRateBasisPoints == null -> MaterialTheme.colorScheme.onSurfaceVariant
        horizonPulse.savingsRateBasisPoints < 0L -> semantic.negative
        horizonPulse.savingsRateBasisPoints > 0L -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    SectionCard(title = "Cash Flow & Savings (${summary.selectedHorizon.label} • incl. MTD)") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
        ) {
            MetricColumn(
                label = "Income",
                value = MoneyFormatter.format(horizonPulse.income, currency),
                valueColor = if (horizonPulse.income.isPositive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            MetricColumn(
                label = "Consumption",
                value = MoneyFormatter.format(horizonPulse.consumption, currency),
                valueColor = if (horizonPulse.consumption.isPositive) semantic.negative else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            MetricColumn(
                label = "Savings Rate",
                value = savingsRateText,
                valueColor = savingsRateColor,
                modifier = Modifier.weight(0.75f)
            )
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Net Savings (${summary.selectedHorizon.label} • incl. MTD)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
            Text(
                text = MoneyFormatter.format(horizonPulse.netSavings, currency, showPlusSign = true),
                style = MaterialTheme.typography.titleSmall,
                color = when {
                    horizonPulse.netSavings.isNegative -> semantic.negative
                    horizonPulse.netSavings.isPositive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
        MonthlyCashFlowBars(
            series = summary.monthlySeries,
            focusedMonth = summary.focusedMonth,
            onSelectMonth = onSelectMonth
        )

        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendChip(color = MaterialTheme.colorScheme.primary, label = "Income")
            LegendChip(color = semantic.negative.copy(alpha = 0.85f), label = "Consumption")
            Text(
                text = "Tap a month to inspect",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        summary.monthlySeries.asReversed().forEach { point ->
            val monthRate = MonthlyPulseCalculator.formatBasisPointsPercent(point.pulse.savingsRateBasisPoints)
            val isFocused = point.yearMonth == summary.focusedMonth
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(
                        if (isFocused) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .clickable { onSelectMonth(point.yearMonth) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val monthText = remember(point.yearMonth, point.isCurrentIncompleteMonth) {
                    val base = point.yearMonth.format(SHORT_MONTH_YEAR_FORMATTER)
                    if (point.isCurrentIncompleteMonth) "$base (MTD)" else base
                }
                Text(
                    text = monthText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1.1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(ArgentalSpacing.xs))
                Text(
                    text = MoneyFormatter.format(point.pulse.netSavings, currency, showPlusSign = true),
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        point.pulse.netSavings.isNegative -> semantic.negative
                        point.pulse.netSavings.isPositive -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1.2f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(ArgentalSpacing.xs))
                Text(
                    text = monthRate,
                    style = MaterialTheme.typography.labelLarge,
                    color = when {
                        point.pulse.savingsRateBasisPoints == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        point.pulse.savingsRateBasisPoints < 0L -> semantic.negative
                        point.pulse.savingsRateBasisPoints > 0L -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun MonthlyCashFlowBars(
    series: List<MonthlyAnalyticsPoint>,
    focusedMonth: YearMonth?,
    onSelectMonth: (YearMonth?) -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val maxMinor = remember(series) {
        series.maxOfOrNull { maxOf(it.pulse.income.minorUnits, it.pulse.consumption.minorUnits) }
            ?.coerceAtLeast(1L)
            ?: 1L
    }
    val scrollable = series.size > 6
    val scrollState = rememberScrollState()
    if (scrollable) {
        LaunchedEffect(series.size, scrollable) {
            val target = snapshotFlow { scrollState.maxValue }.first { it > 0 }
            scrollState.scrollTo(target)
        }
    }
    val rowModifier = if (scrollable) {
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
    } else {
        Modifier.fillMaxWidth()
    }

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
    ) {
        series.forEach { point ->
            val isFocused = point.yearMonth == focusedMonth
            val incomeFraction = (point.pulse.income.minorUnits.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f)
            val consumptionFraction = (point.pulse.consumption.minorUnits.toFloat() / maxMinor.toFloat()).coerceIn(0f, 1f)
            val itemModifier = if (scrollable) {
                Modifier.width(48.dp)
            } else {
                Modifier.weight(1f)
            }

            Column(
                modifier = itemModifier
                    .clip(MaterialTheme.shapes.small)
                    .background(
                        if (isFocused) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .clickable { onSelectMonth(point.yearMonth) }
                    .padding(vertical = 6.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.height(76.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    BarColumn(
                        fraction = incomeFraction,
                        color = MaterialTheme.colorScheme.primary
                    )
                    BarColumn(
                        fraction = consumptionFraction,
                        color = semantic.negative.copy(alpha = 0.85f)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = point.yearMonth.format(SHORT_MONTH_FORMATTER),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun BarColumn(
    fraction: Float,
    color: Color
) {
    val barHeight = if (fraction <= 0f) 3.dp else (72.dp * fraction).coerceAtLeast(4.dp)
    Box(
        modifier = Modifier
            .width(10.dp)
            .height(barHeight)
            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
            .background(if (fraction <= 0f) MaterialTheme.colorScheme.surfaceVariant else color)
    )
}

@Composable
private fun LegendChip(
    color: Color,
    label: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SpendingPatternsCard(
    summary: AnalyticsSummary,
    currency: SupportedCurrency,
    onClearFocusedMonth: () -> Unit
) {
    val scopePulse = summary.scopePulse
    val scopeLabel = scopeDisplayLabel(summary)

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Spending Patterns",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Scope: $scopeLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (summary.focusedMonth != null) {
                TextButton(
                    onClick = onClearFocusedMonth,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Reset to ${summary.selectedHorizon.label}")
                }
            }
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        ClassificationMixBlock(
            pulse = scopePulse,
            currency = currency
        )

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        PatternsFactsBlock(
            patterns = summary.spendingPatterns,
            currency = currency
        )
    }
}

@Composable
private fun ClassificationMixBlock(
    pulse: MonthlyPulseSummary,
    currency: SupportedCurrency
) {
    Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
        ClassificationProgressRow(
            label = "Fixed / Committed",
            amount = pulse.fixedCommitted,
            totalConsumption = pulse.consumption,
            currency = currency,
            barColor = MaterialTheme.colorScheme.primary
        )
        ClassificationProgressRow(
            label = "Variable Essential",
            amount = pulse.variableEssential,
            totalConsumption = pulse.consumption,
            currency = currency,
            barColor = MaterialTheme.colorScheme.secondary
        )
        ClassificationProgressRow(
            label = "Discretionary",
            amount = pulse.discretionary,
            totalConsumption = pulse.consumption,
            currency = currency,
            barColor = MaterialTheme.colorScheme.tertiary
        )
        if (pulse.hasUnclassifiedDiscrepancy) {
            ClassificationProgressRow(
                label = "Unclassified / Reconciliation",
                amount = pulse.unclassifiedConsumption,
                totalConsumption = pulse.consumption,
                currency = currency,
                barColor = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun ClassificationProgressRow(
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
    val shareText = if (totalConsumption.isZero) {
        "0.0%"
    } else {
        MonthlyPulseCalculator.formatBasisPointsPercent(shareBps)
    }
    val progress = ((shareBps ?: 0L).coerceIn(0L, 10_000L)) / 10_000f

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
            Text(
                text = "${MoneyFormatter.format(amount, currency)} ($shareText)",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
private fun PatternsFactsBlock(
    patterns: SpendingPatternsSummary,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val prevLabel = remember(patterns.previousCompletedMonth) {
        patterns.previousCompletedMonth.format(SHORT_MONTH_FORMATTER)
    }
    val priorLabel = remember(patterns.priorCompletedMonth) {
        patterns.priorCompletedMonth.format(SHORT_MONTH_FORMATTER)
    }

    val deltaText = buildString {
        append(MoneyFormatter.format(patterns.monthOverMonthDelta, currency, showPlusSign = true))
        val pct = MonthlyPulseCalculator.formatBasisPointsPercent(patterns.monthOverMonthDeltaBasisPoints)
        if (patterns.monthOverMonthDeltaBasisPoints != null) {
            append(" ($pct)")
        }
    }

    FactLine(
        label = "$prevLabel vs $priorLabel Consumption",
        value = deltaText,
        valueColor = when {
            patterns.monthOverMonthDelta.isPositive -> semantic.negative
            patterns.monthOverMonthDelta.isNegative -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    )

    patterns.topExpenseCategory?.let { topExpense ->
        val share = MonthlyPulseCalculator.formatBasisPointsPercent(topExpense.shareBasisPoints)
        FactLine(
            label = "Top Expense Category",
            value = "${topExpense.name} • $share",
            valueColor = MaterialTheme.colorScheme.onSurface
        )
    }

    patterns.highestConsumptionMonth?.let { peak ->
        val peakLabel = remember(peak.yearMonth) {
            peak.yearMonth.format(SHORT_MONTH_YEAR_FORMATTER)
        }
        FactLine(
            label = "Highest Spend Month",
            value = "$peakLabel (${MoneyFormatter.format(peak.pulse.consumption, currency)})",
            valueColor = MaterialTheme.colorScheme.onSurface
        )
    }

    patterns.bestNetSavingsMonth?.let { best ->
        val bestLabel = remember(best.yearMonth) {
            best.yearMonth.format(SHORT_MONTH_YEAR_FORMATTER)
        }
        FactLine(
            label = "Strongest Net Savings",
            value = "$bestLabel (${MoneyFormatter.format(best.pulse.netSavings, currency, showPlusSign = true)})",
            valueColor = if (best.pulse.netSavings.isNegative) semantic.negative else MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun FactLine(
    label: String,
    value: String,
    valueColor: Color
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
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BreakdownSectionHeader(
    title: String,
    subtitle: String,
    totalAmount: Money,
    currency: SupportedCurrency,
    isNegativeSemantic: Boolean
) {
    val semantic = ArgentalTheme.semanticColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = ArgentalSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
        Text(
            text = MoneyFormatter.format(totalAmount, currency),
            style = MaterialTheme.typography.titleMedium,
            color = when {
                totalAmount.isZero -> MaterialTheme.colorScheme.onSurfaceVariant
                isNegativeSemantic -> semantic.negative
                else -> MaterialTheme.colorScheme.primary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ExpandableCategoryRowCard(
    item: CategoryBreakdownItem,
    currency: SupportedCurrency,
    barColor: Color,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    val hasChildren = item.subcategories.isNotEmpty()
    val shareText = MonthlyPulseCalculator.formatBasisPointsPercent(item.shareBasisPoints)
    val progress = ((item.shareBasisPoints ?: 0L).coerceIn(0L, 10_000L)) / 10_000f

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (hasChildren) {
                        Modifier.clickable(onClick = onToggleExpand)
                    } else {
                        Modifier
                    }
                )
                .padding(ArgentalSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val title = if (item.isArchived) "${item.name} (Archived)" else item.name
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = buildString {
                        append("${item.transactionCount} transaction${if (item.transactionCount == 1) "" else "s"}")
                        item.economicClassification?.let {
                            append(" • ${it.displayName}")
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.size(ArgentalSpacing.sm))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = MoneyFormatter.format(item.amount, currency),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = shareText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (hasChildren) {
                    Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                    Icon(
                        imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse subcategories" else "Expand subcategories",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            LinearProgressIndicator(
                progress = { progress },
                color = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
            )

            AnimatedVisibility(
                visible = hasChildren && isExpanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = ArgentalSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    item.subcategories.forEach { sub ->
                        val subShare = MonthlyPulseCalculator.formatBasisPointsPercent(sub.shareOfTotalBasisPoints)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = ArgentalSpacing.sm, top = 2.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (sub.isArchived) "${sub.name} (Archived)" else sub.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${sub.transactionCount} transaction${if (sub.transactionCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(ArgentalSpacing.xs))
                            Text(
                                text = "${MoneyFormatter.format(sub.amount, currency)} ($subShare)",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetWorthTrajectoryCard(
    summary: AnalyticsSummary,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val changeColor = when {
        summary.netWorthChangeOverHorizon.isNegative -> semantic.negative
        summary.netWorthChangeOverHorizon.isPositive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val changeRate = MonthlyPulseCalculator.formatBasisPointsPercent(summary.netWorthChangeBasisPoints)
    val changeText = buildString {
        append(MoneyFormatter.format(summary.netWorthChangeOverHorizon, currency, showPlusSign = true))
        if (summary.netWorthChangeBasisPoints != null) {
            append(" ($changeRate)")
        }
    }

    SectionCard(title = "Financial Position Over Time (${summary.selectedHorizon.label} • incl. MTD)") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Current Net Worth",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = MoneyFormatter.format(summary.currentPosition.netWorth, currency),
                    style = MaterialTheme.typography.headlineSmall,
                    color = if (summary.currentPosition.netWorth.isNegative) semantic.negative else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
            Column(
                modifier = Modifier.weight(0.95f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "${summary.selectedHorizon.label} Change",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = changeText,
                    style = MaterialTheme.typography.titleSmall,
                    color = changeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        val maxAbsNetWorth = remember(summary.monthlySeries) {
            summary.monthlySeries.maxOfOrNull { kotlin.math.abs(it.endOfPeriodPosition.netWorth.minorUnits) }
                ?.coerceAtLeast(1L)
                ?: 1L
        }

        summary.monthlySeries.asReversed().forEach { point ->
            val pos = point.endOfPeriodPosition
            val fraction = (kotlin.math.abs(pos.netWorth.minorUnits).toFloat() / maxAbsNetWorth.toFloat())
                .coerceIn(0f, 1f)
            val label = remember(point.yearMonth, point.isCurrentIncompleteMonth) {
                val base = point.yearMonth.format(SHORT_MONTH_YEAR_FORMATTER)
                if (point.isCurrentIncompleteMonth) "$base (Now)" else base
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
                    Column(
                        modifier = Modifier.weight(1.45f),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "NW ${MoneyFormatter.format(pos.netWorth, currency)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (pos.netWorth.isNegative) semantic.negative else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Cash ${MoneyFormatter.format(pos.liquidCash, currency)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    color = if (pos.netWorth.isNegative) semantic.negative else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Month-end checkpoints include archived accounts in past periods and exclude them from Now. Reconstructed read-only from recorded transactions.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MetricColumn(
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
private fun scopeDisplayLabel(summary: AnalyticsSummary): String {
    val focused = summary.focusedMonth
    return remember(focused, summary.selectedHorizon) {
        focused?.format(MONTH_YEAR_FORMATTER) ?: "Last ${summary.selectedHorizon.months} Months (incl. MTD)"
    }
}
