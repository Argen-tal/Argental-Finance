package com.argental.finance.ui.screens.reconciliation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconciliationScreen(
    initialAccountId: String?,
    onNavigateBack: () -> Unit,
    onOpenQuickAdd: (
        flowType: FlowType,
        sourceAccountId: String?,
        destinationAccountId: String?,
        amountMinorUnits: Long?,
        occurredDateEpochDay: Long?
    ) -> Unit,
    onOpenTransactionsForAccount: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReconciliationViewModel = hiltViewModel()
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

    LaunchedEffect(initialAccountId) {
        viewModel.applyInitialAccountId(initialAccountId)
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.pendingNavigation) {
        val nav = uiState.pendingNavigation ?: return@LaunchedEffect
        viewModel.consumeNavigationAction()
        when (nav) {
            is ReconciliationNavigationAction.OpenQuickAdd -> onOpenQuickAdd(
                nav.flowType,
                nav.sourceAccountId,
                nav.destinationAccountId,
                nav.amountMinorUnits,
                nav.occurredDateEpochDay
            )
            is ReconciliationNavigationAction.OpenTransactionsForAccount -> onOpenTransactionsForAccount(
                nav.accountId
            )
        }
    }

    var showDatePickerDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "top_bar") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reconcile Account",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Compare Argental's ledger against your actual balance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (uiState.feedbackMessage != null) {
            item(key = "feedback_banner") {
                StatusBanner(
                    message = uiState.feedbackMessage!!,
                    isError = false,
                    onDismiss = viewModel::dismissFeedback
                )
            }
        }

        if (uiState.errorMessage != null) {
            item(key = "error_banner") {
                StatusBanner(
                    message = uiState.errorMessage!!,
                    isError = true,
                    onDismiss = viewModel::dismissError
                )
            }
        }

        if (uiState.activeAccounts.isEmpty()) {
            item(key = "no_accounts") {
                SectionCard(title = "No Active Accounts") {
                    Text(
                        text = "Add or unarchive an active Cash, Bank, Mobile Money, Credit, or Debt account to reconcile its balance.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val selectedAccount = uiState.selectedAccount
            val currency = uiState.selectedAccountCurrency

            item(key = "account_picker") {
                AccountSelectionCard(
                    activeAccounts = uiState.activeAccounts,
                    selectedAccount = selectedAccount,
                    currency = currency,
                    lastSuccessfulReconciliation = uiState.lastSuccessfulReconciliation,
                    onSelectAccount = viewModel::selectAccount
                )
            }

            if (selectedAccount != null) {
                item(key = "actual_balance_input") {
                    ActualBalanceInputCard(
                        account = selectedAccount,
                        currency = currency,
                        actualBalanceInput = uiState.actualBalanceInput,
                        actualBalanceError = uiState.actualBalanceError,
                        differenceHeadline = uiState.differenceHeadline,
                        discrepancyMinorUnits = uiState.discrepancyMinorUnits,
                        netWorthDeltaMinorUnits = uiState.netWorthDeltaMinorUnits,
                        isBalanceMatched = uiState.isBalanceMatched,
                        effectiveDateEpochDay = uiState.effectiveDateEpochDay,
                        onActualBalanceChange = viewModel::updateActualBalanceInput,
                        onMatchRecordedClick = viewModel::fillWithRecordedBalance,
                        onDateClick = { showDatePickerDialog = true }
                    )
                }

                if (uiState.hasValidActualInput) {
                    if (uiState.isBalanceMatched) {
                        item(key = "matched_actions") {
                            MatchedBalanceActionCard(
                                note = uiState.note,
                                isSubmitting = uiState.isSubmitting,
                                onNoteChange = viewModel::updateNote,
                                onConfirmMatched = viewModel::confirmMatchedBalance
                            )
                        }
                    } else if (uiState.availableDiscrepancyReasons.isNotEmpty()) {
                        item(key = "discrepancy_reasons") {
                            DiscrepancyReasonCard(
                                accountType = selectedAccount.type,
                                discrepancyMinorUnits = uiState.discrepancyMinorUnits ?: 0L,
                                reasons = uiState.availableDiscrepancyReasons,
                                selectedReason = uiState.selectedReason,
                                note = uiState.note,
                                isSubmitting = uiState.isSubmitting,
                                onSelectReason = viewModel::selectReason,
                                onNoteChange = viewModel::updateNote,
                                onProceedKnownReason = viewModel::proceedWithKnownReason,
                                onReviewAdjustment = viewModel::openReviewConfirmation
                            )
                        }
                    }
                }

                item(key = "history_header") {
                    Text(
                        text = "Reconciliation History (${uiState.selectedAccountHistory.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = ArgentalSpacing.xs)
                    )
                }

                if (uiState.selectedAccountHistory.isEmpty()) {
                    item(key = "empty_history") {
                        SectionCard {
                            Text(
                                text = "No reconciliations recorded for ${selectedAccount.name} yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(
                        items = uiState.selectedAccountHistory,
                        key = { it.id }
                    ) { record ->
                        ReconciliationHistoryCard(
                            record = record,
                            isLiability = selectedAccount.type.isLiability,
                            isSubmitting = uiState.isSubmitting,
                            onReverseClick = { viewModel.requestReversal(record) }
                        )
                    }
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xl))
        }
    }

    if (showDatePickerDialog) {
        val todayEpoch = uiState.todayEpochDay
        val initialMillis = LocalDate.ofEpochDay(uiState.effectiveDateEpochDay)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val maxMillis = LocalDate.ofEpochDay(todayEpoch)
            .atStartOfDay(ZoneOffset.UTC)
            .plusHours(12)
            .toInstant()
            .toEpochMilli()
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis <= maxMillis
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePickerDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val pickedEpochDay = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                                .toEpochDay()
                            viewModel.setEffectiveDateEpochDay(pickedEpochDay)
                        }
                        showDatePickerDialog = false
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePickerDialog = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    uiState.reviewPrompt?.let { prompt ->
        ReviewReconciliationAdjustmentDialog(
            prompt = prompt,
            isSubmitting = uiState.isSubmitting,
            onDismiss = viewModel::dismissReviewConfirmation,
            onConfirm = viewModel::confirmAdjustmentFromReview
        )
    }

    uiState.reversalCandidate?.let { record ->
        val recordCurrency = SupportedCurrency.fromCodeOrDefault(record.currencyCode)
        AlertDialog(
            onDismissRequest = viewModel::dismissReversalDialog,
            title = { Text("Reverse Reconciliation Adjustment?") },
            text = {
                Text(
                    "This will post a balanced reversing adjustment of ${
                        MoneyFormatter.format(Money(record.discrepancyMinorUnits).abs(), recordCurrency)
                    } and restore your account balance. The original reconciliation record will remain permanently in your history marked Reversed."
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmReversal,
                    enabled = !uiState.isSubmitting
                ) {
                    Text("Reverse Adjustment")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::dismissReversalDialog,
                    enabled = !uiState.isSubmitting
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AccountSelectionCard(
    activeAccounts: List<AccountEntity>,
    selectedAccount: AccountEntity?,
    currency: SupportedCurrency,
    lastSuccessfulReconciliation: ReconciliationRecordEntity?,
    onSelectAccount: (AccountEntity) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val semantic = ArgentalTheme.semanticColors

    SectionCard(title = "1. Account & Recorded Balance") {
        Box(modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { menuExpanded = true }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = ArgentalSpacing.md, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                ) {
                    if (selectedAccount != null) {
                        Icon(
                            imageVector = accountTypeIcon(selectedAccount.type),
                            contentDescription = null,
                            tint = if (selectedAccount.type.isLiability) {
                                semantic.negative
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedAccount?.name ?: "Select account",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedAccount != null) {
                            Text(
                                text = "${selectedAccount.type.displayName} • ${currency.code}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = "Choose account"
                    )
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                activeAccounts.forEach { account ->
                    val accCurrency = SupportedCurrency.fromCodeOrDefault(account.currencyCode)
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = account.name,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Text(
                                    text = "${account.type.displayName} • ${
                                        MoneyFormatter.format(Money(account.currentBalanceMinorUnits), accCurrency)
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            menuExpanded = false
                            onSelectAccount(account)
                        }
                    )
                }
            }
        }

        if (selectedAccount != null) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.md))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(ArgentalSpacing.md))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (selectedAccount.type.isLiability) {
                            "Recorded Amount Owed"
                        } else {
                            "Recorded Balance in Argental"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val lastText = lastSuccessfulReconciliation?.let {
                        "Last reconciled ${formatEpochDay(it.effectiveDateEpochDay)}"
                    } ?: selectedAccount.lastReconciledAtEpochMillis?.let {
                        "Last reconciled ${formatTimestamp(it)}"
                    } ?: "Not previously reconciled"
                    Text(
                        text = lastText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = MoneyFormatter.format(Money(selectedAccount.currentBalanceMinorUnits), currency),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selectedAccount.type.isLiability && selectedAccount.currentBalanceMinorUnits > 0L) {
                        semantic.negative
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }
}

@Composable
private fun ActualBalanceInputCard(
    account: AccountEntity,
    currency: SupportedCurrency,
    actualBalanceInput: String,
    actualBalanceError: String?,
    differenceHeadline: String?,
    discrepancyMinorUnits: Long?,
    netWorthDeltaMinorUnits: Long?,
    isBalanceMatched: Boolean,
    effectiveDateEpochDay: Long,
    onActualBalanceChange: (String) -> Unit,
    onMatchRecordedClick: () -> Unit,
    onDateClick: () -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val balanceLabel = if (account.type.isLiability) {
        "Actual amount owed (${currency.code})"
    } else {
        "Actual balance (${currency.code})"
    }
    val placeholder = when (currency.decimalPlaces) {
        0 -> "0"
        3 -> "0.000"
        else -> "0.00"
    }

    SectionCard(title = "2. Enter Actual Balance") {
        OutlinedTextField(
            value = actualBalanceInput,
            onValueChange = onActualBalanceChange,
            label = { Text(balanceLabel) },
            placeholder = { Text(placeholder) },
            prefix = { Text(currency.symbol) },
            singleLine = true,
            isError = actualBalanceError != null,
            supportingText = if (actualBalanceError != null) {
                { Text(actualBalanceError) }
            } else {
                {
                    Text(
                        if (account.type.isLiability) {
                            "Enter the positive total amount currently owed on this statement."
                        } else {
                            "Enter the exact positive balance shown on your cash count or statement."
                        }
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (currency.decimalPlaces == 0) {
                    KeyboardType.Number
                } else {
                    KeyboardType.Decimal
                }
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onMatchRecordedClick,
                modifier = Modifier.weight(1f)
            ) {
                Text("Balances Match")
            }
            OutlinedButton(
                onClick = onDateClick,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                Text(formatEpochDay(effectiveDateEpochDay), maxLines = 1)
            }
        }

        if (differenceHeadline != null && discrepancyMinorUnits != null) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.md))
            val containerColor = when {
                isBalanceMatched -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val contentColor = when {
                isBalanceMatched -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurface
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = containerColor,
                contentColor = contentColor,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(ArgentalSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    val signPrefix = when {
                        discrepancyMinorUnits > 0L -> "+"
                        else -> ""
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Difference (Actual − Recorded)",
                            style = MaterialTheme.typography.labelLarge
                        )
                        val diffColor = when {
                            isBalanceMatched -> semantic.positive
                            netWorthDeltaMinorUnits != null && netWorthDeltaMinorUnits > 0L -> semantic.positive
                            else -> semantic.caution
                        }
                        Text(
                            text = "$signPrefix${MoneyFormatter.format(Money(discrepancyMinorUnits), currency)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = diffColor
                        )
                    }
                    Text(
                        text = differenceHeadline,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (!isBalanceMatched && netWorthDeltaMinorUnits != null) {
                        val nwPrefix = if (netWorthDeltaMinorUnits > 0L) "+" else ""
                        Text(
                            text = "Net Worth impact if adjusted: $nwPrefix${
                                MoneyFormatter.format(Money(netWorthDeltaMinorUnits), currency)
                            }",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchedBalanceActionCard(
    note: String,
    isSubmitting: Boolean,
    onNoteChange: (String) -> Unit,
    onConfirmMatched: () -> Unit
) {
    SectionCard(title = "3. Confirm Verification") {
        Text(
            text = "Argental matches your actual balance. Save an audit record of this verification without creating any transaction.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        OutlinedTextField(
            value = note,
            onValueChange = onNoteChange,
            label = { Text("Optional verification note") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
        Button(
            onClick = onConfirmMatched,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
            Text("Confirm Matching Balance")
        }
    }
}

@Composable
private fun DiscrepancyReasonCard(
    accountType: AccountType,
    discrepancyMinorUnits: Long,
    reasons: List<ReconciliationReason>,
    selectedReason: ReconciliationReason?,
    note: String,
    isSubmitting: Boolean,
    onSelectReason: (ReconciliationReason) -> Unit,
    onNoteChange: (String) -> Unit,
    onProceedKnownReason: () -> Unit,
    onReviewAdjustment: () -> Unit
) {
    val activeSelectedReason = selectedReason?.takeIf { it in reasons }

    SectionCard(title = "3. Identify Reason for Difference") {
        Text(
            text = "Known missing or mistaken entries should be fixed in the transaction ledger so reports stay accurate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        reasons.forEach { reason ->
            val selected = reason == activeSelectedReason
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectReason(reason) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onSelectReason(reason) }
                )
                Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = reasonLabel(reason),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        text = reasonHelperText(reason, accountType, discrepancyMinorUnits),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (activeSelectedReason != null) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.md))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(ArgentalSpacing.md))

            if (activeSelectedReason.requiresAdjustment) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "A Reconciliation Adjustment corrects this account's balance and updates Net Worth without counting as ordinary income, expense, savings rate, or Safe Daily Spend.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(ArgentalSpacing.md)
                    )
                }
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                OutlinedTextField(
                    value = note,
                    onValueChange = onNoteChange,
                    label = { Text("Optional reconciliation note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                Button(
                    onClick = onReviewAdjustment,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Review Reconciliation Adjustment")
                }
            } else {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Record or fix the known transaction first, then return here to confirm your updated balance.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(ArgentalSpacing.md)
                    )
                }
                Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                FilledTonalButton(
                    onClick = onProceedKnownReason,
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(knownReasonActionLabel(activeSelectedReason))
                }
            }
        }
    }
}

@Composable
private fun ReviewReconciliationAdjustmentDialog(
    prompt: ReconciliationReviewPrompt,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val currency = prompt.currency
    val diffPrefix = if (prompt.discrepancyMinorUnits > 0L) "+" else ""
    val nwPrefix = if (prompt.netWorthDeltaMinorUnits > 0L) "+" else ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Confirm Reconciliation Adjustment") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                ReviewRow("Account", "${prompt.accountName} (${prompt.accountType.displayName})")
                ReviewRow("Effective Date", formatEpochDay(prompt.effectiveDateEpochDay))
                ReviewRow(
                    label = if (prompt.accountType.isLiability) "Recorded Owed" else "Recorded Balance",
                    value = MoneyFormatter.format(Money(prompt.recordedBalanceMinorUnits), currency)
                )
                ReviewRow(
                    label = if (prompt.accountType.isLiability) "Actual Owed" else "Actual Balance",
                    value = MoneyFormatter.format(Money(prompt.actualBalanceMinorUnits), currency)
                )
                ReviewRow(
                    label = "Adjustment",
                    value = "$diffPrefix${MoneyFormatter.format(Money(prompt.discrepancyMinorUnits), currency)}"
                )
                ReviewRow(
                    label = "Net Worth Impact",
                    value = "$nwPrefix${MoneyFormatter.format(Money(prompt.netWorthDeltaMinorUnits), currency)}"
                )
                if (prompt.note.isNotBlank()) {
                    ReviewRow("Note", prompt.note)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "This adjustment updates your account balance and Net Worth using balanced ledger postings. It will never appear as ordinary income or consumption spending.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSubmitting
            ) {
                Text("Confirm Adjustment")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun ReviewRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ReconciliationHistoryCard(
    record: ReconciliationRecordEntity,
    isLiability: Boolean,
    isSubmitting: Boolean,
    onReverseClick: () -> Unit
) {
    val currency = SupportedCurrency.fromCodeOrDefault(record.currencyCode)
    val semantic = ArgentalTheme.semanticColors
    val diffPrefix = if (record.discrepancyMinorUnits > 0L) "+" else ""
    val diffColor = when {
        record.status == ReconciliationStatus.REVERSED -> MaterialTheme.colorScheme.onSurfaceVariant
        record.discrepancyMinorUnits == 0L -> semantic.positive
        isLiability && record.discrepancyMinorUnits < 0L -> semantic.positive
        !isLiability && record.discrepancyMinorUnits > 0L -> semantic.positive
        else -> semantic.caution
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${record.status.displayName} • ${formatEpochDay(record.effectiveDateEpochDay)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${record.reason.displayName} • Recorded ${formatTimestamp(record.reconciledAtEpochMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (record.discrepancyMinorUnits == 0L) {
                    MoneyFormatter.format(Money.ZERO, currency)
                } else {
                    "$diffPrefix${MoneyFormatter.format(Money(record.discrepancyMinorUnits), currency)}"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = diffColor
            )
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        Text(
            text = "Recorded: ${
                MoneyFormatter.format(Money(record.calculatedBalanceMinorUnits), currency)
            } → Actual: ${
                MoneyFormatter.format(Money(record.actualBalanceMinorUnits), currency)
            }",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (record.note.isNotBlank()) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Note: ${record.note}",
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (record.adjustmentTransactionId != null) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Adjustment Ref: ${record.adjustmentTransactionId.take(8)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (record.status == ReconciliationStatus.REVERSED && record.reversedAtEpochMillis != null) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Text(
                text = "Reversed ${formatTimestamp(record.reversedAtEpochMillis)}" +
                    (record.reversalTransactionId?.let { " • Ref ${it.take(8)}" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (record.status == ReconciliationStatus.ADJUSTMENT_POSTED &&
            record.adjustmentTransactionId != null
        ) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            OutlinedButton(
                onClick = onReverseClick,
                enabled = !isSubmitting
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                Text("Reverse Adjustment")
            }
        }
    }
}

@Composable
private fun StatusBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.sm),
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
                    contentDescription = "Dismiss"
                )
            }
        }
    }
}

private fun reasonLabel(reason: ReconciliationReason): String {
    return when (reason) {
        ReconciliationReason.UNIDENTIFIED_DIFFERENCE -> "I cannot identify the difference"
        else -> reason.displayName
    }
}

private fun reasonHelperText(
    reason: ReconciliationReason,
    accountType: AccountType,
    discrepancyMinorUnits: Long
): String {
    return when (reason) {
        ReconciliationReason.BALANCE_MATCHED -> "No difference to resolve."
        ReconciliationReason.MISSING_INCOME -> "Record a missing deposit, salary, or cash inflow."
        ReconciliationReason.MISSING_EXPENSE_OR_FEE -> if (accountType == AccountType.CREDIT) {
            "Record a missing credit-funded expense, fee, or charge."
        } else {
            "Record a missing purchase, fee, or bank charge."
        }
        ReconciliationReason.MISSING_TRANSFER -> if (discrepancyMinorUnits > 0L) {
            "Record a missing incoming transfer into this account."
        } else {
            "Record a missing outgoing transfer from this account."
        }
        ReconciliationReason.MISSING_DEBT_PRINCIPAL -> if (accountType.isLiability) {
            "Record a missing loan or credit principal payment."
        } else {
            "Record a missing loan or credit principal payment made from this account."
        }
        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY -> "Inspect and edit or delete a mistaken transaction."
        ReconciliationReason.OTHER_KNOWN_TRANSACTION -> "Record another known transaction in Quick Add."
        ReconciliationReason.UNIDENTIFIED_DIFFERENCE -> "Post a dedicated reconciliation adjustment."
    }
}

private fun knownReasonActionLabel(reason: ReconciliationReason): String {
    return when (reason) {
        ReconciliationReason.MISSING_INCOME -> "Open Quick Add (Income)"
        ReconciliationReason.MISSING_EXPENSE_OR_FEE -> "Open Quick Add (Expense)"
        ReconciliationReason.MISSING_TRANSFER -> "Open Quick Add (Transfer)"
        ReconciliationReason.MISSING_DEBT_PRINCIPAL -> "Open Quick Add (Debt Payment)"
        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY -> "Review Account Transactions"
        ReconciliationReason.OTHER_KNOWN_TRANSACTION -> "Open Quick Add"
        ReconciliationReason.BALANCE_MATCHED,
        ReconciliationReason.UNIDENTIFIED_DIFFERENCE -> "Continue"
    }
}

private fun formatEpochDay(epochDay: Long): String {
    return LocalDate.ofEpochDay(epochDay)
        .format(DateTimeFormatter.ofPattern("dd MMM yyyy"))
}

private fun formatTimestamp(epochMillis: Long): String {
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"))
}

private fun accountTypeIcon(type: AccountType): ImageVector {
    return when (type) {
        AccountType.CASH -> Icons.Outlined.Payments
        AccountType.BANK -> Icons.Outlined.AccountBalance
        AccountType.MOBILE_MONEY -> Icons.Outlined.Smartphone
        AccountType.CREDIT -> Icons.Outlined.CreditCard
        AccountType.DEBT_LIABILITY -> Icons.Outlined.AccountBalanceWallet
    }
}
