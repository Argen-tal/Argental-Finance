package com.argental.finance.ui.screens.csv

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.data.local.entity.ImportBatchEntity
import com.argental.finance.data.repository.StagingRowEditPatch
import com.argental.finance.domain.csv.StatementMetadataSummary
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportBatchStatus
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.screens.quickadd.MinorUnitKeypadInput
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val TIMESTAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm")
private val SHORT_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy")

@Composable
fun CsvImportExportScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CsvImportExportViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPreferredFormat by remember { mutableStateOf<ImportSourceFormat?>(null) }

    val openCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val preferred = pendingPreferredFormat
        pendingPreferredFormat = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val (fileName, text) = withContext(Dispatchers.IO) {
                    readUtf8FileFromUri(context, uri)
                }
                viewModel.stageImportedCsv(
                    fileName = fileName,
                    csvText = text,
                    sourceUriString = uri.toString(),
                    preferredFormat = preferred
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                viewModel.reportExternalFeedback(t.message ?: "Unable to read selected CSV file.")
            }
        }
    }

    val createCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val exportResult = viewModel.generateNativeCsvExport()
                withContext(Dispatchers.IO) {
                    writeUtf8FileToUri(context, uri, exportResult.csvContent)
                }
                viewModel.reportExternalFeedback(
                    "Exported ${exportResult.exportedCount} transaction(s) in Silver Finances CSV (v1) format."
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                viewModel.reportExternalFeedback(t.message ?: "Failed to write CSV export file.")
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md)
    ) {
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        CsvHeader(onNavigateBack = onNavigateBack)
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

        TabRow(selectedTabIndex = uiState.selectedTab.ordinal) {
            CsvTransferTab.entries.forEach { tab ->
                Tab(
                    selected = uiState.selectedTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = {
                        val badge = when (tab) {
                            CsvTransferTab.IMPORT -> uiState.activeStagingBatches.size.takeIf { it > 0 }
                            CsvTransferTab.EXPORT -> null
                            CsvTransferTab.BATCHES -> uiState.importBatches.size.takeIf { it > 0 }
                        }
                        Text(
                            text = if (badge != null) "${tab.label} ($badge)" else tab.label,
                            maxLines = 1
                        )
                    }
                )
            }
        }

        if (uiState.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (uiState.feedbackMessage != null) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            CsvFeedbackBanner(
                message = uiState.feedbackMessage!!,
                onDismiss = viewModel::dismissFeedback
            )
        }

        if (uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            when (uiState.selectedTab) {
                CsvTransferTab.IMPORT -> ImportTabContent(
                    uiState = uiState,
                    onSelectAutoCsvFile = {
                        pendingPreferredFormat = null
                        openCsvLauncher.launch(arrayOf("*/*"))
                    },
                    onSelectGenericCsvFile = {
                        pendingPreferredFormat = ImportSourceFormat.GENERIC_CSV
                        openCsvLauncher.launch(arrayOf("*/*"))
                    },
                    onOpenProfilesManager = viewModel::openProfilesManagerDialog,
                    onConfigureFormat = viewModel::openConfigureFormatDialog,
                    onSaveProfile = viewModel::openSaveProfileDialog,
                    onBulkResolve = viewModel::openBulkResolveDialog,
                    onSelectStagingBatch = viewModel::selectStagingBatch,
                    onSelectFilter = viewModel::selectStagingRowFilter,
                    onRevalidate = viewModel::revalidateCurrentBatch,
                    onAcknowledgeAll = viewModel::acknowledgeAllEligibleWarnings,
                    onEditRow = viewModel::openEditRowDialog,
                    onToggleAcknowledge = viewModel::toggleWarningAcknowledged,
                    onToggleIncluded = viewModel::setRowIncluded,
                    onRequestCommit = viewModel::requestCommitCurrentBatch,
                    onRequestDiscard = viewModel::requestDiscardCurrentBatch
                )

                CsvTransferTab.EXPORT -> ExportTabContent(
                    uiState = uiState,
                    onToggleDateRange = viewModel::setExportUseDateRange,
                    onSelectStartEpochDay = viewModel::setExportStartEpochDay,
                    onSelectEndEpochDay = viewModel::setExportEndEpochDay,
                    onSelectAccount = viewModel::setExportAccountFilter,
                    onSelectFlowType = viewModel::setExportFlowFilter,
                    onExportClick = {
                        createCsvLauncher.launch(viewModel.suggestedExportFileName())
                    }
                )

                CsvTransferTab.BATCHES -> BatchesTabContent(
                    batches = uiState.importBatches,
                    onRequestUndo = viewModel::requestUndoBatch
                )
            }
        }
    }

    when (val dialog = uiState.dialogState) {
        CsvDialogState.None -> Unit

        is CsvDialogState.ConfirmGenericPreStaging -> PreStagingGenericAccountDialog(
            pending = dialog.pending,
            activeAccounts = uiState.activeAccounts,
            activeCategories = uiState.activeCategories,
            isBusy = uiState.isBusy,
            onReanalyze = viewModel::reanalyzePendingPreStaging,
            onConfirmStage = viewModel::confirmPendingGenericPreStaging,
            onDismiss = viewModel::dismissDialog
        )

        is CsvDialogState.BulkResolveStaging -> BulkStagingResolutionDialog(
            stagingBatch = dialog.stagingBatch,
            summary = dialog.summary,
            rows = dialog.rows,
            columnMappings = dialog.columnMappings,
            headers = dialog.headers,
            activeAccounts = uiState.activeAccounts,
            activeCategories = uiState.activeCategories,
            onDismiss = viewModel::dismissDialog,
            onApply = viewModel::applyBulkResolution
        )

        is CsvDialogState.EditRow -> {
            val rowAccountCurrency = dialog.row.resolvedSourceAccountId
                ?.let { id -> uiState.allAccounts.firstOrNull { it.id == id }?.currencyCode }
                ?.let { SupportedCurrency.fromCodeOrDefault(it) }
                ?: dialog.row.rawCurrencyCode
                    ?.takeIf { it.isNotBlank() }
                    ?.let { SupportedCurrency.fromCodeOrDefault(it) }
                ?: uiState.primaryCurrency

            EditStagingRowDialog(
                row = dialog.row,
                currency = rowAccountCurrency,
                todayEpochDay = uiState.todayEpochDay,
                activeAccounts = uiState.activeAccounts,
                allCategories = uiState.allCategories,
                onDismiss = viewModel::dismissDialog,
                onSave = { patch -> viewModel.saveRowEdit(dialog.row.id, patch) }
            )
        }

        is CsvDialogState.ConfigureGenericFormatAndMappings -> GenericFormatAndMappingDialog(
            stagingBatch = dialog.stagingBatch,
            headers = dialog.headers,
            initialMappings = dialog.currentMappings,
            confidenceScores = dialog.confidenceScores,
            activeAccounts = uiState.activeAccounts,
            matchingProfiles = uiState.matchingProfilesForSelectedBatch,
            candidateHeaders = dialog.candidateHeaders,
            currentHeaderRowIndex = dialog.currentHeaderRowIndex,
            statementMetadata = dialog.statementMetadata,
            onApplyProfile = viewModel::applySavedProfile,
            onDismiss = viewModel::dismissDialog,
            onApplyConfiguration = viewModel::applyGenericConfiguration
        )

        is CsvDialogState.SaveMappingProfile -> SaveMappingProfileDialog(
            stagingBatch = dialog.stagingBatch,
            onDismiss = viewModel::dismissDialog,
            onSave = viewModel::saveMappingProfile
        )

        is CsvDialogState.ManageSavedProfiles -> ManageMappingProfilesDialog(
            stagingBatch = dialog.stagingBatch,
            matchingProfiles = dialog.matchingProfiles,
            allProfiles = dialog.allProfiles,
            onApplyProfile = viewModel::applySavedProfile,
            onDeleteProfile = viewModel::deleteSavedProfile,
            onDismiss = viewModel::dismissDialog
        )

        is CsvDialogState.ConfirmCommit -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            title = { Text("Approve & Commit Import?") },
            text = {
                val readyCount = dialog.summary.readyNewOkCount + dialog.summary.warningAcknowledgedCount
                Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
                    Text(
                        text = "File: ${dialog.stagingBatch.fileName}",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "$readyCount new transaction(s) will be posted atomically through the accounting engine, updating ledger entries and account balances."
                    )
                    if (dialog.summary.warningAcknowledgedCount > 0) {
                        Text(
                            text = "• Includes ${dialog.summary.warningAcknowledgedCount} acknowledged warning row(s).",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (dialog.summary.alreadyImportedCount > 0) {
                        Text(
                            text = "• ${dialog.summary.alreadyImportedCount} already-imported row(s) will be skipped without duplicates.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (dialog.summary.excludedCount > 0) {
                        Text(
                            text = "• ${dialog.summary.excludedCount} excluded row(s) will not be committed.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = viewModel::confirmCommit) {
                    Text("Approve & Commit")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDialog) {
                    Text("Cancel")
                }
            }
        )

        is CsvDialogState.ConfirmDiscard -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            title = { Text("Discard Staging Import?") },
            text = {
                Text(
                    "Discard '${dialog.stagingBatch.fileName}' from staging? No ledger transactions or account balances were modified."
                )
            },
            confirmButton = {
                Button(onClick = viewModel::confirmDiscard) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDialog) {
                    Text("Keep in Staging")
                }
            }
        )

        is CsvDialogState.ConfirmUndo -> {
            val batch = dialog.evaluation.batch
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                title = { Text("Undo Import Batch?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
                        Text(dialog.evaluation.summaryMessage)
                        if (batch != null) {
                            Text(
                                text = "All ${batch.committedRowCount} committed transaction(s) and their ledger entries will be removed atomically, and affected account balances will be restored.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = viewModel::confirmUndoBatch) {
                        Text("Undo Atomically")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text("Cancel")
                    }
                }
            )
        }

        is CsvDialogState.UndoBlocked -> AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            title = { Text("Undo Blocked") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                ) {
                    Text(
                        text = "${dialog.batchFileName}: ${dialog.summaryMessage}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArgentalTheme.semanticColors.negative
                    )
                    HorizontalDivider()
                    dialog.blockingRecords.forEach { block ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${block.recordType} (${block.recordId})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = block.summary,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = block.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissDialog) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun CsvHeader(onNavigateBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onNavigateBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back"
            )
        }
        Column {
            Text(
                text = "CSV Import & Export",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Native v1 & Generic External CSV",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CsvFeedbackBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                color = MaterialTheme.colorScheme.onSecondaryContainer,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImportTabContent(
    uiState: CsvImportExportUiState,
    onSelectAutoCsvFile: () -> Unit,
    onSelectGenericCsvFile: () -> Unit,
    onOpenProfilesManager: () -> Unit,
    onConfigureFormat: () -> Unit,
    onSaveProfile: () -> Unit,
    onBulkResolve: () -> Unit,
    onSelectStagingBatch: (String) -> Unit,
    onSelectFilter: (StagingRowFilter) -> Unit,
    onRevalidate: () -> Unit,
    onAcknowledgeAll: () -> Unit,
    onEditRow: (CsvImportStagingRowEntity) -> Unit,
    onToggleAcknowledge: (String, Boolean) -> Unit,
    onToggleIncluded: (String, Boolean) -> Unit,
    onRequestCommit: () -> Unit,
    onRequestDiscard: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "import_picker") {
            SectionCard(title = "Stage CSV for Review") {
                Text(
                    text = "Select any Silver Finances (v1) or external bank/expense CSV. Imports are parsed into persistent staging and validated before touching your ledger.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                Button(
                    onClick = onSelectAutoCsvFile,
                    enabled = !uiState.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                    Text("Select CSV File (Auto-Detect)")
                }
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    OutlinedButton(
                        onClick = onSelectGenericCsvFile,
                        enabled = !uiState.isBusy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Text("Import as Generic CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenProfilesManager,
                        enabled = !uiState.isBusy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Bookmarks,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(4.dp))
                        Text(
                            text = "Profiles (${uiState.mappingProfiles.size})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (uiState.activeStagingBatches.size > 1) {
            item(key = "staging_switcher") {
                SectionCard(title = "Unfinished Staging Imports") {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        uiState.activeStagingBatches.forEach { batch ->
                            FilterChip(
                                selected = batch.id == uiState.selectedStagingBatch?.id,
                                onClick = { onSelectStagingBatch(batch.id) },
                                label = { Text(batch.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }
        }

        val activeBatch = uiState.selectedStagingBatch
        if (activeBatch == null) {
            item(key = "no_staging") {
                SectionCard(title = "No Pending Import") {
                    Text(
                        text = "Select a CSV file to inspect rows, configure column or regional format mappings, review duplicate alerts, and commit atomically.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val selectedDefaultAccount = activeBatch.defaultAccountId?.let { id ->
                uiState.allAccounts.firstOrNull { it.id == id }
            }
            item(key = "staging_summary") {
                StagingSummaryCard(
                    batch = activeBatch,
                    defaultAccount = selectedDefaultAccount,
                    statementMetadata = uiState.selectedBatchStatementMetadata,
                    summary = uiState.stagingSummary,
                    isBusy = uiState.isBusy,
                    onConfigureFormat = onConfigureFormat,
                    onSaveProfile = onSaveProfile,
                    onBulkResolve = onBulkResolve,
                    onRevalidate = onRevalidate,
                    onAcknowledgeAll = onAcknowledgeAll,
                    onRequestCommit = onRequestCommit,
                    onRequestDiscard = onRequestDiscard
                )
            }

            item(key = "staging_filters") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    StagingRowFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = uiState.stagingRowFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(filter.label) }
                        )
                    }
                }
            }

            if (uiState.filteredStagingRows.isEmpty()) {
                item(key = "empty_filtered_rows") {
                    SectionCard {
                        Text(
                            text = "No staging rows match the selected filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(
                    items = uiState.filteredStagingRows,
                    key = { it.row.id }
                ) { item ->
                    StagingRowCard(
                        item = item,
                        isBusy = uiState.isBusy,
                        onEditClick = { onEditRow(item.row) },
                        onToggleAcknowledge = { ack -> onToggleAcknowledge(item.row.id, ack) },
                        onToggleIncluded = { inc -> onToggleIncluded(item.row.id, inc) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StagingSummaryCard(
    batch: CsvImportStagingBatchEntity,
    defaultAccount: AccountEntity?,
    statementMetadata: StatementMetadataSummary,
    summary: StagingSummary,
    isBusy: Boolean,
    onConfigureFormat: () -> Unit,
    onSaveProfile: () -> Unit,
    onBulkResolve: () -> Unit,
    onRevalidate: () -> Unit,
    onAcknowledgeAll: () -> Unit,
    onRequestCommit: () -> Unit,
    onRequestDiscard: () -> Unit
) {
    SectionCard(title = "Staged Batch: ${batch.fileName}") {
        val delimDisplay = when (batch.detectedDelimiter) {
            "\t" -> "Tab"
            ";" -> "Semicolon (;)"
            "|" -> "Pipe (|)"
            else -> "Comma (,)"
        }
        val resolvedDateLabel = batch.resolvedDateFormatName?.let { name ->
            enumValues<CsvDateFormatOption>().firstOrNull { it.name == name }?.displayName
        } ?: batch.dateFormatOption.displayName
        val resolvedNumLabel = batch.resolvedNumberFormatName?.let { name ->
            enumValues<CsvNumberFormatOption>().firstOrNull { it.name == name }?.displayName
        } ?: batch.numberFormatOption.displayName

        Text(
            text = if (batch.sourceFormat == ImportSourceFormat.GENERIC_CSV) {
                "${batch.sourceFormat.displayName} • $delimDisplay • $resolvedDateLabel • $resolvedNumLabel"
            } else {
                batch.sourceFormat.displayName
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (batch.sourceFormat == ImportSourceFormat.GENERIC_CSV && defaultAccount != null) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Import Account: ${defaultAccount.name} (${defaultAccount.currencyCode})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!statementMetadata.isEmpty()) {
            val preview = statementMetadata.displayEntries()
                .take(3)
                .joinToString(" • ") { (label, value) -> "$label: $value" }
            if (preview.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!batch.matchedProfileName.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Matched Profile: ${batch.matchedProfileName} (revalidated against ledger)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (batch.isDateFormatAmbiguous) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Date format ambiguity detected (DD/MM vs MM/DD). Open Format & Mapping to verify.",
                style = MaterialTheme.typography.labelSmall,
                color = ArgentalTheme.semanticColors.caution
            )
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
        ) {
            StatusPillLabel("Total: ${summary.totalCount}", MaterialTheme.colorScheme.onSurfaceVariant)
            StatusPillLabel("OK (New): ${summary.readyNewOkCount}", ArgentalTheme.semanticColors.positive)
            if (summary.alreadyImportedCount > 0) {
                StatusPillLabel("Already Imported: ${summary.alreadyImportedCount}", ArgentalTheme.semanticColors.neutralMuted)
            }
            if (summary.warningIncludedCount > 0) {
                StatusPillLabel(
                    "Warnings: ${summary.warningAcknowledgedCount}/${summary.warningIncludedCount} Ack",
                    ArgentalTheme.semanticColors.caution
                )
            }
            if (summary.errorIncludedCount > 0) {
                StatusPillLabel("Errors: ${summary.errorIncludedCount}", ArgentalTheme.semanticColors.negative)
            }
            if (summary.excludedCount > 0) {
                StatusPillLabel("Excluded: ${summary.excludedCount}", MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (batch.sourceFormat == ImportSourceFormat.GENERIC_CSV) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
            ) {
                FilledTonalButton(
                    onClick = onConfigureFormat,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Format & Mapping", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onSaveProfile,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Outlined.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Save Profile", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
        ) {
            OutlinedButton(
                onClick = onRevalidate,
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Revalidate")
            }

            OutlinedButton(
                onClick = onRequestDiscard,
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Discard")
            }
        }

        if (summary.totalCount > 0) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            val bulkLabel = if (summary.totalBulkFixableIssues > 0) {
                "Bulk Fix / Categorize (${summary.totalBulkFixableIssues} missing)"
            } else {
                "Bulk Categorize / Transfer / Exclude"
            }
            if (summary.totalBulkFixableIssues > 0) {
                FilledTonalButton(
                    onClick = onBulkResolve,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(bulkLabel)
                }
            } else {
                OutlinedButton(
                    onClick = onBulkResolve,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(bulkLabel)
                }
            }
        }

        if (summary.warningUnacknowledgedCount > 0) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            FilledTonalButton(
                onClick = onAcknowledgeAll,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Acknowledge Eligible Warnings (${summary.warningUnacknowledgedCount})")
            }
        }

        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        Button(
            onClick = onRequestCommit,
            enabled = !isBusy && summary.canCommit,
            modifier = Modifier.fillMaxWidth()
        ) {
            val countToCommit = summary.readyNewOkCount + summary.warningAcknowledgedCount
            Text("Approve & Commit ($countToCommit)")
        }

        if (!summary.canCommit && summary.totalCount > 0) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            val blockHint = when {
                summary.errorIncludedCount > 0 ->
                    "Resolve or exclude ${summary.errorIncludedCount} Error row(s) before committing."
                summary.warningUnacknowledgedCount > 0 ->
                    "Review and acknowledge ${summary.warningUnacknowledgedCount} Warning row(s) before committing."
                summary.alreadyImportedCount == summary.totalCount ->
                    "All rows in this file are already imported into the ledger."
                else -> "At least one eligible new row must be included to commit."
            }
            Text(
                text = blockHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusPillLabel(
    text: String,
    color: Color
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = color
    )
}

@Composable
private fun StagingRowCard(
    item: StagingRowDisplayItem,
    isBusy: Boolean,
    onEditClick: () -> Unit,
    onToggleAcknowledge: (Boolean) -> Unit,
    onToggleIncluded: (Boolean) -> Unit
) {
    val row = item.row
    val statusColor = when {
        row.isAlreadyImported -> ArgentalTheme.semanticColors.neutralMuted
        row.validationState == ImportRowValidationState.OK -> ArgentalTheme.semanticColors.positive
        row.validationState == ImportRowValidationState.WARNING -> ArgentalTheme.semanticColors.caution
        else -> ArgentalTheme.semanticColors.negative
    }
    val statusIcon = when {
        row.isAlreadyImported || row.validationState == ImportRowValidationState.OK -> Icons.Outlined.CheckCircle
        row.validationState == ImportRowValidationState.WARNING -> Icons.Outlined.WarningAmber
        else -> Icons.Outlined.ErrorOutline
    }
    val statusLabel = when {
        row.isAlreadyImported -> "Already Imported"
        else -> row.validationState.displayName
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = statusLabel,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Row ${row.rowIndex} • $statusLabel",
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor
                )
            }

            if (!row.isAlreadyImported) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (row.isIncludedForCommit) "Included" else "Excluded",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Checkbox(
                        checked = row.isIncludedForCommit,
                        onCheckedChange = onToggleIncluded,
                        enabled = !isBusy
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = row.flowType?.displayName ?: (row.rawFlowType ?: "Unknown Flow"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = item.formattedAmount ?: "Invalid Amount",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        val accountLine = buildString {
            append(item.sourceAccountName ?: "Unmapped Source")
            if (item.destinationAccountName != null) {
                append(" → ")
                append(item.destinationAccountName)
            }
            if (item.categoryDisplayName != null) {
                append(" • ")
                append(item.categoryDisplayName)
            }
        }
        Text(
            text = "${item.formattedDate ?: "Invalid Date"} • $accountLine",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (row.note.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = row.note,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (!row.resolvedBankReference.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Bank Ref: ${row.resolvedBankReference}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!item.secondaryInfoSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.secondaryInfoSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!row.transferLinkId.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Link Group: ${row.transferLinkId}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (!row.duplicateEvidenceSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = row.duplicateEvidenceSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor
            )
        }

        if (item.messages.isNotEmpty()) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            item.messages.forEach { msg ->
                Text(
                    text = "• $msg",
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor
                )
            }
        }

        if (!row.isAlreadyImported) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onEditClick,
                    enabled = !isBusy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Edit / Map")
                }

                if (row.validationState == ImportRowValidationState.WARNING && row.isIncludedForCommit) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (row.isWarningAcknowledged) "Acknowledged" else "Acknowledge",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Checkbox(
                            checked = row.isWarningAcknowledged,
                            onCheckedChange = onToggleAcknowledge,
                            enabled = !isBusy
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ExportTabContent(
    uiState: CsvImportExportUiState,
    onToggleDateRange: (Boolean) -> Unit,
    onSelectStartEpochDay: (Long) -> Unit,
    onSelectEndEpochDay: (Long) -> Unit,
    onSelectAccount: (String?) -> Unit,
    onSelectFlowType: (FlowType?) -> Unit,
    onExportClick: () -> Unit
) {
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var accountExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "export_filters") {
            SectionCard(title = "Export Filters") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Filter by Date Range",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = uiState.exportFilter.useDateRange,
                        onCheckedChange = onToggleDateRange
                    )
                }

                if (uiState.exportFilter.useDateRange) {
                    Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                    ) {
                        val startLabel = uiState.exportFilter.startEpochDay?.let {
                            LocalDate.ofEpochDay(it).format(SHORT_DATE_FORMATTER)
                        } ?: "Start Date"
                        val endLabel = uiState.exportFilter.endEpochDay?.let {
                            LocalDate.ofEpochDay(it).format(SHORT_DATE_FORMATTER)
                        } ?: "End Date"

                        OutlinedButton(
                            onClick = { showStartPicker = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(startLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { showEndPicker = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(endLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                ExposedDropdownMenuBox(
                    expanded = accountExpanded,
                    onExpandedChange = { accountExpanded = !accountExpanded }
                ) {
                    val selectedAccName = uiState.exportFilter.selectedAccountId?.let { id ->
                        uiState.allAccounts.firstOrNull { it.id == id }?.name
                    } ?: "All Accounts"

                    OutlinedTextField(
                        value = selectedAccName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Account") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = accountExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = accountExpanded,
                        onDismissRequest = { accountExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Accounts") },
                            onClick = {
                                onSelectAccount(null)
                                accountExpanded = false
                            }
                        )
                        uiState.allAccounts.forEach { account ->
                            DropdownMenuItem(
                                text = {
                                    Text(if (account.isArchived) "${account.name} (Archived)" else account.name)
                                },
                                onClick = {
                                    onSelectAccount(account.id)
                                    accountExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                Text(
                    text = "Transaction Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    FilterChip(
                        selected = uiState.exportFilter.selectedFlowType == null,
                        onClick = { onSelectFlowType(null) },
                        label = { Text("All Types") }
                    )
                    FlowType.entries.forEach { flow ->
                        FilterChip(
                            selected = uiState.exportFilter.selectedFlowType == flow,
                            onClick = { onSelectFlowType(flow) },
                            label = { Text(flow.displayName) }
                        )
                    }
                }
            }
        }

        item(key = "export_action") {
            SectionCard(title = "Export Preview") {
                Text(
                    text = "${uiState.matchingExportCount} transaction(s) match the current filter.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Exports UTF-8 RFC 4180 CSV using Silver Finances v1 schema (IDs, accounts, categories/subcategories, minor units, dates, notes, and transfer link IDs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                Button(
                    onClick = onExportClick,
                    enabled = !uiState.isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
                    Text("Export Native CSV")
                }
            }
        }
    }

    if (showStartPicker) {
        ArgentalEpochDayPickerDialog(
            initialEpochDay = uiState.exportFilter.startEpochDay ?: uiState.todayEpochDay,
            maxEpochDay = uiState.todayEpochDay,
            onDismiss = { showStartPicker = false },
            onConfirm = { picked ->
                onSelectStartEpochDay(picked)
                showStartPicker = false
            }
        )
    }
    if (showEndPicker) {
        ArgentalEpochDayPickerDialog(
            initialEpochDay = uiState.exportFilter.endEpochDay ?: uiState.todayEpochDay,
            maxEpochDay = uiState.todayEpochDay,
            onDismiss = { showEndPicker = false },
            onConfirm = { picked ->
                onSelectEndEpochDay(picked)
                showEndPicker = false
            }
        )
    }
}

@Composable
private fun BatchesTabContent(
    batches: List<ImportBatchEntity>,
    onRequestUndo: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        if (batches.isEmpty()) {
            item(key = "empty_batches") {
                SectionCard(title = "No Import Batches Yet") {
                    Text(
                        text = "Committed CSV import batches appear here with atomic safe-undo eligibility checks.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(
                items = batches,
                key = { it.id }
            ) { batch ->
                ImportBatchCard(
                    batch = batch,
                    onRequestUndo = { onRequestUndo(batch.id) }
                )
            }
        }
    }
}

@Composable
private fun ImportBatchCard(
    batch: ImportBatchEntity,
    onRequestUndo: () -> Unit
) {
    val isCommitted = batch.status == ImportBatchStatus.COMMITTED
    val statusColor = if (isCommitted) {
        ArgentalTheme.semanticColors.positive
    } else {
        ArgentalTheme.semanticColors.neutralMuted
    }
    val committedLabel = remember(batch.committedAtEpochMillis) {
        Instant.ofEpochMilli(batch.committedAtEpochMillis)
            .atZone(ZoneId.systemDefault())
            .format(TIMESTAMP_FORMATTER)
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = batch.fileName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = batch.status.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = statusColor
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${batch.sourceFormat.displayName} • $committedLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = buildString {
                append("${batch.committedRowCount} committed")
                if (batch.skippedAlreadyImportedCount > 0) {
                    append(" • ${batch.skippedAlreadyImportedCount} already imported skipped")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!isCommitted && batch.undoneAtEpochMillis != null) {
            val undoneLabel = Instant.ofEpochMilli(batch.undoneAtEpochMillis)
                .atZone(ZoneId.systemDefault())
                .format(TIMESTAMP_FORMATTER)
            Text(
                text = "Undone on $undoneLabel",
                style = MaterialTheme.typography.bodySmall,
                color = ArgentalTheme.semanticColors.neutralMuted
            )
        }
        if (isCommitted) {
            Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
            OutlinedButton(onClick = onRequestUndo) {
                Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("Check & Undo Import")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditStagingRowDialog(
    row: CsvImportStagingRowEntity,
    currency: SupportedCurrency,
    todayEpochDay: Long,
    activeAccounts: List<AccountEntity>,
    allCategories: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: (StagingRowEditPatch) -> Unit
) {
    val initialFlow = remember(row.id) {
        row.flowType?.takeIf { it != FlowType.RECONCILIATION_ADJUSTMENT } ?: FlowType.EXPENSE
    }
    var flowType by remember(row.id) { mutableStateOf(initialFlow) }
    var amountInput by remember(row.id) {
        mutableStateOf(
            row.amountMinorUnits?.takeIf { it > 0L }?.let {
                MinorUnitKeypadInput.fromMoney(Money(it), currency)
            } ?: ""
        )
    }
    var epochDay by remember(row.id) {
        mutableStateOf(row.occurredDateEpochDay ?: todayEpochDay)
    }
    var sourceAccountId by remember(row.id) { mutableStateOf(row.resolvedSourceAccountId) }
    var destinationAccountId by remember(row.id) { mutableStateOf(row.resolvedDestinationAccountId) }
    var categoryId by remember(row.id) { mutableStateOf(row.resolvedCategoryId) }
    var note by remember(row.id) { mutableStateOf(row.note) }
    var transferLinkId by remember(row.id) { mutableStateOf(row.transferLinkId.orEmpty()) }
    var bankReference by remember(row.id) { mutableStateOf(row.resolvedBankReference.orEmpty()) }
    var showDatePicker by remember { mutableStateOf(false) }

    var srcExpanded by remember { mutableStateOf(false) }
    var destExpanded by remember { mutableStateOf(false) }
    var catExpanded by remember { mutableStateOf(false) }

    val categoriesById = remember(allCategories) { allCategories.associateBy { it.id } }
    val matchingCategories = remember(allCategories, flowType) {
        allCategories.filter { !it.isArchived && it.flowType == flowType }
    }
    val parsedAmountMinor = remember(amountInput, currency) {
        Money.parseDecimalInput(amountInput, currency)?.minorUnits?.takeIf { it > 0L }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit & Map Row ${row.rowIndex}") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                Text(
                    text = "Transaction Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    listOf(
                        FlowType.EXPENSE,
                        FlowType.INCOME,
                        FlowType.INTERNAL_TRANSFER,
                        FlowType.DEBT_PRINCIPAL_REPAYMENT
                    ).forEach { ft ->
                        FilterChip(
                            selected = flowType == ft,
                            onClick = {
                                flowType = ft
                                if (ft == FlowType.INTERNAL_TRANSFER || ft == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                                    categoryId = null
                                } else {
                                    destinationAccountId = null
                                    if (categoryId != null && categoriesById[categoryId]?.flowType != ft) {
                                        categoryId = null
                                    }
                                }
                            },
                            label = { Text(ft.displayName) }
                        )
                    }
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Amount (${currency.code})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = parsedAmountMinor == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Date: ${LocalDate.ofEpochDay(epochDay)}")
                }

                ExposedDropdownMenuBox(
                    expanded = srcExpanded,
                    onExpandedChange = { srcExpanded = !srcExpanded }
                ) {
                    val srcName = sourceAccountId?.let { id ->
                        activeAccounts.firstOrNull { it.id == id }?.name
                    } ?: "Select Source Account"
                    OutlinedTextField(
                        value = srcName,
                        onValueChange = {},
                        readOnly = true,
                        label = {
                            Text(
                                when (flowType) {
                                    FlowType.INCOME -> "Destination Account"
                                    else -> "Source Account"
                                }
                            )
                        },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = srcExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = srcExpanded,
                        onDismissRequest = { srcExpanded = false }
                    ) {
                        activeAccounts.forEach { acc ->
                            DropdownMenuItem(
                                text = { Text("${acc.name} (${acc.type.displayName})") },
                                onClick = {
                                    sourceAccountId = acc.id
                                    srcExpanded = false
                                }
                            )
                        }
                    }
                }

                if (flowType == FlowType.INTERNAL_TRANSFER || flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                    ExposedDropdownMenuBox(
                        expanded = destExpanded,
                        onExpandedChange = { destExpanded = !destExpanded }
                    ) {
                        val destName = destinationAccountId?.let { id ->
                            activeAccounts.firstOrNull { it.id == id }?.name
                        } ?: "Select Destination Account"
                        OutlinedTextField(
                            value = destName,
                            onValueChange = {},
                            readOnly = true,
                            label = {
                                Text(
                                    if (flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                                        "Liability Account"
                                    } else {
                                        "Destination Account"
                                    }
                                )
                            },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = destExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = destExpanded,
                            onDismissRequest = { destExpanded = false }
                        ) {
                            activeAccounts.forEach { acc ->
                                DropdownMenuItem(
                                    text = { Text("${acc.name} (${acc.type.displayName})") },
                                    onClick = {
                                        destinationAccountId = acc.id
                                        destExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (flowType == FlowType.INCOME || flowType == FlowType.EXPENSE) {
                    ExposedDropdownMenuBox(
                        expanded = catExpanded,
                        onExpandedChange = { catExpanded = !catExpanded }
                    ) {
                        val selectedCat = categoryId?.let { categoriesById[it] }
                        val catDisplay = if (selectedCat != null) {
                            val parent = selectedCat.parentCategoryId?.let { categoriesById[it] }
                            if (parent != null) "${parent.name} • ${selectedCat.name}" else selectedCat.name
                        } else {
                            "Select Category"
                        }
                        OutlinedTextField(
                            value = catDisplay,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Category") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = catExpanded,
                            onDismissRequest = { catExpanded = false }
                        ) {
                            matchingCategories.forEach { cat ->
                                val parent = cat.parentCategoryId?.let { categoriesById[it] }
                                val label = if (parent != null) "${parent.name} • ${cat.name}" else cat.name
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        categoryId = cat.id
                                        catExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = bankReference,
                    onValueChange = { bankReference = it },
                    label = { Text("Bank Reference (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = transferLinkId,
                    onValueChange = { transferLinkId = it },
                    label = { Text("Transfer / Group Link ID (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        StagingRowEditPatch(
                            flowType = flowType,
                            amountMinorUnits = parsedAmountMinor,
                            occurredDateEpochDay = epochDay,
                            sourceAccountId = sourceAccountId,
                            destinationAccountId = destinationAccountId,
                            categoryId = categoryId,
                            note = note,
                            transferLinkId = transferLinkId,
                            bankReference = bankReference
                        )
                    )
                },
                enabled = parsedAmountMinor != null
            ) {
                Text("Save & Revalidate")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )

    if (showDatePicker) {
        ArgentalEpochDayPickerDialog(
            initialEpochDay = epochDay,
            maxEpochDay = todayEpochDay,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                epochDay = picked
                showDatePicker = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArgentalEpochDayPickerDialog(
    initialEpochDay: Long,
    maxEpochDay: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val initialUtcMillis = remember(initialEpochDay) {
        LocalDate.ofEpochDay(initialEpochDay)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialUtcMillis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val epochDay = Instant.ofEpochMilli(utcTimeMillis)
                    .atZone(ZoneOffset.UTC)
                    .toLocalDate()
                    .toEpochDay()
                return epochDay <= maxEpochDay
            }
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis ?: initialUtcMillis
                    val picked = Instant.ofEpochMilli(millis)
                        .atZone(ZoneOffset.UTC)
                        .toLocalDate()
                        .toEpochDay()
                    onConfirm(picked)
                }
            ) {
                Text("Select")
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

private fun readUtf8FileFromUri(
    context: Context,
    uri: Uri
): Pair<String, String> {
    var displayName = "import.csv"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = cursor.getString(idx)
                    if (!found.isNullOrBlank()) {
                        displayName = found
                    }
                }
            }
        }

    val text = context.contentResolver.openInputStream(uri)?.use { stream ->
        stream.bufferedReader(Charsets.UTF_8).readText()
    } ?: throw IllegalStateException("Could not open selected CSV file.")

    return displayName to text
}

private fun writeUtf8FileToUri(
    context: Context,
    uri: Uri,
    content: String
) {
    val stream = context.contentResolver.openOutputStream(uri)
        ?: throw IllegalStateException("Could not open destination file for writing.")
    stream.use { out ->
        OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
            writer.write(content)
            writer.flush()
        }
    }
}
