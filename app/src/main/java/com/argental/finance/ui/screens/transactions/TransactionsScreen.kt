package com.argental.finance.ui.screens.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.screens.quickadd.DebtAmountField
import com.argental.finance.ui.screens.quickadd.MinorUnitKeypadInput
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val FULL_DAY_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy")
private val SHORT_DATE_WITH_YEAR_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

@Composable
fun TransactionsScreen(
    modifier: Modifier = Modifier,
    onOpenCategories: () -> Unit = {},
    onOpenRecurringSchedules: () -> Unit = {},
    onOpenCsvTransfer: () -> Unit = {},
    externalAccountFilterId: String? = null,
    onExternalAccountFilterConsumed: () -> Unit = {},
    viewModel: TransactionsViewModel = hiltViewModel()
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

    LaunchedEffect(externalAccountFilterId, viewModel) {
        if (externalAccountFilterId != null) {
            viewModel.applyExternalAccountFilter(externalAccountFilterId)
            onExternalAccountFilterConsumed()
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currency = uiState.primaryCurrency
    var overflowExpanded by remember { mutableStateOf(false) }

    val detailDialogItem = (uiState.dialogState as? LedgerDialogState.Detail)?.let { detail ->
        uiState.findItemById(detail.itemId)
    }
    val missingDetailDialogId = (uiState.dialogState as? LedgerDialogState.Detail)
        ?.takeIf { !uiState.isLoading && detailDialogItem == null }
        ?.itemId

    LaunchedEffect(missingDetailDialogId) {
        if (missingDetailDialogId != null) {
            viewModel.dismissDialog()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
    ) {
        item(key = "header", contentType = "header") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Transactions",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onOpenRecurringSchedules,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EventRepeat,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Commitments", maxLines = 1)
                    }

                    FilledTonalButton(
                        onClick = onOpenCategories,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Category,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Categories", maxLines = 1)
                    }

                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More transaction actions"
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("CSV Import & Export") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.ImportExport,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenCsvTransfer()
                                }
                            )
                        }
                    }
                }
            }
        }

        if (uiState.feedbackMessage != null) {
            item(key = "feedback", contentType = "feedback") {
                LedgerFeedbackBanner(
                    message = uiState.feedbackMessage!!,
                    onDismiss = viewModel::dismissFeedback
                )
            }
        }

        item(key = "search", contentType = "search") {
            OutlinedTextField(
                value = uiState.filters.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("Search notes, categories, accounts...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search transactions"
                    )
                },
                trailingIcon = if (uiState.filters.searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                } else {
                    null
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item(key = "filters", contentType = "filters") {
            LedgerFilterRow(
                filters = uiState.filters,
                accounts = uiState.allAccounts,
                onSelectAccount = viewModel::selectAccountFilter,
                onSelectFlow = viewModel::selectFlowFilter,
                onSelectClassification = viewModel::selectClassificationFilter,
                onResetFilters = viewModel::resetFilters
            )
        }

        when {
            uiState.isLoading -> {
                item(key = "loading", contentType = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            uiState.totalItemCount == 0 -> {
                item(key = "empty_ledger", contentType = "empty_ledger") {
                    SectionCard(title = "No Transactions Yet") {
                        Text(
                            text = "Tap the + button to record your first expense, income, transfer, or debt payment.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            uiState.dailyGroups.isEmpty() -> {
                item(key = "empty_filtered", contentType = "empty_filtered") {
                    SectionCard(title = "No Matching Transactions") {
                        Text(
                            text = "No transactions match your current search or filter criteria.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                        FilledTonalButton(onClick = viewModel::resetFilters) {
                            Text("Reset Filters")
                        }
                    }
                }
            }

            else -> {
                uiState.dailyGroups.forEach { dayGroup ->
                    item(
                        key = "day_header_${dayGroup.epochDay}",
                        contentType = "day_header"
                    ) {
                        DailyHeaderRow(
                            dayGroup = dayGroup,
                            todayEpochDay = uiState.todayEpochDay,
                            currency = currency
                        )
                    }

                    items(
                        items = dayGroup.items,
                        key = { it.id },
                        contentType = { "transaction_card" }
                    ) { item ->
                        LedgerTransactionCard(
                            item = item,
                            currency = currency,
                            onClick = { viewModel.openDetail(item) }
                        )
                    }
                }
            }
        }

        item(key = "bottom_spacer", contentType = "bottom_spacer") {
            Spacer(modifier = Modifier.height(84.dp))
        }
    }

    when (val dialog = uiState.dialogState) {
        LedgerDialogState.None -> Unit

        is LedgerDialogState.Detail -> {
            if (detailDialogItem != null) {
                TransactionDetailDialog(
                    item = detailDialogItem,
                    currency = currency,
                    onEditClick = { viewModel.openEdit(detailDialogItem) },
                    onDuplicateClick = { viewModel.requestDuplicate(detailDialogItem) },
                    onDeleteClick = { viewModel.requestDelete(detailDialogItem) },
                    onDismiss = viewModel::dismissDialog
                )
            }
        }

        is LedgerDialogState.EditTransaction -> {
            EditTransactionDialog(
                state = dialog,
                currency = currency,
                todayEpochDay = uiState.todayEpochDay,
                allAccounts = uiState.allAccounts,
                expenseGroups = uiState.activeExpenseGroups,
                incomeGroups = uiState.activeIncomeGroups,
                onSelectDebtField = viewModel::selectEditDebtField,
                onDigit = viewModel::onEditKeypadDigit,
                onDecimal = viewModel::onEditKeypadDecimalPoint,
                onBackspace = viewModel::onEditKeypadBackspace,
                onClear = viewModel::onEditKeypadClear,
                onSelectSourceAccount = viewModel::updateEditSourceAccount,
                onSelectDestinationAccount = viewModel::updateEditDestinationAccount,
                onSelectCategory = viewModel::updateEditCategory,
                onSelectDateEpochDay = viewModel::updateEditDateEpochDay,
                onNoteChange = viewModel::updateEditNote,
                onSave = viewModel::submitEdit,
                onDismiss = viewModel::dismissDialog
            )
        }

        is LedgerDialogState.ConfirmDuplicate -> {
            DuplicateTransactionDialog(
                state = dialog,
                currency = currency,
                todayEpochDay = uiState.todayEpochDay,
                onSelectDateEpochDay = viewModel::updateDuplicateDate,
                onConfirm = viewModel::confirmDuplicate,
                onDismiss = viewModel::dismissDialog
            )
        }

        is LedgerDialogState.ConfirmDelete -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                title = {
                    Text(
                        if (dialog.item.isCombinedDebtSplit) {
                            "Delete Debt Payment Split"
                        } else {
                            "Delete Transaction"
                        }
                    )
                },
                text = {
                    val detailText = if (dialog.item.isCombinedDebtSplit) {
                        "Delete \"${dialog.item.title}\"? This removes both the Principal repayment (${MoneyFormatter.format(dialog.item.principalAmount, currency)}) and linked Interest expense (${MoneyFormatter.format(dialog.item.interestAmount, currency)}) atomically and restores exact account balances."
                    } else {
                        "Delete \"${dialog.item.title}\" (${MoneyFormatter.format(dialog.item.totalAmount, currency)})? All associated ledger postings will be reversed and account balances restored."
                    }
                    Text(detailText)
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmDelete) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun LedgerFeedbackBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
                    contentDescription = "Dismiss message"
                )
            }
        }
    }
}

@Composable
private fun LedgerFilterRow(
    filters: LedgerFilterState,
    accounts: List<AccountEntity>,
    onSelectAccount: (String?) -> Unit,
    onSelectFlow: (FlowType?) -> Unit,
    onSelectClassification: (EconomicClassification?) -> Unit,
    onResetFilters: () -> Unit
) {
    var flowMenuExpanded by remember { mutableStateOf(false) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    var classMenuExpanded by remember { mutableStateOf(false) }

    val selectedAccountName = accounts.firstOrNull { it.id == filters.selectedAccountId }?.name
    val classificationEnabled = filters.selectedFlowType == null ||
        filters.selectedFlowType == FlowType.EXPENSE ||
        filters.selectedFlowType == FlowType.DEBT_PRINCIPAL_REPAYMENT

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (filters.hasActiveFilters) {
            FilterChip(
                selected = true,
                onClick = onResetFilters,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Reset filters",
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Reset") }
            )
        }

        Box {
            FilterChip(
                selected = filters.selectedFlowType != null,
                onClick = { flowMenuExpanded = true },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        filters.selectedFlowType?.let { "Type: ${flowTypeDisplay(it)}" }
                            ?: "Type: All"
                    )
                }
            )
            DropdownMenu(
                expanded = flowMenuExpanded,
                onDismissRequest = { flowMenuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("All Types") },
                    onClick = {
                        flowMenuExpanded = false
                        onSelectFlow(null)
                    }
                )
                FlowType.entries.forEach { flow ->
                    DropdownMenuItem(
                        text = { Text(flowTypeDisplay(flow)) },
                        onClick = {
                            flowMenuExpanded = false
                            onSelectFlow(flow)
                        }
                    )
                }
            }
        }

        Box {
            FilterChip(
                selected = filters.selectedAccountId != null,
                onClick = { accountMenuExpanded = true },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(selectedAccountName?.let { "Account: $it" } ?: "Account: All")
                }
            )
            DropdownMenu(
                expanded = accountMenuExpanded,
                onDismissRequest = { accountMenuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("All Accounts") },
                    onClick = {
                        accountMenuExpanded = false
                        onSelectAccount(null)
                    }
                )
                accounts.forEach { account ->
                    val label = if (account.isArchived) "${account.name} (Archived)" else account.name
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            accountMenuExpanded = false
                            onSelectAccount(account.id)
                        }
                    )
                }
            }
        }

        Box {
            FilterChip(
                selected = filters.selectedClassification != null,
                enabled = classificationEnabled,
                onClick = { classMenuExpanded = true },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        filters.selectedClassification?.let { classificationLabel(it) }
                            ?: "Class: All"
                    )
                }
            )
            DropdownMenu(
                expanded = classMenuExpanded,
                onDismissRequest = { classMenuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("All Classifications") },
                    onClick = {
                        classMenuExpanded = false
                        onSelectClassification(null)
                    }
                )
                EconomicClassification.entries.forEach { classification ->
                    DropdownMenuItem(
                        text = { Text(classificationLabel(classification)) },
                        onClick = {
                            classMenuExpanded = false
                            onSelectClassification(classification)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyHeaderRow(
    dayGroup: DailyLedgerGroup,
    todayEpochDay: Long,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val dateLabel = formatDayHeader(dayGroup.epochDay, todayEpochDay)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = ArgentalSpacing.sm, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dayGroup.dailyIncome.isPositive) {
                Text(
                    text = "+${MoneyFormatter.format(dayGroup.dailyIncome, currency)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (dayGroup.dailyConsumption.isPositive) {
                Text(
                    text = "-${MoneyFormatter.format(dayGroup.dailyConsumption, currency)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = semantic.negative
                )
            }
            if (dayGroup.dailyIncome.isZero && dayGroup.dailyConsumption.isZero) {
                Text(
                    text = "Non-consumption",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LedgerTransactionCard(
    item: LedgerTransactionItem,
    currency: SupportedCurrency,
    onClick: () -> Unit
) {
    val semantic = ArgentalTheme.semanticColors
    val formattedAmount = MoneyFormatter.format(item.totalAmount, currency)
    val (displayAmount, amountColor) = when (item.flowType) {
        FlowType.INCOME -> "+$formattedAmount" to MaterialTheme.colorScheme.primary
        FlowType.EXPENSE -> "-$formattedAmount" to semantic.negative
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "-$formattedAmount" to MaterialTheme.colorScheme.onSurface
        FlowType.INTERNAL_TRANSFER -> formattedAmount to MaterialTheme.colorScheme.onSurfaceVariant
        FlowType.RECONCILIATION_ADJUSTMENT -> {
            val delta = item.reconciliationSignedDeltaMinorUnits
            val text = if (delta != null) {
                MoneyFormatter.format(Money(delta), currency, showPlusSign = true)
            } else {
                formattedAmount
            }
            text to semantic.neutralMuted
        }
    }

    val hasArchivedRef = item.sourceAccount?.isArchived == true ||
        item.destinationAccount?.isArchived == true ||
        item.category?.isArchived == true

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = flowIcon(item.flowType),
                contentDescription = flowTypeDisplay(item.flowType),
                tint = amountColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.sm))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.isCombinedDebtSplit) {
                    Text(
                        text = "Principal ${MoneyFormatter.format(item.principalAmount, currency)} • Interest ${MoneyFormatter.format(item.interestAmount, currency)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (item.economicClassification != null ||
                    hasArchivedRef ||
                    item.isImmutableReconciliation ||
                    item.origin == TransactionOrigin.RECURRING_CONFIRMED
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        if (item.economicClassification != null) {
                            SmallTag(text = classificationLabel(item.economicClassification))
                        }
                        if (item.origin == TransactionOrigin.RECURRING_CONFIRMED) {
                            SmallTag(text = "Recurring")
                        }
                        if (hasArchivedRef) {
                            SmallTag(text = "Archived Ref")
                        }
                        if (item.isImmutableReconciliation) {
                            SmallTag(text = "Audit Adjustment")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.size(ArgentalSpacing.sm))

            Text(
                text = displayAmount,
                style = MaterialTheme.typography.titleMedium,
                color = amountColor
            )
        }
    }
}

@Composable
private fun SmallTag(text: String) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TransactionDetailDialog(
    item: LedgerTransactionItem,
    currency: SupportedCurrency,
    onEditClick: () -> Unit,
    onDuplicateClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateLabel = remember(item.occurredDateEpochDay) {
        LocalDate.ofEpochDay(item.occurredDateEpochDay).format(FULL_DAY_FORMATTER)
    }
    val titleAmountText = if (item.flowType == FlowType.RECONCILIATION_ADJUSTMENT &&
        item.reconciliationSignedDeltaMinorUnits != null
    ) {
        MoneyFormatter.format(
            Money(item.reconciliationSignedDeltaMinorUnits),
            currency,
            showPlusSign = true
        )
    } else {
        MoneyFormatter.format(item.totalAmount, currency)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = flowTypeDisplay(item.flowType),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = titleAmountText,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                if (item.isCombinedDebtSplit) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(ArgentalSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Debt Payment Breakdown",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            DetailLine(
                                label = "Principal Reduction",
                                value = MoneyFormatter.format(item.principalAmount, currency)
                            )
                            DetailLine(
                                label = "Interest Expense",
                                value = MoneyFormatter.format(item.interestAmount, currency)
                            )
                            DetailLine(
                                label = "Total Outflow",
                                value = MoneyFormatter.format(item.totalAmount, currency)
                            )
                        }
                    }
                }

                DetailLine(label = "Date", value = dateLabel)

                val sourceLabel = when (item.flowType) {
                    FlowType.INCOME -> "Destination Account"
                    FlowType.INTERNAL_TRANSFER -> "From Account"
                    FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Paid From"
                    FlowType.EXPENSE -> "Paid From"
                    FlowType.RECONCILIATION_ADJUSTMENT -> "Account"
                }
                val sourceValue = item.sourceAccount?.let { acc ->
                    if (acc.isArchived) "${acc.name} (Archived)" else acc.name
                } ?: "Unknown Account"
                DetailLine(label = sourceLabel, value = sourceValue)

                if (item.destinationAccount != null) {
                    val destLabel = if (item.flowType == FlowType.INTERNAL_TRANSFER) {
                        "To Account"
                    } else {
                        "Liability Account"
                    }
                    val destValue = if (item.destinationAccount.isArchived) {
                        "${item.destinationAccount.name} (Archived)"
                    } else {
                        item.destinationAccount.name
                    }
                    DetailLine(label = destLabel, value = destValue)
                }

                if (item.categoryDisplayPath != null) {
                    val catText = if (item.category?.isArchived == true) {
                        "${item.categoryDisplayPath} (Archived)"
                    } else {
                        item.categoryDisplayPath!!
                    }
                    DetailLine(
                        label = if (item.isCombinedDebtSplit) "Interest Category" else "Category",
                        value = catText
                    )
                }

                if (item.economicClassification != null) {
                    DetailLine(
                        label = "Classification",
                        value = classificationLabel(item.economicClassification)
                    )
                }

                if (item.origin == TransactionOrigin.RECURRING_CONFIRMED) {
                    DetailLine(
                        label = "Origin",
                        value = "Confirmed Recurring Commitment"
                    )
                }

                if (item.note.isNotBlank()) {
                    DetailLine(label = "Note", value = item.note)
                }

                if (item.isImmutableReconciliation) {
                    Text(
                        text = "Reconciliation adjustments are audit records and cannot be edited, duplicated, or deleted. Reverse them from Reconciliation if needed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        FilledTonalButton(
                            onClick = onEditClick,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Edit")
                        }
                        FilledTonalButton(
                            onClick = onDuplicateClick,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Copy")
                        }
                        OutlinedButton(
                            onClick = onDeleteClick,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun DetailLine(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.9f)
        )
        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.3f)
        )
    }
}

