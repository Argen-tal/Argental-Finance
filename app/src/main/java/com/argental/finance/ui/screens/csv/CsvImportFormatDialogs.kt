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
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenericFormatAndMappingDialog(
    stagingBatch: CsvImportStagingBatchEntity,
    headers: List<String>,
    initialMappings: Map<CsvTargetField, Int>,
    confidenceScores: Map<CsvTargetField, Int>,
    activeAccounts: List<AccountEntity>,
    matchingProfiles: List<CsvMappingProfileEntity>,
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

    val mappingsState = remember(stagingBatch.id, initialMappings) {
        mutableStateMapOf<CsvTargetField, Int>().apply { putAll(initialMappings) }
    }

    var dateExpanded by remember { mutableStateOf(false) }
    var numberExpanded by remember { mutableStateOf(false) }
    var conventionExpanded by remember { mutableStateOf(false) }
    var defaultAccExpanded by remember { mutableStateOf(false) }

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
                        activeAccounts.firstOrNull { it.id == id }?.name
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
                    onApplyConfiguration(
                        GenericBatchConfigUpdate(
                            delimiterOption = delimiterOption,
                            dateFormatOption = dateFormatOption,
                            numberFormatOption = numberFormatOption,
                            debitCreditConvention = debitCreditConvention,
                            defaultAccountId = defaultAccountId,
                            columnMappings = mappingsState.toMap()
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
                    color = confidenceColor,
                    fontWeight = FontWeight.SemiBold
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
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                singleLine = true,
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
                headers.forEachIndexed { idx, headerName ->
                    DropdownMenuItem(
                        text = { Text("Col ${idx + 1}: ${headerName.ifBlank { "(Blank Header)" }}") },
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
    val defaultName = remember(stagingBatch.id) {
        stagingBatch.matchedProfileName?.takeIf { it.isNotBlank() }
            ?: stagingBatch.fileName.substringBeforeLast('.').ifBlank { "Bank CSV Profile" }
    }
    var name by remember(stagingBatch.id) { mutableStateOf(defaultName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Mapping Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                Text(
                    text = "Saves header fingerprint, delimiter, date/number format, debit/credit convention, default account, and column mappings. Future matching files will still be revalidated against your live ledger.",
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
