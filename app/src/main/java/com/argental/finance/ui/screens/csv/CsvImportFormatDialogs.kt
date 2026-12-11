package com.argental.finance.ui.screens.csv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.repository.CounterpartyGroupSummary
import com.argental.finance.data.repository.GenericBatchConfigUpdate
import com.argental.finance.data.repository.OwnNameBankGroup
import com.argental.finance.data.repository.OwnNameResolutionAction
import com.argental.finance.data.repository.PendingGenericCsvImport
import com.argental.finance.data.repository.SweepHandlingMode
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.FlowType
import com.argental.finance.ui.theme.ArgentalTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreStagingGenericAccountDialog(
    pending: PendingGenericCsvImport,
    activeAccounts: List<AccountEntity>,
    onReanalyzeStructure: (CsvDelimiterOption, Int?, Boolean) -> Unit,
    onConfirm: (String?, CsvDateFormatOption?, SweepHandlingMode, String?, AccountType) -> Unit,
    onDismiss: () -> Unit
) {
    val inspection = pending.inspection
    val liquidAccounts = remember(activeAccounts) {
        activeAccounts.filter { !it.isArchived && it.type.isLiquidCash }
    }
    var createNewAccount by remember(pending.recommendedAccountId, liquidAccounts.size) {
        mutableStateOf(pending.recommendedAccountId == null && liquidAccounts.isEmpty())
    }
    var selectedAccountId by remember(pending.recommendedAccountId) {
        mutableStateOf(pending.recommendedAccountId)
    }
    val defaultSuggestedNewName = remember(inspection.verifiedFormat, inspection.statementMetadata) {
        inspection.verifiedFormat?.defaultWalletAccountName
            ?: inspection.statementMetadata.bankOrProvider
            ?: "Bank Account"
    }
    var newAccountName by remember(defaultSuggestedNewName) {
        mutableStateOf(defaultSuggestedNewName)
    }
    var newAccountType by remember(inspection.verifiedFormat) {
        mutableStateOf(
            if (inspection.verifiedFormat != null) AccountType.MOBILE_MONEY else AccountType.BANK
        )
    }
    var sweepMode by remember(pending.detectedSweepCount) {
        mutableStateOf(SweepHandlingMode.EXCLUDE_SWEEPS)
    }
    var selectedDateOption by remember(pending.suggestedDateFormatOption) {
        mutableStateOf(pending.suggestedDateFormatOption)
    }
    var showAdvanced by remember(inspection.requiresHeaderConfirmation, inspection.dateDetection.isAmbiguous) {
        mutableStateOf(inspection.requiresHeaderConfirmation || inspection.dateDetection.isAmbiguous)
    }

    var accountExpanded by remember { mutableStateOf(false) }
    var dateExpanded by remember { mutableStateOf(false) }
    var delimiterExpanded by remember { mutableStateOf(false) }
    var headerExpanded by remember { mutableStateOf(false) }

    val selectedAccount = liquidAccounts.firstOrNull { it.id == selectedAccountId }
    val canConfirm = if (createNewAccount) {
        newAccountName.trim().isNotEmpty()
    } else {
        selectedAccount != null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = inspection.verifiedFormat?.displayName ?: "Import Bank CSV",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${pending.fileName} • ${inspection.dataRowCount} rows",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        inspection.statementMetadata.accountName?.let {
                            Text("Account Holder: $it", style = MaterialTheme.typography.bodySmall)
                        }
                        inspection.statementMetadata.statementPeriod?.let {
                            Text(
                                "Period: $it",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 1. Account selection or instant creation
                Text(
                    text = "Which account is this statement for?",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (liquidAccounts.isNotEmpty()) {
                        FilterChip(
                            selected = !createNewAccount,
                            onClick = { createNewAccount = false },
                            label = { Text("Existing Account") }
                        )
                    }
                    FilterChip(
                        selected = createNewAccount,
                        onClick = { createNewAccount = true },
                        label = { Text("+ New Account") }
                    )
                }

                if (!createNewAccount) {
                    ExposedDropdownMenuBox(
                        expanded = accountExpanded,
                        onExpandedChange = { accountExpanded = !accountExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedAccount?.name ?: "Select account...",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Import Into Account") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accountExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = accountExpanded,
                            onDismissRequest = { accountExpanded = false }
                        ) {
                            liquidAccounts.forEach { acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name} (${acc.type.displayName})") },
                                    onClick = {
                                        selectedAccountId = acc.id
                                        accountExpanded = false
                                    }
                                )
                            }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = newAccountName,
                        onValueChange = { newAccountName = it },
                        label = { Text("New Account Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(AccountType.MOBILE_MONEY, AccountType.BANK, AccountType.CASH).forEach { type ->
                            FilterChip(
                                selected = newAccountType == type,
                                onClick = { newAccountType = type },
                                label = { Text(type.displayName) }
                            )
                        }
                    }
                }

                // 2. Verified sweep handling (only if OWealth / sweep rows detected!)
                if (pending.detectedSweepCount > 0) {
                    val sweepLabel = pending.verifiedSweepAccountLabel ?: "Savings"
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Found ${pending.detectedSweepCount} $sweepLabel auto-sweep rows",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Choose how to handle automatic wallet ↔ $sweepLabel movements:",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = sweepMode == SweepHandlingMode.EXCLUDE_SWEEPS,
                                    onClick = { sweepMode = SweepHandlingMode.EXCLUDE_SWEEPS },
                                    label = { Text("Hide sweeps (Recommended)") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                FilterChip(
                                    selected = sweepMode == SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT,
                                    onClick = { sweepMode = SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT },
                                    label = { Text("Track in '$sweepLabel' account") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // 3. Saved profile notice if matched
                pending.matchedProfile?.let { profile ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ArgentalTheme.semanticColors.positive.copy(alpha = 0.14f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Matched saved profile '${profile.name}'",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    onReanalyzeStructure(
                                        pending.delimiterOption,
                                        pending.headerRowIndexOverride,
                                        !pending.isUsingMatchedProfile
                                    )
                                }
                            ) {
                                Text(if (pending.isUsingMatchedProfile) "Ignore" else "Apply")
                            }
                        }
                    }
                }

                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(if (showAdvanced) "Hide Format Options" else "Format & Date Options")
                }

                if (showAdvanced) {
                    ExposedDropdownMenuBox(
                        expanded = dateExpanded,
                        onExpandedChange = { dateExpanded = !dateExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedDateOption.displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("CSV Date Format") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dateExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dateExpanded,
                            onDismissRequest = { dateExpanded = false }
                        ) {
                            CsvDateFormatOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text("${opt.displayName} (${opt.example})") },
                                    onClick = {
                                        selectedDateOption = opt
                                        dateExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    ExposedDropdownMenuBox(
                        expanded = delimiterExpanded,
                        onExpandedChange = { delimiterExpanded = !delimiterExpanded }
                    ) {
                        OutlinedTextField(
                            value = pending.delimiterOption.displayName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Delimiter") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = delimiterExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = delimiterExpanded,
                            onDismissRequest = { delimiterExpanded = false }
                        ) {
                            CsvDelimiterOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text(opt.displayName) },
                                    onClick = {
                                        delimiterExpanded = false
                                        onReanalyzeStructure(opt, null, pending.isUsingMatchedProfile)
                                    }
                                )
                            }
                        }
                    }

                    if (inspection.allNonBlankRowCandidates.size > 1) {
                        val currentHeaderLabel = "Row ${inspection.selectedHeaderRowNumber}: " +
                            inspection.headers.take(4).joinToString(" | ")
                        ExposedDropdownMenuBox(
                            expanded = headerExpanded,
                            onExpandedChange = { headerExpanded = !headerExpanded }
                        ) {
                            OutlinedTextField(
                                value = currentHeaderLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Table Header Row") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = headerExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = headerExpanded,
                                onDismissRequest = { headerExpanded = false }
                            ) {
                                inspection.allNonBlankRowCandidates.forEach { cand ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                "Row ${cand.rowNumber}: ${cand.previewLine}",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        onClick = {
                                            headerExpanded = false
                                            onReanalyzeStructure(
                                                pending.delimiterOption,
                                                cand.recordIndex,
                                                pending.isUsingMatchedProfile
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canConfirm,
                onClick = {
                    onConfirm(
                        if (createNewAccount) null else selectedAccountId,
                        selectedDateOption,
                        sweepMode,
                        if (createNewAccount) newAccountName.trim() else null,
                        newAccountType
                    )
                }
            ) {
                Text("Continue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResolveOwnNameBankGroupDialog(
    stagingBatch: CsvImportStagingBatchEntity,
    group: OwnNameBankGroup,
    primaryCurrency: SupportedCurrency,
    activeAccounts: List<AccountEntity>,
    onResolve: (String, OwnNameResolutionAction) -> Unit,
    onDismiss: () -> Unit
) {
    val liquidOtherAccounts = remember(activeAccounts, stagingBatch.defaultAccountId) {
        activeAccounts.filter { !it.isArchived && it.type.isLiquidCash && it.id != stagingBatch.defaultAccountId }
    }
    var mode by remember { mutableStateOf(0) } // 0 = Keep Uncategorized, 1 = Link Existing, 2 = Create New
    var selectedExistingId by remember(liquidOtherAccounts) { mutableStateOf(liquidOtherAccounts.firstOrNull()?.id) }
    var newAccName by remember(group.institutionDisplayName) { mutableStateOf(group.institutionDisplayName) }
    var newAccType by remember { mutableStateOf(AccountType.BANK) }
    var accMenuExpanded by remember { mutableStateOf(false) }

    val totalText = remember(group.totalAmountMinorUnits, primaryCurrency) {
        MoneyFormatter.format(Money(group.totalAmountMinorUnits), primaryCurrency)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Own-Name Transfers (${group.institutionDisplayName})") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Found ${group.rowCount} transfer(s) ($totalText) matching your name (${group.ownerNameSample}).",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "If you don't track ${group.institutionDisplayName} inside Silver Finances, keep them Uncategorized. Only mark as Internal Transfer if you also track that account here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FilterChip(
                    selected = mode == 0,
                    onClick = { mode = 0 },
                    label = { Text("Keep as Uncategorized (Not tracked here)") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (liquidOtherAccounts.isNotEmpty()) {
                    FilterChip(
                        selected = mode == 1,
                        onClick = { mode = 1 },
                        label = { Text("Link to existing Silver Finances account") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                FilterChip(
                    selected = mode == 2,
                    onClick = { mode = 2 },
                    label = { Text("+ Create '${group.institutionDisplayName}' & mark Internal") },
                    modifier = Modifier.fillMaxWidth()
                )

                if (mode == 1 && liquidOtherAccounts.isNotEmpty()) {
                    val sel = liquidOtherAccounts.firstOrNull { it.id == selectedExistingId }
                    ExposedDropdownMenuBox(
                        expanded = accMenuExpanded,
                        onExpandedChange = { accMenuExpanded = !accMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = sel?.name ?: "Select account...",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Counterparty Account") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = accMenuExpanded,
                            onDismissRequest = { accMenuExpanded = false }
                        ) {
                            liquidOtherAccounts.forEach { acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name} (${acc.type.displayName})") },
                                    onClick = {
                                        selectedExistingId = acc.id
                                        accMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                } else if (mode == 2) {
                    OutlinedTextField(
                        value = newAccName,
                        onValueChange = { newAccName = it },
                        label = { Text("Account Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(AccountType.BANK, AccountType.MOBILE_MONEY).forEach { t ->
                            FilterChip(
                                selected = newAccType == t,
                                onClick = { newAccType = t },
                                label = { Text(t.displayName) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val enabled = when (mode) {
                0 -> true
                1 -> selectedExistingId != null
                2 -> newAccName.trim().isNotEmpty()
                else -> false
            }
            Button(
                enabled = enabled,
                onClick = {
                    val action = when (mode) {
                        1 -> OwnNameResolutionAction.LinkExistingAccount(selectedExistingId!!)
                        2 -> OwnNameResolutionAction.CreateAndLinkAccount(newAccName.trim(), newAccType)
                        else -> OwnNameResolutionAction.KeepUncategorized
                    }
                    onResolve(group.institutionKey, action)
                }
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategorizeCounterpartiesDialog(
    groups: List<CounterpartyGroupSummary>,
    primaryCurrency: SupportedCurrency,
    activeCategories: List<CategoryEntity>,
    onAssignCategory: (String, FlowType, String) -> Unit,
    onDismiss: () -> Unit
) {
    val catsById = remember(activeCategories) { activeCategories.associateBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categorize Frequent Contacts") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Optionally organize uncategorized contacts once — every matching row updates together.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (groups.isEmpty()) {
                    Text(
                        text = "All contacts are already categorized!",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    groups.take(30).forEach { grp ->
                        val matchingCats = remember(activeCategories, grp.flowType) {
                            activeCategories.filter { !it.isArchived && it.flowType == grp.flowType }
                        }
                        var expanded by remember(grp.normalizedKey, grp.flowType) { mutableStateOf(false) }
                        val currentCat = grp.assignedCategoryId?.let { catsById[it] }
                        val currentLabel = currentCat?.let { c ->
                            val parent = c.parentCategoryId?.let { catsById[it] }
                            if (parent != null) "${parent.name} • ${c.name}" else c.name
                        } ?: "Uncategorized"
                        val totalAmt = MoneyFormatter.format(Money(grp.totalAmountMinorUnits), primaryCurrency)

                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = grp.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${grp.rowCount}x • $totalAmt",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                ExposedDropdownMenuBox(
                                    expanded = expanded,
                                    onExpandedChange = { expanded = !expanded }
                                ) {
                                    OutlinedTextField(
                                        value = currentLabel,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("${grp.flowType.displayName} Category") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                                        modifier = Modifier
                                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                            .fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(
                                        expanded = expanded,
                                        onDismissRequest = { expanded = false }
                                    ) {
                                        matchingCats.forEach { cat ->
                                            val parent = cat.parentCategoryId?.let { catsById[it] }
                                            val label = if (parent != null) "${parent.name} • ${cat.name}" else cat.name
                                            DropdownMenuItem(
                                                text = { Text(label) },
                                                onClick = {
                                                    expanded = false
                                                    onAssignCategory(grp.normalizedKey, grp.flowType, cat.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenericCsvConfigDialog(
    state: CsvDialogState.ConfigureGenericFormatAndMappings,
    activeAccounts: List<AccountEntity>,
    onApply: (GenericBatchConfigUpdate) -> Unit,
    onDismiss: () -> Unit
) {
    val batch = state.stagingBatch
    var selectedDelimiter by remember(batch.id) { mutableStateOf(batch.delimiterOption) }
    var selectedHeaderRecordIndex by remember(batch.id) { mutableStateOf(state.currentHeaderRowIndex) }
    var selectedDateFormat by remember(batch.id) { mutableStateOf(batch.dateFormatOption) }
    var selectedNumberFormat by remember(batch.id) { mutableStateOf(batch.numberFormatOption) }
    var selectedConvention by remember(batch.id) { mutableStateOf(batch.debitCreditConvention) }
    var selectedDefaultAccountId by remember(batch.id) { mutableStateOf(batch.defaultAccountId) }

    val mappings = remember(batch.id) {
        mutableStateMapOf<CsvTargetField, Int>().apply { putAll(state.currentMappings) }
    }

    val activeHeaders = remember(selectedHeaderRecordIndex, state.candidateHeaders, state.headers) {
        state.candidateHeaders.firstOrNull { it.recordIndex == selectedHeaderRecordIndex }?.headers
            ?: state.headers
    }

    var delimiterExpanded by remember { mutableStateOf(false) }
    var dateExpanded by remember { mutableStateOf(false) }
    var numberExpanded by remember { mutableStateOf(false) }
    var conventionExpanded by remember { mutableStateOf(false) }
    var accountExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Format & Column Mapping") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ExposedDropdownMenuBox(
                    expanded = accountExpanded,
                    onExpandedChange = { accountExpanded = !accountExpanded }
                ) {
                    val accName = activeAccounts.firstOrNull { it.id == selectedDefaultAccountId }?.name ?: "None"
                    OutlinedTextField(
                        value = accName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Primary Import Account") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accountExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = accountExpanded,
                        onDismissRequest = { accountExpanded = false }
                    ) {
                        activeAccounts.filter { !it.isArchived && it.type.isLiquidCash }.forEach { acc ->
                            DropdownMenuItem(
                                text = { Text("${acc.name} (${acc.currencyCode})") },
                                onClick = {
                                    selectedDefaultAccountId = acc.id
                                    accountExpanded = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = delimiterExpanded,
                    onExpandedChange = { delimiterExpanded = !delimiterExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedDelimiter.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Delimiter") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = delimiterExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = delimiterExpanded,
                        onDismissRequest = { delimiterExpanded = false }
                    ) {
                        CsvDelimiterOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.displayName) },
                                onClick = {
                                    selectedDelimiter = opt
                                    delimiterExpanded = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = dateExpanded,
                    onExpandedChange = { dateExpanded = !dateExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedDateFormat.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Date Format") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dateExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = dateExpanded,
                        onDismissRequest = { dateExpanded = false }
                    ) {
                        CsvDateFormatOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text("${opt.displayName} (${opt.example})") },
                                onClick = {
                                    selectedDateFormat = opt
                                    dateExpanded = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = numberExpanded,
                    onExpandedChange = { numberExpanded = !numberExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedNumberFormat.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Number Format") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = numberExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = numberExpanded,
                        onDismissRequest = { numberExpanded = false }
                    ) {
                        CsvNumberFormatOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text("${opt.displayName} (${opt.example})") },
                                onClick = {
                                    selectedNumberFormat = opt
                                    numberExpanded = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = conventionExpanded,
                    onExpandedChange = { conventionExpanded = !conventionExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedConvention.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Debit / Credit Convention") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = conventionExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = conventionExpanded,
                        onDismissRequest = { conventionExpanded = false }
                    ) {
                        CsvDebitCreditConvention.entries.forEach { conv ->
                            DropdownMenuItem(
                                text = { Text(conv.displayName) },
                                onClick = {
                                    selectedConvention = conv
                                    conventionExpanded = false
                                }
                            )
                        }
                    }
                }

                HorizontalDivider()
                Text("Column Mappings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                CsvTargetField.entries.forEach { field ->
                    var fieldMenuExpanded by remember(field) { mutableStateOf(false) }
                    val mappedIdx = mappings[field]
                    val mappedLabel = mappedIdx?.let { idx ->
                        activeHeaders.getOrNull(idx)?.let { "${idx + 1}: $it" }
                    } ?: "Not mapped"

                    ExposedDropdownMenuBox(
                        expanded = fieldMenuExpanded,
                        onExpandedChange = { fieldMenuExpanded = !fieldMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = mappedLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(field.displayName) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fieldMenuExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = fieldMenuExpanded,
                            onDismissRequest = { fieldMenuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Not mapped") },
                                onClick = {
                                    mappings.remove(field)
                                    fieldMenuExpanded = false
                                }
                            )
                            activeHeaders.forEachIndexed { colIdx, hdr ->
                                DropdownMenuItem(
                                    text = { Text("${colIdx + 1}: $hdr") },
                                    onClick = {
                                        mappings[field] = colIdx
                                        fieldMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(
                        GenericBatchConfigUpdate(
                            delimiterOption = selectedDelimiter,
                            headerRowIndexOverride = selectedHeaderRecordIndex,
                            dateFormatOption = selectedDateFormat,
                            numberFormatOption = selectedNumberFormat,
                            debitCreditConvention = selectedConvention,
                            defaultAccountId = selectedDefaultAccountId,
                            columnMappings = mappings.toMap()
                        )
                    )
                }
            ) {
                Text("Apply & Re-Parse")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun SaveMappingProfileDialog(
    stagingBatch: CsvImportStagingBatchEntity,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(stagingBatch.id) {
        mutableStateOf(stagingBatch.fileName.substringBeforeLast('.').take(32).ifBlank { "My Bank CSV" })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Mapping Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Remember this column mapping & date format for future CSVs with identical headers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) {
                Text("Save Profile")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ManageSavedProfilesDialog(
    state: CsvDialogState.ManageSavedProfiles,
    onApplyProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val matchingIds = remember(state.matchingProfiles) { state.matchingProfiles.map { it.id }.toSet() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved CSV Profiles") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.allProfiles.isEmpty()) {
                    Text(
                        text = "No saved profiles yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.allProfiles.forEach { profile ->
                        val isMatch = profile.id in matchingIds
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (isMatch) ArgentalTheme.semanticColors.positive.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Bookmark, null, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = profile.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onDeleteProfile(profile.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, "Delete profile")
                                    }
                                }
                                Text(
                                    text = "${profile.dateFormatOption.displayName} • ${profile.debitCreditConvention.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (state.stagingBatch != null && isMatch) {
                                    OutlinedButton(onClick = { onApplyProfile(profile.id) }) {
                                        Text("Apply Profile")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