@Composable
private fun EditTransactionDialog(
    state: LedgerDialogState.EditTransaction,
    currency: SupportedCurrency,
    todayEpochDay: Long,
    allAccounts: List<AccountEntity>,
    expenseGroups: List<CategoryGroup>,
    incomeGroups: List<CategoryGroup>,
    onSelectDebtField: (DebtAmountField) -> Unit,
    onDigit: (Char) -> Unit,
    onDecimal: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onSelectSourceAccount: (String) -> Unit,
    onSelectDestinationAccount: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onSelectDateEpochDay: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }

    val sourceAccount = allAccounts.firstOrNull { it.id == state.sourceAccountId }
    val destinationAccount = allAccounts.firstOrNull { it.id == state.destinationAccountId }

    val eligibleSources = remember(allAccounts, state.flowType, state.sourceAccountId) {
        allAccounts.filter { acc ->
            val eligibleType = when (state.flowType) {
                FlowType.EXPENSE -> acc.type != AccountType.DEBT_LIABILITY
                FlowType.INCOME -> acc.type.isAsset
                FlowType.INTERNAL_TRANSFER -> acc.type.isLiquidCash
                FlowType.DEBT_PRINCIPAL_REPAYMENT -> acc.type.isAsset
                FlowType.RECONCILIATION_ADJUSTMENT -> false
            }
            (!acc.isArchived && eligibleType) || acc.id == state.sourceAccountId
        }
    }

    val eligibleDestinations = remember(allAccounts, state.flowType, state.sourceAccountId, state.destinationAccountId) {
        when (state.flowType) {
            FlowType.INTERNAL_TRANSFER -> allAccounts.filter { acc ->
                ((!acc.isArchived && acc.type.isLiquidCash) || acc.id == state.destinationAccountId) &&
                    acc.id != state.sourceAccountId
            }
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> allAccounts.filter { acc ->
                (!acc.isArchived && acc.type.isLiability) || acc.id == state.destinationAccountId
            }
            else -> emptyList()
        }
    }

    val categoryGroups = if (state.flowType == FlowType.INCOME) incomeGroups else expenseGroups
    val selectedCategoryName = remember(categoryGroups, state.categoryId) {
        val catId = state.categoryId
        if (catId == null) {
            null
        } else {
            var match: String? = null
            for (group in categoryGroups) {
                if (group.parent.id == catId) {
                    match = group.parent.name
                    break
                }
                val sub = group.subcategories.firstOrNull { it.id == catId }
                if (sub != null) {
                    match = "${group.parent.name} • ${sub.name}"
                    break
                }
            }
            match ?: "Archived Category (select active)"
        }
    }

    val hasArchivedReference = sourceAccount?.isArchived == true ||
        destinationAccount?.isArchived == true ||
        ((state.flowType == FlowType.EXPENSE || state.flowType == FlowType.INCOME) &&
            state.categoryId != null &&
            selectedCategoryName == "Archived Category (select active)")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(ArgentalSpacing.sm),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancel edit"
                            )
                        }
                        Text(
                            text = if (state.isCombinedDebtSplit) {
                                "Edit Debt Split"
                            } else {
                                "Edit ${flowTypeDisplay(state.flowType)}"
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = currency.code,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                ) {
                    if (state.isCombinedDebtSplit) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                        ) {
                            EditAmountCard(
                                label = "Principal",
                                value = MinorUnitKeypadInput.formatDisplay(state.primaryAmountInput, currency),
                                isSelected = state.activeDebtField == DebtAmountField.PRINCIPAL,
                                onClick = { onSelectDebtField(DebtAmountField.PRINCIPAL) },
                                modifier = Modifier.weight(1f)
                            )
                            EditAmountCard(
                                label = "Interest",
                                value = MinorUnitKeypadInput.formatDisplay(state.interestAmountInput, currency),
                                isSelected = state.activeDebtField == DebtAmountField.INTEREST,
                                onClick = { onSelectDebtField(DebtAmountField.INTEREST) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        EditAmountCard(
                            label = "${flowTypeDisplay(state.flowType)} Amount",
                            value = MinorUnitKeypadInput.formatDisplay(state.primaryAmountInput, currency),
                            isSelected = true,
                            onClick = {},
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (hasArchivedReference) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Historical archived reference preserved. Select an active account/category explicitly to save changes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(ArgentalSpacing.sm)
                            )
                        }
                    }

                    if (state.errorMessage != null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(ArgentalSpacing.sm)
                            )
                        }
                    }

                    Text(
                        text = when (state.flowType) {
                            FlowType.INCOME -> "Destination Account"
                            FlowType.INTERNAL_TRANSFER -> "From Account"
                            else -> "Pay From"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        eligibleSources.forEach { acc ->
                            val label = if (acc.isArchived) "${acc.name} (Archived)" else acc.name
                            FilterChip(
                                selected = acc.id == state.sourceAccountId,
                                onClick = { onSelectSourceAccount(acc.id) },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (state.flowType == FlowType.INTERNAL_TRANSFER ||
                        state.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
                    ) {
                        Text(
                            text = if (state.flowType == FlowType.INTERNAL_TRANSFER) {
                                "To Account"
                            } else {
                                "Liability Account"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                        ) {
                            eligibleDestinations.forEach { acc ->
                                val label = if (acc.isArchived) "${acc.name} (Archived)" else acc.name
                                FilterChip(
                                    selected = acc.id == state.destinationAccountId,
                                    onClick = { onSelectDestinationAccount(acc.id) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    if (!state.isCombinedDebtSplit &&
                        (state.flowType == FlowType.EXPENSE || state.flowType == FlowType.INCOME)
                    ) {
                        Text(
                            text = "Category",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showCategoryPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = selectedCategoryName ?: "Select Category",
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = "Choose category"
                            )
                        }
                    }

                    EditDateRow(
                        epochDay = state.occurredDateEpochDay,
                        todayEpochDay = todayEpochDay,
                        onSelectEpochDay = onSelectDateEpochDay,
                        onPickDateClick = { showDatePicker = true }
                    )

                    OutlinedTextField(
                        value = state.note,
                        onValueChange = onNoteChange,
                        label = { Text("Note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

                EditNumericKeypad(
                    currency = currency,
                    isSubmitting = state.isSubmitting,
                    onDigit = onDigit,
                    onDecimal = onDecimal,
                    onBackspace = onBackspace,
                    onClear = onClear,
                    onSave = onSave
                )
            }
        }
    }

    if (showCategoryPicker) {
        EditCategoryPickerDialog(
            groups = categoryGroups,
            selectedCategoryId = state.categoryId,
            onSelectCategory = { cat ->
                onSelectCategory(cat.id)
                showCategoryPicker = false
            },
            onDismiss = { showCategoryPicker = false }
        )
    }

    if (showDatePicker) {
        LedgerDatePickerDialog(
            initialEpochDay = state.occurredDateEpochDay,
            maxEpochDay = todayEpochDay,
            onDateSelected = { picked ->
                onSelectDateEpochDay(picked)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun EditAmountCard(
    label: String,
    value: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = 10.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EditDateRow(
    epochDay: Long,
    todayEpochDay: Long,
    onSelectEpochDay: (Long) -> Unit,
    onPickDateClick: () -> Unit
) {
    val yesterday = todayEpochDay - 1L
    val formatted = remember(epochDay) {
        LocalDate.ofEpochDay(epochDay).format(SHORT_DATE_WITH_YEAR_FORMATTER)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
    ) {
        FilterChip(
            selected = epochDay == todayEpochDay,
            onClick = { onSelectEpochDay(todayEpochDay) },
            label = { Text("Today") }
        )
        FilterChip(
            selected = epochDay == yesterday,
            onClick = { onSelectEpochDay(yesterday) },
            label = { Text("Yesterday") }
        )
        FilterChip(
            selected = epochDay != todayEpochDay && epochDay != yesterday,
            onClick = onPickDateClick,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            },
            label = { Text(formatted) }
        )
    }
}

@Composable
private fun EditNumericKeypad(
    currency: SupportedCurrency,
    isSubmitting: Boolean,
    onDigit: (Char) -> Unit,
    onDecimal: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onSave: () -> Unit
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9')
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { digits ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                digits.forEach { digit ->
                    FilledTonalButton(
                        onClick = { onDigit(digit) },
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Text(digit.toString(), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalButton(
                onClick = onDecimal,
                enabled = currency.decimalPlaces > 0,
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Text(".", style = MaterialTheme.typography.titleMedium)
            }
            FilledTonalButton(
                onClick = { onDigit('0') },
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Text("0", style = MaterialTheme.typography.titleMedium)
            }
            FilledTonalButton(
                onClick = onBackspace,
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Backspace"
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
        ) {
            OutlinedButton(
                onClick = onClear,
                enabled = !isSubmitting,
                modifier = Modifier.weight(1f)
            ) {
                Text("Clear")
            }
            Button(
                onClick = onSave,
                enabled = !isSubmitting,
                modifier = Modifier.weight(2f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                Text(if (isSubmitting) "Saving..." else "Save Changes")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditCategoryPickerDialog(
    groups: List<CategoryGroup>,
    selectedCategoryId: String?,
    onSelectCategory: (CategoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Active Category") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                groups.forEach { group ->
                    item(key = group.parent.id, contentType = "category_group") {
                        Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
                            Text(
                                text = group.parent.name,
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (group.subcategories.isEmpty()) {
                                FilterChip(
                                    selected = group.parent.id == selectedCategoryId,
                                    onClick = { onSelectCategory(group.parent) },
                                    label = { Text(group.parent.name) }
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                                ) {
                                    group.subcategories.forEach { sub ->
                                        FilterChip(
                                            selected = sub.id == selectedCategoryId,
                                            onClick = { onSelectCategory(sub) },
                                            label = { Text(sub.name) }
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun DuplicateTransactionDialog(
    state: LedgerDialogState.ConfirmDuplicate,
    currency: SupportedCurrency,
    todayEpochDay: Long,
    onSelectDateEpochDay: (Long) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val formattedTargetDate = remember(state.targetDateEpochDay) {
        LocalDate.ofEpochDay(state.targetDateEpochDay).format(SHORT_DATE_WITH_YEAR_FORMATTER)
    }
    val isOriginalDateSelectable = state.item.occurredDateEpochDay <= todayEpochDay

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Duplicate Transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                Text(
                    text = "Create a new independent copy of \"${state.item.title}\" (${MoneyFormatter.format(state.item.totalAmount, currency)}) without changing the original.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Target date: $formattedTargetDate",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    FilterChip(
                        selected = state.targetDateEpochDay == todayEpochDay,
                        onClick = { onSelectDateEpochDay(todayEpochDay) },
                        label = { Text("Today") }
                    )
                    FilterChip(
                        selected = state.targetDateEpochDay == state.item.occurredDateEpochDay,
                        enabled = isOriginalDateSelectable,
                        onClick = { onSelectDateEpochDay(state.item.occurredDateEpochDay) },
                        label = { Text("Original Date") }
                    )
                    FilterChip(
                        selected = state.targetDateEpochDay != todayEpochDay &&
                            state.targetDateEpochDay != state.item.occurredDateEpochDay,
                        onClick = { showDatePicker = true },
                        label = { Text("Pick Date") }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Duplicate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )

    if (showDatePicker) {
        LedgerDatePickerDialog(
            initialEpochDay = state.targetDateEpochDay,
            maxEpochDay = todayEpochDay,
            onDateSelected = { picked ->
                onSelectDateEpochDay(picked)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LedgerDatePickerDialog(
    initialEpochDay: Long,
    maxEpochDay: Long,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val maxYear = remember(maxEpochDay) { LocalDate.ofEpochDay(maxEpochDay).year }
    val clampedInitialEpochDay = initialEpochDay.coerceAtMost(maxEpochDay)
    val initialMillis = remember(clampedInitialEpochDay) {
        LocalDate.ofEpochDay(clampedInitialEpochDay)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = remember(maxEpochDay, maxYear) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val epochDay = Instant.ofEpochMilli(utcTimeMillis)
                        .atZone(ZoneOffset.UTC)
                        .toLocalDate()
                        .toEpochDay()
                    return epochDay <= maxEpochDay
                }

                override fun isSelectableYear(year: Int): Boolean = year <= maxYear
            }
        }
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val day = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay()
                        onDateSelected(day.coerceAtMost(maxEpochDay))
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

private fun formatDayHeader(
    epochDay: Long,
    todayEpochDay: Long
): String {
    return when (epochDay) {
        todayEpochDay -> "Today"
        todayEpochDay - 1L -> "Yesterday"
        else -> LocalDate.ofEpochDay(epochDay).format(FULL_DAY_FORMATTER)
    }
}

private fun flowTypeDisplay(flowType: FlowType): String {
    return when (flowType) {
        FlowType.EXPENSE -> "Expense"
        FlowType.INCOME -> "Income"
        FlowType.INTERNAL_TRANSFER -> "Transfer"
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Debt Payment"
        FlowType.RECONCILIATION_ADJUSTMENT -> "Reconciliation"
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

private fun classificationLabel(classification: EconomicClassification): String {
    return when (classification) {
        EconomicClassification.FIXED_COMMITTED -> "Fixed / Committed"
        EconomicClassification.VARIABLE_ESSENTIAL -> "Variable Essential"
        EconomicClassification.DISCRETIONARY -> "Discretionary"
    }
}
