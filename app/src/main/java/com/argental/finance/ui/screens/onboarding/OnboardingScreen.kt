package com.argental.finance.ui.screens.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.domain.model.BudgetPayFrequency
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    canNavigateBack: Boolean,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                OnboardingEvent.Completed -> onFinished()
            }
        }
    }

    val title = if (uiState.isEditingExistingBudget || uiState.hasExistingAccounts) {
        "Budget Profile Setup"
    } else {
        "Welcome to Argental"
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (canNavigateBack) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                },
                actions = {
                    TextButton(
                        onClick = viewModel::skipSetup,
                        enabled = !uiState.isSaving
                    ) {
                        Text(if (canNavigateBack) "Cancel" else "Skip")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        val currency = uiState.selectedCurrency
        val keyboardType = if (currency.decimalPlaces == 0) {
            KeyboardType.Number
        } else {
            KeyboardType.Decimal
        }
        val placeholderAmount = when (currency.decimalPlaces) {
            0 -> "0"
            3 -> "0.000"
            else -> "0.00"
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = ArgentalSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
        ) {
            if (uiState.errorMessage != null) {
                item(key = "error_banner") {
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
                                text = uiState.errorMessage!!,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = viewModel::dismissError) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss error"
                                )
                            }
                        }
                    }
                }
            }

            item(key = "intro_copy") {
                Text(
                    text = "Set your currency, starting balances, and financial cycle to calculate your Safe Daily Spend without creating fictional transactions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item(key = "currency_section") {
                SectionCard(title = "1. Primary Currency") {
                    if (!uiState.canChangeCurrency) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${currency.code} (${currency.symbol.trim()}) — ${currency.displayName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                        Text(
                            text = "Locked because ${uiState.existingAccountCount} active account(s) already use this currency.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Suggested from your device region: ${uiState.localeSuggestedCurrency.code} (${uiState.localeSuggestedCurrency.displayName}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                        ) {
                            SupportedCurrency.entries.forEach { option ->
                                FilterChip(
                                    selected = option == currency,
                                    onClick = { viewModel.selectCurrency(option) },
                                    label = { Text("${option.code} (${option.symbol.trim()})") }
                                )
                            }
                        }
                    }
                }
            }

            item(key = "balances_section") {
                SectionCard(title = "2. Starting Balances (Optional)") {
                    if (uiState.hasExistingAccounts) {
                        Text(
                            text = "You already have ${uiState.existingAccountCount} active account(s). Manage or add more anytime in the Accounts tab.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Optionally create initial Cash and Bank accounts with their starting balances. Leave blank to skip.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                        OutlinedTextField(
                            value = uiState.cashAccountName,
                            onValueChange = viewModel::updateCashAccountName,
                            label = { Text("Cash account name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                        OutlinedTextField(
                            value = uiState.cashOpeningBalanceInput,
                            onValueChange = viewModel::updateCashOpeningBalance,
                            label = { Text("Cash opening balance (${currency.symbol.trim()})") },
                            placeholder = { Text(placeholderAmount) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                        OutlinedTextField(
                            value = uiState.bankAccountName,
                            onValueChange = viewModel::updateBankAccountName,
                            label = { Text("Bank account name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                        OutlinedTextField(
                            value = uiState.bankOpeningBalanceInput,
                            onValueChange = viewModel::updateBankOpeningBalance,
                            label = { Text("Bank opening balance (${currency.symbol.trim()})") },
                            placeholder = { Text(placeholderAmount) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item(key = "cycle_section") {
                SectionCard(title = "3. Financial Pay Cycle") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        BudgetPayFrequency.entries.forEach { freq ->
                            FilterChip(
                                selected = uiState.payFrequency == freq,
                                onClick = { viewModel.selectPayFrequency(freq) },
                                label = { Text(freq.displayName) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                    Text(
                        text = uiState.payFrequency.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (uiState.payFrequency == BudgetPayFrequency.MONTHLY_CUSTOM_DAY) {
                        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                        CycleStepRow(
                            label = "Cycle starts on day ${uiState.customStartDayOfMonth} of each month",
                            onDecrease = { viewModel.adjustCustomStartDay(-1) },
                            onIncrease = { viewModel.adjustCustomStartDay(1) }
                        )
                    } else if (
                        uiState.payFrequency == BudgetPayFrequency.BIWEEKLY ||
                        uiState.payFrequency == BudgetPayFrequency.WEEKLY
                    ) {
                        val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }
                        val anchorLabel = remember(uiState.cycleAnchorEpochDay) {
                            LocalDate.ofEpochDay(uiState.cycleAnchorEpochDay).format(dateFormatter)
                        }
                        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                        CycleStepRow(
                            label = "Anchor payday: $anchorLabel",
                            onDecrease = { viewModel.adjustCycleAnchorDays(-1L) },
                            onIncrease = { viewModel.adjustCycleAnchorDays(1L) }
                        )
                    }
                }
            }

            item(key = "budget_inputs_section") {
                val periodIncomeLabel = when (uiState.payFrequency) {
                    BudgetPayFrequency.WEEKLY -> "Expected weekly income (${currency.symbol.trim()})"
                    BudgetPayFrequency.BIWEEKLY -> "Expected biweekly income (${currency.symbol.trim()})"
                    else -> "Expected monthly income (${currency.symbol.trim()})"
                }
                val periodFixedLabel = when (uiState.payFrequency) {
                    BudgetPayFrequency.WEEKLY -> "Weekly fixed commitments (${currency.symbol.trim()})"
                    BudgetPayFrequency.BIWEEKLY -> "Biweekly fixed commitments (${currency.symbol.trim()})"
                    else -> "Monthly fixed commitments (${currency.symbol.trim()})"
                }
                val periodSavingsLabel = when (uiState.payFrequency) {
                    BudgetPayFrequency.WEEKLY -> "Optional weekly savings target (${currency.symbol.trim()})"
                    BudgetPayFrequency.BIWEEKLY -> "Optional biweekly savings target (${currency.symbol.trim()})"
                    else -> "Optional monthly savings target (${currency.symbol.trim()})"
                }

                SectionCard(title = "4. Income, Commitments & Savings") {
                    OutlinedTextField(
                        value = uiState.expectedIncomeInput,
                        onValueChange = viewModel::updateExpectedIncome,
                        label = { Text(periodIncomeLabel) },
                        placeholder = { Text(placeholderAmount) },
                        supportingText = {
                            Text("Planning baseline only — no automatic income transaction is posted.")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                    OutlinedTextField(
                        value = uiState.fixedCommitmentsInput,
                        onValueChange = viewModel::updateFixedCommitments,
                        label = { Text(periodFixedLabel) },
                        placeholder = { Text(placeholderAmount) },
                        supportingText = {
                            Text("Rent, utilities, loan interest, and fixed bills reserved for this period.")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                    OutlinedTextField(
                        value = uiState.savingsTargetInput,
                        onValueChange = viewModel::updateSavingsTarget,
                        label = { Text(periodSavingsLabel) },
                        placeholder = { Text(placeholderAmount) },
                        supportingText = {
                            Text("Optional target reserved once before dividing your daily spend.")
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item(key = "preview_section") {
                val semantic = ArgentalTheme.semanticColors
                val pool = uiState.previewVariablePool
                val daily = uiState.previewEstimatedDailyAllowance
                SectionCard(title = "Plan Preview (${uiState.previewPeriodTotalDays}-Day Period)") {
                    if (pool == null || daily == null) {
                        Text(
                            text = "Enter an expected income greater than zero to preview your variable spending pool and daily allowance.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Variable Spending Pool",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = MoneyFormatter.format(pool, currency),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (pool.isNegative) semantic.negative else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Estimated Safe Daily Spend",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = MoneyFormatter.format(daily, currency),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (pool.isNegative || pool.isZero) {
                                    semantic.negative
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                        if (pool.minorUnits <= 0L) {
                            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                            Text(
                                text = "Fixed commitments and savings exceed or exhaust your expected income. Safe Daily Spend will show zero with a deficit notice.",
                                style = MaterialTheme.typography.bodySmall,
                                color = semantic.negative
                            )
                        }
                    }
                }
            }

            item(key = "action_buttons") {
                Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                    Button(
                        onClick = viewModel::saveAndContinue,
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (uiState.isSaving) "Saving..." else "Save & Continue")
                    }

                    OutlinedButton(
                        onClick = viewModel::skipSetup,
                        enabled = !uiState.isSaving,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (canNavigateBack) "Discard Changes" else "Skip Setup for Now")
                    }
                }
                Spacer(modifier = Modifier.height(ArgentalSpacing.lg))
            }
        }
    }
}

@Composable
private fun CycleStepRow(
    label: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.xs, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onDecrease) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Decrease"
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onIncrease) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Increase"
                )
            }
        }
    }
}
