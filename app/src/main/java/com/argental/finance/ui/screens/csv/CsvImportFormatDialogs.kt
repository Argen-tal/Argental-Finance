package com.argental.finance.ui.screens.csv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.WarningAmber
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
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvMappingProfileEntity
import com.argental.finance.data.repository.GenericBatchConfigUpdate
import com.argental.finance.data.repository.PendingGenericCsvImport
import com.argental.finance.domain.csv.HeaderCandidateInfo
import com.argental.finance.domain.csv.HeaderDetectionConfidence
import com.argental.finance.domain.csv.StatementMetadataSummary
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreStagingGenericAccountDialog(
    pending: PendingGenericCsvImport,
    activeAccounts: List<AccountEntity>,
    isBusy: Boolean,
    onReanalyze: (CsvDelimiterOption, Int?) -> Unit,
    onConfirmStage: (selectedAccountId: String?, selectedDateFormatOption: CsvDateFormatOption?) -> Unit,
    onDismiss: () -> Unit
) {
    var manuallySelectedAccountId by remember(pending.fileName, pending.sourceUriString) {
        mutableStateOf<String?>(null)
    }
    val effectiveAccountId = manuallySelectedAccountId
        ?.takeIf { id -> activeAccounts.any { it.id == id } }
        ?: pending.recommendedAccountId
            ?.takeIf { id -> activeAccounts.any { it.id == id } }

    var selectedDateFormatOption by remember(
        pending.selectedHeaderRecordIndex,
        pending.resolvedDelimiter,
        pending.suggestedDateFormatOption
    ) {
        mutableStateOf(pending.suggestedDateFormatOption)
    }

    var accountExpanded by remember { mutableStateOf(false) }
    var headerExpanded by remember { mutableStateOf(false) }
    var dateExpanded by remember { mutableStateOf(false) }

    val selectedAccount = effectiveAccountId?.let { id -> activeAccounts.firstOrNull { it.id == id } }
    val metadataEntries = remember(pending.statementMetadata) { pending.statementMetadata.displayEntries() }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("Import Setup & Account Selection") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                Text(
                    text = pending.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = buildString {
                        append("Header row #${pending.selectedHeaderRowNumber}")
                        append(" • ${pending.dataRowCount} transaction row(s)")
                        if (pending.skippedLeadingRowCount > 0) {
                            append(" • ${pending.skippedLeadingRowCount} leading metadata row(s) skipped")
                        }
                        if (pending.skippedTrailingSummaryRowCount > 0) {
                            append(" • ${pending.skippedTrailingSummaryRowCount} summary/footer row(s) excluded")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (pending.matchedProfile != null) {
                    Text(
                        text = "Matched saved profile: ${pending.matchedProfile.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (metadataEntries.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(ArgentalSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Detected Statement Metadata (Preview Only)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            metadataEntries.forEach { (label, value) ->
                                Text(
                                    text = "$label: $value",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (pending.requiresHeaderConfirmation) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = ArgentalTheme.semanticColors.caution.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(ArgentalSpacing.sm),
                            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = ArgentalTheme.semanticColors.caution,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (pending.headerDetectionConfidence == HeaderDetectionConfidence.AMBIGUOUS_MULTIPLE_TABLES) {
                                        "Confirm Transaction Table Header"
                                    } else {
                                        "Uncertain Header Row Detected"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ArgentalTheme.semanticColors.caution
                                )
                                Text(
                                    text = pending.headerConfirmationReason
                                        ?: "Verify the detected header row and delimiter below before staging.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                if (pending.candidateHeaders.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = headerExpanded,
                        onExpandedChange = { if (!isBusy) headerExpanded = !headerExpanded }
                    ) {
                        val currentCandidate = pending.candidateHeaders.firstOrNull {
                            it.recordIndex == pending.selectedHeaderRecordIndex
                        }
                        val headerDisplay = currentCandidate?.let {
                            "Row ${it.rowNumber} (Score ${it.score}) — ${it.previewSummary}"
                        } ?: "Row ${pending.selectedHeaderRowNumber}: ${pending.headers.joinToString(", ")}"

                        OutlinedTextField(
                            value = headerDisplay,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Transaction Table Header Row") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = headerExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = headerExpanded,
                            onDismissRequest = { headerExpanded = false }
                        ) {
                            pending.candidateHeaders.forEach { candidate ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = "Row ${candidate.rowNumber} (Score ${candidate.score})",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = candidate.previewSummary,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    },
                                    onClick = {
                                        headerExpanded = false
                                        if (candidate.recordIndex != pending.selectedHeaderRecordIndex) {
                                            onReanalyze(pending.delimiterOption, candidate.recordIndex)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Delimiter",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    CsvDelimiterOption.entries.forEach { opt ->
                        FilterChip(
                            selected = pending.delimiterOption == opt,
                            enabled = !isBusy,
                            onClick = {
                                if (pending.delimiterOption != opt) {
                                    onReanalyze(opt, null)
                                }
                            },
                            label = { Text(opt.displayName) }
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Detected columns: ${pending.headers.joinToString(" | ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (pending.secondaryColumns.isNotEmpty()) {
                        val secNames = pending.secondaryColumns.entries.joinToString(", ") { (role, idx) ->
                            val colTitle = pending.headers.getOrNull(idx).orEmpty()
                            if (colTitle.isNotBlank()) "${role.displayName} ($colTitle)" else role.displayName
                        }
                        Text(
                            text = "Preserved secondary info: $secNames",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Select Import Account *",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Identify the account for this statement before staging so validation applies immediately.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (activeAccounts.isEmpty()) {
                    Text(
                        text = "No active accounts found. Create an active account first or cancel import.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArgentalTheme.semanticColors.negative
                    )
                } else {
                    ExposedDropdownMenuBox(
                        expanded = accountExpanded,
                        onExpandedChange = { if (!isBusy) accountExpanded = !accountExpanded }
                    ) {
                        val accDisplay = selectedAccount?.let {
                            "${it.name} (${it.currencyCode})"
                        } ?: "Select an Active Account"
                        OutlinedTextField(
                            value = accDisplay,
                            onValueChange = {},
                            readOnly = true,
                            isError = selectedAccount == null,
                            label = { Text("Target / Source Account *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accountExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = accountExpanded,
                            onDismissRequest = { accountExpanded = false }
                        ) {
                            activeAccounts.forEach { acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name} (${acc.currencyCode}) • ${acc.type.displayName}") },
                                    onClick = {
                                        manuallySelectedAccountId = acc.id
                                        accountExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (selectedAccount != null) {
                    Text(
                        text = "Selected: ${selectedAccount.name} • Currency: ${selectedAccount.currencyCode}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ArgentalTheme.semanticColors.positive
                    )

                    val metaCurrency = pending.statementMetadata.currencyCode
                    if (!metaCurrency.isNullOrBlank() &&
                        !metaCurrency.equals(selectedAccount.currencyCode, ignoreCase = true)
                    ) {
                        Text(
                            text = "Currency mismatch: statement metadata indicates $metaCurrency, while '${selectedAccount.name}' uses ${selectedAccount.currencyCode}. Review carefully.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArgentalTheme.semanticColors.caution
                        )
                    }
                }

                if (pending.hasExplicitSourceAccountColumn) {
                    Text(
                        text = "Note: This CSV also has a mapped Account column. Explicit CSV account values will be preserved and conflicts flagged for review.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (pending.dateDetection.isAmbiguous) {
                    HorizontalDivider()
                    Text(
                        text = "Ambiguous Date Format (DD/MM vs MM/DD)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ArgentalTheme.semanticColors.caution
                    )
                    ExposedDropdownMenuBox(
                        expanded = dateExpanded,
                        onExpandedChange = { if (!isBusy) dateExpanded = !dateExpanded }
                    ) {
                        OutlinedTextField(
                            value = "${selectedDateFormatOption.displayName} (${selectedDateFormatOption.example})",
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
                                        selectedDateFormatOption = opt
                                        dateExpanded = false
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
                    onConfirmStage(
                        effectiveAccountId,
                        if (pending.dateDetection.isAmbiguous) selectedDateFormatOption else null
                    )
                },
                enabled = !isBusy && effectiveAccountId != null && pending.dataRowCount > 0
            ) {
                Text("Stage ${pending.dataRowCount} Row(s)")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy
            ) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenericFormatAndMappingDialog(
    stagingBatch: CsvImportStagingBatchEntity,
    headers: List<String>,
    initialMappings: Map<CsvTargetField, Int>,
    confidenceScores: Map<CsvTargetField, Int>,
    activeAccounts: List<AccountEntity>,
    matchingProfiles: List<CsvMappingProfileEntity>,
    candidateHeaders: List<HeaderCandidateInfo> = emptyList(),
    currentHeaderRowIndex: Int? = null,
    statementMetadata: StatementMetadataSummary = StatementMetadataSummary(),
    onApplyProfile: (String) -> Unit,
    onDismiss: () -> Unit,
    onApplyConfiguration: (GenericBatchConfigUpdate) -> Unit
) {
    var delimiterOption by remember(stagingBatch.id) { mutableStateOf(stagingBatch.delimiterOption) }
    var dateFormatOption by remember(stagingBatch.id) { mutableStateOf(stagingBatch.dateFormatOption) }
    var numberFormatOption by remember(stagingBatch.id) { mutableStateOf(stagingBatch.numberFormatOption) }
    var debitCreditConvention by remember(stagingBatch.id) {
        mutableStateOf(stagingBatch.debitCreditConvention)
    }
    var defaultAccountId by remember(stagingBatch.id) { mutableStateOf(stagingBatch.defaultAccountId) }
    var selectedHeaderRowIndex by remember(stagingBatch.id, currentHeaderRowIndex) {
        mutableStateOf(currentHeaderRowIndex)
    }

    val mappingsState = remember(stagingBatch.id, initialMappings) {
        mutableStateMapOf<CsvTargetField, Int>().apply { putAll(initialMappings) }
    }

    var headerRowExpanded by remember { mutableStateOf(false) }
    var dateExpanded by remember { mutableStateOf(false) }
    var numberExpanded by remember { mutableStateOf(false) }
    var conventionExpanded by remember { mutableStateOf(false) }
    var defaultAccExpanded by remember { mutableStateOf(false) }

    val metadataEntries = remember(statementMetadata) { statementMetadata.displayEntries() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Format & Column Mapping") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                if (matchingProfiles.isNotEmpty()) {
                    Text(
                        text = "Quick-Load Matching Saved Profile",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        matchingProfiles.forEach { profile ->
                            FilterChip(
                                selected = stagingBatch.matchedProfileId == profile.id,
                                onClick = { onApplyProfile(profile.id) },
                                label = { Text(profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                    HorizontalDivider()
                }

                if (metadataEntries.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(ArgentalSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Statement Metadata",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            metadataEntries.forEach { (label, value) ->
                                Text(
                                    text = "$label: $value",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (candidateHeaders.size > 1) {
                    ExposedDropdownMenuBox(
                        expanded = headerRowExpanded,
                        onExpandedChange = { headerRowExpanded = !headerRowExpanded }
                    ) {
                        val currentCandidate = candidateHeaders.firstOrNull { it.recordIndex == selectedHeaderRowIndex }
                        val headerDisplay = currentCandidate?.let {
                            "Row ${it.rowNumber} (Score ${it.score}) — ${it.previewSummary}"
                        } ?: "Auto-detected Header Row"
                        OutlinedTextField(
                            value = headerDisplay,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Transaction Table Header Row") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = headerRowExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = headerRowExpanded,
                            onDismissRequest = { headerRowExpanded = false }
                        ) {
                            candidateHeaders.forEach { candidate ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Row ${candidate.rowNumber} — ${candidate.previewSummary}",
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    onClick = {
                                        selectedHeaderRowIndex = candidate.recordIndex
                                        headerRowExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Delimiter",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    CsvDelimiterOption.entries.forEach { opt ->
                        FilterChip(
                            selected = delimiterOption == opt,
                            onClick = { delimiterOption = opt },
                            label = { Text(opt.displayName) }
                        )
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = dateExpanded,
                    onExpandedChange = { dateExpanded = !dateExpanded }
                ) {
                    OutlinedTextField(
                        value = "${dateFormatOption.displayName} (${dateFormatOption.example})",
                        onValueChange = {},
                        readOnly = true,
                        label = {
                            val resolvedHint = stagingBatch.resolvedDateFormatName?.let { name ->
                                enumValues<CsvDateFormatOption>().firstOrNull { it.name == name }?.displayName
                            }
                            val suffix = if (dateFormatOption == CsvDateFormatOption.AUTO && resolvedHint != null) {
                                " — Detected: $resolvedHint"
                            } else {
                                ""
                            }
                            Text("Date Format$suffix")
                        },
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
                                    dateFormatOption = opt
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
                        value = numberFormatOption.displayName,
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
                                text = { Text("${opt.displayName} — e.g. ${opt.example}") },
                                onClick = {
                                    numberFormatOption = opt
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
                        value = debitCreditConvention.displayName,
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
                                    debitCreditConvention = conv
                                    conventionExpanded = false
                                }
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = defaultAccExpanded,
                    onExpandedChange = { defaultAccExpanded = !defaultAccExpanded }
                ) {
                    val accName = defaultAccountId?.let { id ->
                        activeAccounts.firstOrNull { it.id == id }?.let { "${it.name} (${it.currencyCode})" }
                    } ?: "None (Use CSV account column or map rows manually)"
                    OutlinedTextField(
                        value = accName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Default Account Fallback") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = defaultAccExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = defaultAccExpanded,
                        onDismissRequest = { defaultAccExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("None") },
                            onClick = {
                                defaultAccountId = null
                                defaultAccExpanded = false
                            }
                        )
                        activeAccounts.forEach { acc ->
                            DropdownMenuItem(
                                text = { Text("${acc.name} (${acc.currencyCode})") },
                                onClick = {
                                    defaultAccountId = acc.id
                                    defaultAccExpanded = false
                                }
                            )
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Column Mappings (with Auto-Detection Confidence)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Unmapped & secondary columns (value date, running balance, channel) remain preserved in raw staging data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                CsvTargetField.entries.forEach { field ->
                    val currentIndex = mappingsState[field]
                    val confidence = if (currentIndex != null && currentIndex == initialMappings[field]) {
                        confidenceScores[field]
                    } else if (currentIndex != null) {
                        100
                    } else {
                        null
                    }
                    val isRequired = when (field) {
                        CsvTargetField.DATE -> true
                        CsvTargetField.AMOUNT -> debitCreditConvention != CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS
                        CsvTargetField.DEBIT, CsvTargetField.CREDIT ->
                            debitCreditConvention == CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS
                        CsvTargetField.FLOW_TYPE ->
                            debitCreditConvention == CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN
                        else -> false
                    }

                    ColumnMappingSelectorRow(
                        targetField = field,
                        isRequired = isRequired,
                        headers = headers,
                        selectedColumnIndex = currentIndex,
                        confidenceScore = confidence,
                        onSelectColumn = { newIdx ->
                            if (newIdx == null) {
                                mappingsState.remove(field)
                            } else {
                                // Keep 1-to-1 assignment by clearing any previous field using this column
                                val conflict = mappingsState.entries.firstOrNull {
                                    it.key != field && it.value == newIdx
                                }?.key
                                if (conflict != null) {
                                    mappingsState.remove(conflict)
                                }
                                mappingsState[field] = newIdx
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val headerOverride = if (
                        selectedHeaderRowIndex != null &&
                        selectedHeaderRowIndex != currentHeaderRowIndex
                    ) {
                        selectedHeaderRowIndex
                    } else {
                        null
                    }
                    onApplyConfiguration(
                        GenericBatchConfigUpdate(
                            delimiterOption = delimiterOption,
                            dateFormatOption = dateFormatOption,
                            numberFormatOption = numberFormatOption,
                            debitCreditConvention = debitCreditConvention,
                            defaultAccountId = defaultAccountId,
                            columnMappings = mappingsState.toMap(),
                            headerRowIndexOverride = headerOverride
                        )
                    )
                }
            ) {
                Text("Apply & Revalidate")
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
private fun ColumnMappingSelectorRow(
    targetField: CsvTargetField,
    isRequired: Boolean,
    headers: List<String>,
    selectedColumnIndex: Int?,
    confidenceScore: Int?,
    onSelectColumn: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val confidenceLabel = when {
        selectedColumnIndex == null -> null
        confidenceScore == 100 -> "Manual / Profile"
        confidenceScore != null && confidenceScore >= 85 -> "Auto ${confidenceScore}% (High)"
        confidenceScore != null -> "Auto ${confidenceScore}% (Med)"
        else -> null
    }
    val confidenceColor = when {
        confidenceScore == null -> MaterialTheme.colorScheme.onSurfaceVariant
        confidenceScore == 100 -> MaterialTheme.colorScheme.primary
        confidenceScore >= 85 -> ArgentalTheme.semanticColors.positive
        else -> ArgentalTheme.semanticColors.caution
    }

    val selectedHeaderLabel = selectedColumnIndex?.let { idx ->
        val name = headers.getOrNull(idx)?.ifBlank { "(Blank Header)" } ?: "Col ${idx + 1}"
        "Col ${idx + 1}: $name"
    } ?: "Not Mapped"

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isRequired) "${targetField.displayName} *" else targetField.displayName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isRequired) FontWeight.SemiBold else FontWeight.Medium
            )
            if (confidenceLabel != null) {
                Text(
                    text = confidenceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = confidenceColor
                )
            }
        }

        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = !expanded }
        ) {
            OutlinedTextField(
                value = selectedHeaderLabel,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Not Mapped") },
                    onClick = {
                        onSelectColumn(null)
                        expanded = false
                    }
                )
                headers.forEachIndexed { idx, header ->
                    val label = "Col ${idx + 1}: ${header.ifBlank { "(Blank Header)" }}"
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            onSelectColumn(idx)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SaveMappingProfileDialog(
    stagingBatch: CsvImportStagingBatchEntity,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember(stagingBatch.id) {
        val suggested = stagingBatch.fileName.substringBeforeLast('.').ifBlank { "Bank Import Profile" }
        mutableStateOf(suggested)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Column Mapping Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                Text(
                    text = "Saves this CSV header fingerprint, delimiter, regional format, default account, and column mappings. Future matching files will still be revalidated against your live ledger.",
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
            Button(
                onClick = { onSave(name.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text("Save Profile")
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
fun ManageMappingProfilesDialog(
    stagingBatch: CsvImportStagingBatchEntity?,
    matchingProfiles: List<CsvMappingProfileEntity>,
    allProfiles: List<CsvMappingProfileEntity>,
    onApplyProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Saved CSV Mapping Profiles") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                if (allProfiles.isEmpty()) {
                    Text(
                        text = "No saved mapping profiles yet. Stage a Generic External CSV and tap 'Save Profile' to reuse its format & column mappings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val matchingIds = matchingProfiles.map { it.id }.toSet()
                    allProfiles.forEach { profile ->
                        val isFingerprintMatch = profile.id in matchingIds
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(ArgentalSpacing.sm),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Bookmark,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = if (isFingerprintMatch) {
                                                ArgentalTheme.semanticColors.positive
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                        )
                                        Text(
                                            text = profile.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteProfile(profile.id) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete Profile",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (isFingerprintMatch) {
                                    Text(
                                        text = "Matches current CSV header fingerprint",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ArgentalTheme.semanticColors.positive
                                    )
                                }
                                Text(
                                    text = profile.headerPreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${profile.delimiterOption.displayName} • ${profile.dateFormatOption.displayName} • ${profile.debitCreditConvention.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (stagingBatch != null && stagingBatch.headerFingerprint.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    OutlinedButton(
                                        onClick = { onApplyProfile(profile.id) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (isFingerprintMatch) "Apply & Revalidate" else "Force Apply & Revalidate")
                                    }
                                }
                            }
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
