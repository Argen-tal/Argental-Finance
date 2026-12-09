package com.argental.finance.ui.screens.quickadd

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun QuickAddScreen(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    prefillFlowType: FlowType? = null,
    prefillSourceAccountId: String? = null,
    prefillDestinationAccountId: String? = null,
    prefillAmountMinorUnits: Long? = null,
    prefillOccurredDateEpochDay: Long? = null,
    viewModel: QuickAddViewModel = hiltViewModel()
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

    LaunchedEffect(
        prefillFlowType,
        prefillSourceAccountId,
        prefillDestinationAccountId,
        prefillAmountMinorUnits,
        prefillOccurredDateEpochDay
    ) {
        viewModel.applyPrefill(
            flowType = prefillFlowType,
            sourceAccountId = prefillSourceAccountId,
            destinationAccountId = prefillDestinationAccountId,
            amountMinorUnits = prefillAmountMinorUnits,
            occurredDateEpochDay = prefillOccurredDateEpochDay
        )
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val currentOnClose by rememberUpdatedState(onClose)
    var hasRequestedClose by remember { mutableStateOf(false) }
    var showCategoryHierarchyDialog by remember { mutableStateOf(false) }
    var showDatePickerDialog by remember { mutableStateOf(false) }

    val triggerClose: () -> Unit = {
        if (!hasRequestedClose) {
            hasRequestedClose = true
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            currentOnClose()
        }
    }

    LaunchedEffect(uiState.submittedSuccessfully) {
        if (uiState.submittedSuccessfully) {
            viewModel.consumeSubmissionSuccess()
            triggerClose()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.sm)
    ) {
        QuickAddTopBar(
            currency = uiState.primaryCurrency,
            onClose = triggerClose
        )

        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        FlowSelectorRow(
            selectedFlowType = uiState.selectedFlowType,
            onSelectFlow = viewModel::selectFlowType
        )

        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
        ) {
            AmountDisplaySection(
                uiState = uiState,
                onSelectDebtField = viewModel::selectDebtAmountField
            )

            if (uiState.errorMessage != null) {
                ErrorBanner(
                    message = uiState.errorMessage!!,
                    onDismiss = viewModel::dismissError
                )
            }

            AccountsSelectionSection(
                uiState = uiState,
                onSelectSourceAccount = viewModel::selectSourceAccount,
                onSelectDestinationAccount = viewModel::selectDestinationAccount
            )

            if (uiState.selectedFlowType == FlowType.EXPENSE || uiState.selectedFlowType == FlowType.INCOME) {
                CategoryQuickSection(
                    recentCategories = uiState.recentCategories,
                    selectedCategoryOption = uiState.selectedCategoryOption,
                    hasAnyCategories = uiState.categoryGroups.isNotEmpty(),
                    onSelectCategory = viewModel::selectCategory,
                    onBrowseAllClick = { showCategoryHierarchyDialog = true }
                )
            }

            DateQuickRow(
                occurredDateEpochDay = uiState.occurredDateEpochDay,
                todayEpochDay = uiState.todayEpochDay,
                onSelectEpochDay = viewModel::setDateEpochDay,
                onPickDateClick = { showDatePickerDialog = true }
            )

            OutlinedTextField(
                value = uiState.note,
                onValueChange = viewModel::updateNote,
                label = { Text("Note (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        NumericKeypadAndSubmit(
            currency = uiState.primaryCurrency,
            isSubmitting = uiState.isSubmitting,
            submitLabel = submitButtonLabel(uiState.selectedFlowType),
            onDigit = viewModel::onKeypadDigit,
            onDecimal = viewModel::onKeypadDecimalPoint,
            onBackspace = viewModel::onKeypadBackspace,
            onClear = viewModel::onKeypadClear,
            onSubmit = viewModel::submit
        )
    }

    if (showCategoryHierarchyDialog) {
        CategoryHierarchyPickerDialog(
            flowType = uiState.selectedFlowType,
            groups = uiState.categoryGroups,
            selectedCategoryId = uiState.selectedCategoryId,
            onSelectCategory = { category ->
                viewModel.selectCategory(category)
                showCategoryHierarchyDialog = false
            },
            onDismiss = { showCategoryHierarchyDialog = false }
        )
    }

    if (showDatePickerDialog) {
        QuickAddDatePickerDialog(
            initialEpochDay = uiState.occurredDateEpochDay,
            maxEpochDay = uiState.todayEpochDay,
            onDateSelected = { epochDay ->
                viewModel.setDateEpochDay(epochDay)
                showDatePickerDialog = false
            },
            onDismiss = { showDatePickerDialog = false }
        )
    }
}

@Composable
private fun QuickAddTopBar(
    currency: SupportedCurrency,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close Quick Add"
                )
            }
            Text(
                text = "Quick Add",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ) {
            Text(
                text = currency.code,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun FlowSelectorRow(
    selectedFlowType: FlowType,
    onSelectFlow: (FlowType) -> Unit
) {
    val options = listOf(
        FlowType.EXPENSE to "Expense",
        FlowType.INCOME to "Income",
        FlowType.INTERNAL_TRANSFER to "Transfer",
        FlowType.DEBT_PRINCIPAL_REPAYMENT to "Debt"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
    ) {
        options.forEach { (flow, label) ->
            FilterChip(
                selected = selectedFlowType == flow,
                onClick = { onSelectFlow(flow) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun AmountDisplaySection(
    uiState: QuickAddUiState,
    onSelectDebtField: (DebtAmountField) -> Unit
) {
    if (uiState.selectedFlowType != FlowType.DEBT_PRINCIPAL_REPAYMENT) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ArgentalSpacing.md, vertical = 14.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = when (uiState.selectedFlowType) {
                        FlowType.EXPENSE -> "Expense Amount"
                        FlowType.INCOME -> "Income Amount"
                        FlowType.INTERNAL_TRANSFER -> "Transfer Amount"
                        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Principal"
                        FlowType.RECONCILIATION_ADJUSTMENT -> "Adjustment Amount"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = uiState.primaryAmountDisplay,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                DebtAmountCard(
                    label = "Principal",
                    amountDisplay = uiState.primaryAmountDisplay,
                    isSelected = uiState.activeDebtField == DebtAmountField.PRINCIPAL,
                    onClick = { onSelectDebtField(DebtAmountField.PRINCIPAL) },
                    modifier = Modifier.weight(1f)
                )
                DebtAmountCard(
                    label = "Interest",
                    amountDisplay = uiState.interestAmountDisplay,
                    isSelected = uiState.activeDebtField == DebtAmountField.INTEREST,
                    onClick = { onSelectDebtField(DebtAmountField.INTEREST) },
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "Principal reduces owed balance • Interest posts to Loan / Credit Interest expense",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DebtAmountCard(
    label: String,
    amountDisplay: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.sm, vertical = 12.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = amountDisplay,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ErrorBanner(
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
                .padding(horizontal = ArgentalSpacing.sm, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss error",
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun AccountsSelectionSection(
    uiState: QuickAddUiState,
    onSelectSourceAccount: (AccountEntity) -> Unit,
    onSelectDestinationAccount: (AccountEntity) -> Unit
) {
    val sourceLabel = when (uiState.selectedFlowType) {
        FlowType.EXPENSE -> "Pay From"
        FlowType.INCOME -> "Deposit To"
        FlowType.INTERNAL_TRANSFER -> "From Asset Account"
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Pay From Asset Account"
        FlowType.RECONCILIATION_ADJUSTMENT -> "Account"
    }

    AccountStrip(
        label = sourceLabel,
        accounts = uiState.eligibleSourceAccounts,
        selectedAccountId = uiState.selectedSourceAccountId,
        currency = uiState.primaryCurrency,
        emptyHint = "No eligible active account. Add an account in the Accounts tab first.",
        onSelect = onSelectSourceAccount
    )

    if (uiState.selectedFlowType == FlowType.INTERNAL_TRANSFER ||
        uiState.selectedFlowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
    ) {
        val destLabel = if (uiState.selectedFlowType == FlowType.INTERNAL_TRANSFER) {
            "To Asset Account"
        } else {
            "Liability Account"
        }
        val emptyDestHint = if (uiState.selectedFlowType == FlowType.INTERNAL_TRANSFER) {
            "Add at least two active Cash, Bank, or Mobile Money accounts to transfer."
        } else {
            "No active Credit or Debt/Liability account available."
        }
        AccountStrip(
            label = destLabel,
            accounts = uiState.eligibleDestinationAccounts,
            selectedAccountId = uiState.selectedDestinationAccountId,
            currency = uiState.primaryCurrency,
            emptyHint = emptyDestHint,
            onSelect = onSelectDestinationAccount
        )
    }
}

@Composable
private fun AccountStrip(
    label: String,
    accounts: List<AccountEntity>,
    selectedAccountId: String?,
    currency: SupportedCurrency,
    emptyHint: String,
    onSelect: (AccountEntity) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (accounts.isEmpty()) {
            Text(
                text = emptyHint,
                style = MaterialTheme.typography.bodyMedium,
                color = ArgentalTheme.semanticColors.negative
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                accounts.forEach { account ->
                    val isSelected = account.id == selectedAccountId
                    val balanceText = MoneyFormatter.format(
                        Money(account.currentBalanceMinorUnits),
                        currency
                    )
                    val chipText = if (account.type.isLiability) {
                        "${account.name} ($balanceText owed)"
                    } else {
                        "${account.name} ($balanceText)"
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelect(account) },
                        label = { Text(chipText) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryQuickSection(
    recentCategories: List<QuickAddCategoryOption>,
    selectedCategoryOption: QuickAddCategoryOption?,
    hasAnyCategories: Boolean,
    onSelectCategory: (CategoryEntity) -> Unit,
    onBrowseAllClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Category",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = onBrowseAllClick,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("All Categories")
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = "Browse all categories",
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (!hasAnyCategories) {
            Text(
                text = "No active categories available.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            if (recentCategories.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                ) {
                    recentCategories.forEach { option ->
                        FilterChip(
                            selected = option.category.id == selectedCategoryOption?.category?.id,
                            onClick = { onSelectCategory(option.category) },
                            label = { Text(option.displayPath) }
                        )
                    }
                }
            }

            if (selectedCategoryOption != null &&
                recentCategories.none { it.category.id == selectedCategoryOption.category.id }
            ) {
                FilterChip(
                    selected = true,
                    onClick = onBrowseAllClick,
                    label = { Text("Selected: ${selectedCategoryOption.displayPath}") }
                )
            } else if (recentCategories.isEmpty() && selectedCategoryOption == null) {
                OutlinedButton(
                    onClick = onBrowseAllClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Choose Category")
                }
            }
        }
    }
}

@Composable
private fun DateQuickRow(
    occurredDateEpochDay: Long,
    todayEpochDay: Long,
    onSelectEpochDay: (Long) -> Unit,
    onPickDateClick: () -> Unit
) {
    val yesterday = todayEpochDay - 1L
    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }
    val selectedLabel = remember(occurredDateEpochDay) {
        LocalDate.ofEpochDay(occurredDateEpochDay).format(dateFormatter)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
    ) {
        FilterChip(
            selected = occurredDateEpochDay == todayEpochDay,
            onClick = { onSelectEpochDay(todayEpochDay) },
            label = { Text("Today") }
        )
        FilterChip(
            selected = occurredDateEpochDay == yesterday,
            onClick = { onSelectEpochDay(yesterday) },
            label = { Text("Yesterday") }
        )
        FilterChip(
            selected = occurredDateEpochDay != todayEpochDay && occurredDateEpochDay != yesterday,
            onClick = onPickDateClick,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.CalendarToday,
                    contentDescription = "Select date",
                    modifier = Modifier.size(16.dp)
                )
            },
            label = { Text(selectedLabel) }
        )
    }
}

@Composable
private fun NumericKeypadAndSubmit(
    currency: SupportedCurrency,
    isSubmitting: Boolean,
    submitLabel: String,
    onDigit: (Char) -> Unit,
    onDecimal: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9')
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { rowDigits ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rowDigits.forEach { digit ->
                    KeypadButton(
                        onClick = { onDigit(digit) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = digit.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            KeypadButton(
                onClick = onDecimal,
                enabled = currency.decimalPlaces > 0,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = ".",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium
                )
            }
            KeypadButton(
                onClick = { onDigit('0') },
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "0",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium
                )
            }
            KeypadButton(
                onClick = onBackspace,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                    contentDescription = "Backspace"
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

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
                onClick = onSubmit,
                enabled = !isSubmitting,
                modifier = Modifier.weight(2f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                Text(if (isSubmitting) "Saving..." else submitLabel)
            }
        }
    }
}

@Composable
private fun KeypadButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(vertical = 10.dp),
        modifier = modifier.height(46.dp)
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryHierarchyPickerDialog(
    flowType: FlowType,
    groups: List<CategoryGroup>,
    selectedCategoryId: String?,
    onSelectCategory: (CategoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val title = if (flowType == FlowType.INCOME) "Select Income Category" else "Select Expense Category"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                groups.forEach { group ->
                    item(key = group.parent.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = group.parent.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (group.parent.economicClassification != null) {
                                    Text(
                                        text = classificationLabel(group.parent.economicClassification),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickAddDatePickerDialog(
    initialEpochDay: Long,
    maxEpochDay: Long,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val maxYear = remember(maxEpochDay) { LocalDate.ofEpochDay(maxEpochDay).year }
    val clampedInitialEpochDay = initialEpochDay.coerceAtMost(maxEpochDay)
    val initialUtcMillis = remember(clampedInitialEpochDay) {
        LocalDate.ofEpochDay(clampedInitialEpochDay)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialUtcMillis,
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
                    val selectedMillis = datePickerState.selectedDateMillis
                    if (selectedMillis != null) {
                        val epochDay = Instant.ofEpochMilli(selectedMillis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay()
                        onDateSelected(epochDay.coerceAtMost(maxEpochDay))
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

private fun submitButtonLabel(flowType: FlowType): String {
    return when (flowType) {
        FlowType.EXPENSE -> "Save Expense"
        FlowType.INCOME -> "Save Income"
        FlowType.INTERNAL_TRANSFER -> "Save Transfer"
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Save Payment"
        FlowType.RECONCILIATION_ADJUSTMENT -> "Reconcile"
    }
}

private fun classificationLabel(classification: EconomicClassification): String {
    return when (classification) {
        EconomicClassification.FIXED_COMMITTED -> "Fixed / Committed"
        EconomicClassification.VARIABLE_ESSENTIAL -> "Variable Essential"
        EconomicClassification.DISCRETIONARY -> "Discretionary"
    }
}
