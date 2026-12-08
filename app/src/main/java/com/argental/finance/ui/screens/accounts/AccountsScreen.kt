ppackage com.argental.finance.ui.screens.accounts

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.model.AccountType
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun AccountsScreen(
    modifier: Modifier = Modifier,
    onOpenReconciliation: (String?) -> Unit = {},
    viewModel: AccountsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currency = uiState.primaryCurrency
    val hasActiveAccounts = uiState.assetAccounts.isNotEmpty() || uiState.liabilityAccounts.isNotEmpty()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "header") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            AccountsHeader(
                currency = currency,
                canChangeCurrency = uiState.canChangePrimaryCurrency,
                canReconcile = hasActiveAccounts,
                onSelectCurrencyClick = viewModel::openCurrencySelector,
                onReconcileClick = { onOpenReconciliation(null) },
                onAddAccountClick = viewModel::openCreateDialog
            )
        }

        if (uiState.feedbackMessage != null) {
            item(key = "feedback") {
                FeedbackBanner(
                    message = uiState.feedbackMessage!!,
                    onDismiss = viewModel::dismissFeedback
                )
            }
        }

        item(key = "position_summary") {
            PositionSummaryCard(
                summary = uiState.positionSummary,
                currency = currency
            )
        }

        if (uiState.assetAccounts.isEmpty() && uiState.liabilityAccounts.isEmpty()) {
            item(key = "empty_accounts") {
                EmptyAccountsCard(
                    currency = currency,
                    onCreateAccountClick = viewModel::openCreateDialog
                )
            }
        } else {
            item(key = "assets_header") {
                GroupHeader(
                    title = "Assets",
                    trailingAmount = MoneyFormatter.format(uiState.positionSummary.totalAssets, currency)
                )
            }
            if (uiState.assetAccounts.isEmpty()) {
                item(key = "empty_assets") {
                    SectionCard {
                        Text(
                            text = "No active cash, bank, or mobile money accounts.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(
                    items = uiState.assetAccounts,
                    key = { it.id }
                ) { account ->
                    AccountItemCard(
                        account = account,
                        currency = currency,
                        onReconcileClick = { onOpenReconciliation(account.id) },
                        onRenameClick = { viewModel.openRenameDialog(account) },
                        onArchiveToggleClick = { viewModel.setAccountArchived(account.id, true) },
                        onDeleteClick = { viewModel.requestDeleteAccount(account) }
                    )
                }
            }

            item(key = "liabilities_header") {
                GroupHeader(
                    title = "Liabilities",
                    trailingAmount = MoneyFormatter.format(uiState.positionSummary.totalLiabilities, currency)
                )
            }
            if (uiState.liabilityAccounts.isEmpty()) {
                item(key = "empty_liabilities") {
                    SectionCard {
                        Text(
                            text = "No active credit or debt/liability accounts.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(
                    items = uiState.liabilityAccounts,
                    key = { it.id }
                ) { account ->
                    AccountItemCard(
                        account = account,
                        currency = currency,
                        onReconcileClick = { onOpenReconciliation(account.id) },
                        onRenameClick = { viewModel.openRenameDialog(account) },
                        onArchiveToggleClick = { viewModel.setAccountArchived(account.id, true) },
                        onDeleteClick = { viewModel.requestDeleteAccount(account) }
                    )
                }
            }
        }

        if (uiState.archivedAccounts.isNotEmpty()) {
            item(key = "archived_toggle") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.toggleShowArchived() }
                        .padding(vertical = ArgentalSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Archived Accounts (${uiState.archivedAccounts.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = if (uiState.showArchived) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (uiState.showArchived) "Collapse archived" else "Expand archived",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (uiState.showArchived) {
                items(
                    items = uiState.archivedAccounts,
                    key = { it.id }
                ) { account ->
                    AccountItemCard(
                        account = account,
                        currency = currency,
                        onReconcileClick = null,
                        onRenameClick = { viewModel.openRenameDialog(account) },
                        onArchiveToggleClick = { viewModel.setAccountArchived(account.id, false) },
                        onDeleteClick = { viewModel.requestDeleteAccount(account) }
                    )
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    when (val dialog = uiState.dialogState) {
        AccountDialogState.None -> Unit
        is AccountDialogState.CreateAccount -> {
            CreateAccountDialog(
                state = dialog,
                currency = currency,
                onNameChange = viewModel::updateCreateName,
                onTypeSelect = viewModel::updateCreateType,
                onOpeningBalanceChange = viewModel::updateCreateOpeningBalance,
                onDismiss = viewModel::dismissDialog,
                onConfirm = viewModel::submitCreateAccount
            )
        }

        is AccountDialogState.RenameAccount -> {
            RenameAccountDialog(
                state = dialog,
                onNameChange = viewModel::updateRenameInput,
                onDismiss = viewModel::dismissDialog,
                onConfirm = viewModel::submitRenameAccount
            )
        }

        is AccountDialogState.ConfirmDelete -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                title = { Text("Delete Account") },
                text = {
                    Text(
                        "Delete \"${dialog.account.name}\"? Accounts with existing transactions or ledger history cannot be deleted."
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmDeleteAccount) {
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

        AccountDialogState.SelectPrimaryCurrency -> {
            PrimaryCurrencyDialog(
                selectedCurrency = currency,
                onSelect = viewModel::selectPrimaryCurrency,
                onDismiss = viewModel::dismissDialog
            )
        }
    }
}

@Composable
private fun AccountsHeader(
    currency: SupportedCurrency,
    canChangeCurrency: Boolean,
    canReconcile: Boolean,
    onSelectCurrencyClick: () -> Unit,
    onReconcileClick: () -> Unit,
    onAddAccountClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
            Text(
                text = "Accounts",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            AssistChip(
                onClick = onSelectCurrencyClick,
                label = { Text("${currency.code} (${currency.symbol.trim()})") },
                leadingIcon = if (!canChangeCurrency) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Currency locked",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    null
                }
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canReconcile) {
                OutlinedButton(onClick = onReconcileClick) {
                    Icon(
                        imageVector = Icons.Outlined.FactCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                    Text("Reconcile")
                }
            }
            FilledTonalButton(onClick = onAddAccountClick) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                Text("New")
            }
        }
    }
}

@Composable
private fun FeedbackBanner(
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
                    contentDescription = "Dismiss message"
                )
            }
        }
    }
}

@Composable
private fun PositionSummaryCard(
    summary: AccountPositionSummary,
    currency: SupportedCurrency
) {
    val semantic = ArgentalTheme.semanticColors
    val netWorthColor = when {
        summary.netWorth.isNegative -> semantic.negative
        else -> MaterialTheme.colorScheme.onSurface
    }
    SectionCard(title = "Financial Position") {
        Text(
            text = "Net Worth",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = MoneyFormatter.format(summary.netWorth, currency),
            style = MaterialTheme.typography.headlineMedium,
            color = netWorthColor
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SummaryMetric(
                label = "Liquid Cash",
                value = MoneyFormatter.format(summary.liquidCash, currency),
                modifier = Modifier.weight(1f)
            )
            SummaryMetric(
                label = "Total Assets",
                value = MoneyFormatter.format(summary.totalAssets, currency),
                modifier = Modifier.weight(1f)
            )
            SummaryMetric(
                label = "Total Liabilities",
                value = MoneyFormatter.format(summary.totalLiabilities, currency),
                valueColor = if (summary.totalLiabilities.isPositive) {
                    semantic.negative
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor
        )
    }
}

@Composable
private fun EmptyAccountsCard(
    currency: SupportedCurrency,
    onCreateAccountClick: () -> Unit
) {
    SectionCard(title = "Get Started") {
        Text(
            text = "Primary currency is set to ${currency.displayName} (${currency.code}). Add your cash, bank, mobile money, credit, or debt accounts to begin tracking balances.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
        FilledTonalButton(onClick = onCreateAccountClick) {
            Text("Add First Account")
        }
    }
}

@Composable
private fun GroupHeader(
    title: String,
    trailingAmount: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = ArgentalSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = trailingAmount,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AccountItemCard(
    account: AccountEntity,
    currency: SupportedCurrency,
    onReconcileClick: (() -> Unit)?,
    onRenameClick: () -> Unit,
    onArchiveToggleClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val semantic = ArgentalTheme.semanticColors

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = accountTypeIcon(account.type),
                contentDescription = account.type.displayName,
                tint = if (account.type.isLiability) {
                    semantic.negative
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = account.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val baseSubtitle = if (account.type.isLiability) {
                    "${account.type.displayName} • Amount owed"
                } else {
                    account.type.displayName
                }
                val reconciledText = account.lastReconciledAtEpochMillis?.let { millis ->
                    " • Reconciled ${formatReconciledDate(millis)}"
                } ?: ""
                Text(
                    text = baseSubtitle + reconciledText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                val formattedBalance = MoneyFormatter.format(
                    Money(account.currentBalanceMinorUnits),
                    currency
                )
                Text(
                    text = formattedBalance,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (account.type.isLiability && account.currentBalanceMinorUnits > 0L) {
                        semantic.negative
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                if (account.type.isLiability) {
                    Text(
                        text = "Owed",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Account actions for ${account.name}"
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    if (onReconcileClick != null && !account.isArchived) {
                        DropdownMenuItem(
                            text = { Text("Reconcile") },
                            onClick = {
                                menuExpanded = false
                                onReconcileClick()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menuExpanded = false
                            onRenameClick()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (account.isArchived) "Unarchive" else "Archive") },
                        onClick = {
                            menuExpanded = false
                            onArchiveToggleClick()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            menuExpanded = false
                            onDeleteClick()
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateAccountDialog(
    state: AccountDialogState.CreateAccount,
    currency: SupportedCurrency,
    onNameChange: (String) -> Unit,
    onTypeSelect: (AccountType) -> Unit,
    onOpeningBalanceChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Account (${currency.code})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("Account name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Account type",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    AccountType.entries.forEach { type ->
                        FilterChip(
                            selected = state.selectedType == type,
                            onClick = { onTypeSelect(type) },
                            label = { Text(type.displayName) }
                        )
                    }
                }
                val balanceLabel = if (state.selectedType.isLiability) {
                    "Opening amount owed (${currency.symbol.trim()})"
                } else {
                    "Opening balance (${currency.symbol.trim()})"
                }
                val placeholderExample = when (currency.decimalPlaces) {
                    0 -> "0"
                    3 -> "0.000"
                    else -> "0.00"
                }
                OutlinedTextField(
                    value = state.openingBalanceInput,
                    onValueChange = onOpeningBalanceChange,
                    label = { Text(balanceLabel) },
                    placeholder = { Text(placeholderExample) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (currency.decimalPlaces == 0) {
                            KeyboardType.Number
                        } else {
                            KeyboardType.Decimal
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun RenameAccountDialog(
    state: AccountDialogState.RenameAccount,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                OutlinedTextField(
                    value = state.nameInput,
                    onValueChange = onNameChange,
                    label = { Text("Account name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun PrimaryCurrencyDialog(
    selectedCurrency: SupportedCurrency,
    onSelect: (SupportedCurrency) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Primary Currency") },
        text = {
            LazyColumn(
                modifier = Modifier.height(320.dp),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
            ) {
                items(SupportedCurrency.entries, key = { it.code }) { currency ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(currency) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currency == selectedCurrency,
                            onClick = { onSelect(currency) }
                        )
                        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
                        Column {
                            Text(
                                text = "${currency.code} (${currency.symbol.trim()}) — ${currency.displayName}",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = "${currency.decimalPlaces} decimal places",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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

private fun formatReconciledDate(epochMillis: Long): String {
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd MMM"))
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
