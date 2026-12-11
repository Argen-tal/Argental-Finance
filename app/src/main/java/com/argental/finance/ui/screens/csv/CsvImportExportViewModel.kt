package com.argental.finance.ui.screens.csv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.data.local.entity.CsvMappingProfileEntity
import com.argental.finance.data.local.entity.ImportBatchEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.BulkStagingResolutionRequest
import com.argental.finance.data.repository.CsvActionResult
import com.argental.finance.data.repository.CsvExportResult
import com.argental.finance.data.repository.CsvImportExportRepository
import com.argental.finance.data.repository.CsvPreStagingResult
import com.argental.finance.data.repository.CsvStageResult
import com.argental.finance.data.repository.CsvUndoResult
import com.argental.finance.data.repository.GenericBatchConfigUpdate
import com.argental.finance.data.repository.ImportBatchUndoEvaluation
import com.argental.finance.data.repository.PendingGenericCsvImport
import com.argental.finance.data.repository.StagingRowEditPatch
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.data.repository.UndoBlockingRecord
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.csv.CsvRfc4180Parser
import com.argental.finance.domain.csv.GenericCsvCodec
import com.argental.finance.domain.csv.HeaderCandidateInfo
import com.argental.finance.domain.csv.SecondaryColumnRole
import com.argental.finance.domain.csv.StatementMetadataSummary
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvExportFilter
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

enum class CsvTransferTab(val label: String) {
    IMPORT("Import"),
    EXPORT("Export"),
    BATCHES("Batches")
}

enum class StagingRowFilter(val label: String) {
    ALL("All"),
    OK("OK"),
    WARNING("Warnings"),
    ERROR("Errors"),
    ALREADY_IMPORTED("Already Imported")
}

data class StagingSummary(
    val totalCount: Int = 0,
    val readyNewOkCount: Int = 0,
    val alreadyImportedCount: Int = 0,
    val warningIncludedCount: Int = 0,
    val warningAcknowledgedCount: Int = 0,
    val warningUnacknowledgedCount: Int = 0,
    val errorIncludedCount: Int = 0,
    val excludedCount: Int = 0,
    val unresolvedAccountCount: Int = 0,
    val missingExpenseCategoryCount: Int = 0,
    val missingIncomeCategoryCount: Int = 0
) {
    val totalBulkFixableIssues: Int
        get() = unresolvedAccountCount + missingExpenseCategoryCount + missingIncomeCategoryCount

    val canCommit: Boolean
        get() = (readyNewOkCount + warningAcknowledgedCount) > 0 &&
            errorIncludedCount == 0 &&
            warningUnacknowledgedCount == 0
}

data class StagingRowDisplayItem(
    val row: CsvImportStagingRowEntity,
    val sourceAccountName: String?,
    val destinationAccountName: String?,
    val categoryDisplayName: String?,
    val formattedAmount: String?,
    val formattedDate: String?,
    val messages: List<String>,
    val secondaryInfoSummary: String? = null
)

sealed interface CsvDialogState {
    data object None : CsvDialogState

    data class ConfirmGenericPreStaging(
        val pending: PendingGenericCsvImport
    ) : CsvDialogState

    data class EditRow(val row: CsvImportStagingRowEntity) : CsvDialogState

    data class ConfigureGenericFormatAndMappings(
        val stagingBatch: CsvImportStagingBatchEntity,
        val headers: List<String>,
        val currentMappings: Map<CsvTargetField, Int>,
        val confidenceScores: Map<CsvTargetField, Int>,
        val candidateHeaders: List<HeaderCandidateInfo> = emptyList(),
        val currentHeaderRowIndex: Int? = null,
        val statementMetadata: StatementMetadataSummary = StatementMetadataSummary()
    ) : CsvDialogState

    data class ManageSavedProfiles(
        val stagingBatch: CsvImportStagingBatchEntity?,
        val matchingProfiles: List<CsvMappingProfileEntity>,
        val allProfiles: List<CsvMappingProfileEntity>
    ) : CsvDialogState

    data class SaveMappingProfile(
        val stagingBatch: CsvImportStagingBatchEntity
    ) : CsvDialogState

    data class BulkResolveStaging(
        val stagingBatch: CsvImportStagingBatchEntity,
        val headers: List<String>,
        val columnMappings: Map<CsvTargetField, Int>,
        val rows: List<CsvImportStagingRowEntity>,
        val summary: StagingSummary
    ) : CsvDialogState

    data class ConfirmCommit(
        val stagingBatch: CsvImportStagingBatchEntity,
        val summary: StagingSummary
    ) : CsvDialogState

    data class ConfirmDiscard(val stagingBatch: CsvImportStagingBatchEntity) : CsvDialogState
    data class ConfirmUndo(val evaluation: ImportBatchUndoEvaluation) : CsvDialogState
    data class UndoBlocked(
        val batchFileName: String,
        val summaryMessage: String,
        val blockingRecords: List<UndoBlockingRecord>
    ) : CsvDialogState
}

data class CsvExportFilterUiState(
    val useDateRange: Boolean = false,
    val startEpochDay: Long? = null,
    val endEpochDay: Long? = null,
    val selectedAccountId: String? = null,
    val selectedFlowType: FlowType? = null
) {
    fun toExportFilter(): CsvExportFilter {
        return CsvExportFilter(
            startEpochDay = if (useDateRange) startEpochDay else null,
            endEpochDay = if (useDateRange) endEpochDay else null,
            accountId = selectedAccountId,
            flowType = selectedFlowType
        )
    }
}

private data class CsvLocalControls(
    val selectedTab: CsvTransferTab = CsvTransferTab.IMPORT,
    val selectedStagingBatchId: String? = null,
    val stagingRowFilter: StagingRowFilter = StagingRowFilter.ALL,
    val exportFilter: CsvExportFilterUiState = CsvExportFilterUiState(),
    val dialogState: CsvDialogState = CsvDialogState.None,
    val isBusy: Boolean = false,
    val feedbackMessage: String? = null
)

data class CsvImportExportUiState(
    val isLoading: Boolean = true,
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val todayEpochDay: Long = 0L,
    val selectedTab: CsvTransferTab = CsvTransferTab.IMPORT,
    val allAccounts: List<AccountEntity> = emptyList(),
    val activeAccounts: List<AccountEntity> = emptyList(),
    val allCategories: List<CategoryEntity> = emptyList(),
    val activeCategories: List<CategoryEntity> = emptyList(),
    val activeStagingBatches: List<CsvImportStagingBatchEntity> = emptyList(),
    val selectedStagingBatch: CsvImportStagingBatchEntity? = null,
    val selectedBatchHeaders: List<String> = emptyList(),
    val selectedBatchColumnMappings: Map<CsvTargetField, Int> = emptyMap(),
    val selectedBatchConfidenceScores: Map<CsvTargetField, Int> = emptyMap(),
    val selectedBatchStatementMetadata: StatementMetadataSummary = StatementMetadataSummary(),
    val mappingProfiles: List<CsvMappingProfileEntity> = emptyList(),
    val matchingProfilesForSelectedBatch: List<CsvMappingProfileEntity> = emptyList(),
    val stagingRowFilter: StagingRowFilter = StagingRowFilter.ALL,
    val allStagingRows: List<CsvImportStagingRowEntity> = emptyList(),
    val filteredStagingRows: List<StagingRowDisplayItem> = emptyList(),
    val stagingSummary: StagingSummary = StagingSummary(),
    val exportFilter: CsvExportFilterUiState = CsvExportFilterUiState(),
    val matchingExportCount: Int = 0,
    val importBatches: List<ImportBatchEntity> = emptyList(),
    val dialogState: CsvDialogState = CsvDialogState.None,
    val isBusy: Boolean = false,
    val feedbackMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CsvImportExportViewModel @Inject constructor(
    private val csvImportExportRepository: CsvImportExportRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
    private val timeProvider: TimeProvider
) : ViewModel() {

    private val controls = MutableStateFlow(CsvLocalControls())

    private val activeStagingBatchesFlow = csvImportExportRepository.observeActiveStagingBatches()

    private val effectiveStagingBatchFlow = combine(
        activeStagingBatchesFlow,
        controls
    ) { batches, local ->
        val chosen = local.selectedStagingBatchId?.let { id ->
            batches.firstOrNull { it.id == id }
        }
        chosen ?: batches.firstOrNull()
    }

    private val stagingRowsFlow = effectiveStagingBatchFlow.flatMapLatest { batch ->
        if (batch == null) {
            flowOf(emptyList())
        } else {
            csvImportExportRepository.observeStagingRows(batch.id)
        }
    }

    private val referenceDataFlow = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeAllCategories(),
        transactionRepository.observeAllTransactions()
    ) { currency, accounts, categories, transactions ->
        ReferenceBundle(
            currency = currency,
            accounts = accounts,
            categories = categories,
            transactions = transactions
        )
    }

    private val stagingDataFlow = combine(
        activeStagingBatchesFlow,
        effectiveStagingBatchFlow,
        stagingRowsFlow,
        csvImportExportRepository.observeImportBatches(),
        csvImportExportRepository.observeMappingProfiles()
    ) { activeBatches, selectedBatch, stagingRows, importBatches, profiles ->
        StagingBundle(
            activeStagingBatches = activeBatches,
            selectedStagingBatch = selectedBatch,
            stagingRows = stagingRows,
            importBatches = importBatches,
            mappingProfiles = profiles
        )
    }

    val uiState: StateFlow<CsvImportExportUiState> = combine(
        referenceDataFlow,
        stagingDataFlow,
        controls
    ) { refs, staging, local ->
        val todayEpochDay = LedgerPostingPlanner.epochDayFromMillis(timeProvider.currentTimeMillis())
        val accountsById = refs.accounts.associateBy { it.id }
        val categoriesById = refs.categories.associateBy { it.id }

        val selectedBatch = staging.selectedStagingBatch
        val selectedHeaders = if (selectedBatch != null && selectedBatch.serializedHeaders.isNotBlank()) {
            CsvRfc4180Parser.parseSingleRecord(selectedBatch.serializedHeaders, delimiter = ',').orEmpty()
        } else {
            emptyList()
        }
        val selectedMappings = if (selectedBatch != null) {
            GenericCsvCodec.deserializeColumnMappings(selectedBatch.serializedColumnMappings)
        } else {
            emptyMap()
        }
        val selectedConfidences = if (selectedBatch != null) {
            GenericCsvCodec.deserializeConfidenceScores(selectedBatch.serializedColumnConfidences)
        } else {
            emptyMap()
        }
        val selectedDelimiterChar = selectedBatch?.detectedDelimiter?.firstOrNull() ?: ','
        val selectedSecondaryColumns = if (
            selectedBatch != null &&
            selectedBatch.sourceFormat == ImportSourceFormat.GENERIC_CSV &&
            selectedHeaders.isNotEmpty()
        ) {
            GenericCsvCodec.detectSecondaryColumns(
                headers = selectedHeaders,
                excludedColumns = selectedMappings.values.toSet()
            )
        } else {
            emptyMap()
        }
        val selectedInspection = if (
            selectedBatch != null &&
            selectedBatch.sourceFormat == ImportSourceFormat.GENERIC_CSV
        ) {
            csvImportExportRepository.getInspectionForBatch(selectedBatch)?.inspection
        } else {
            null
        }
        val selectedMetadata = selectedInspection?.statementMetadata ?: StatementMetadataSummary()

        val summary = computeStagingSummary(staging.stagingRows)
        val filteredRows = staging.stagingRows
            .filter { row ->
                when (local.stagingRowFilter) {
                    StagingRowFilter.ALL -> true
                    StagingRowFilter.OK -> !row.isAlreadyImported && row.validationState == ImportRowValidationState.OK
                    StagingRowFilter.WARNING -> !row.isAlreadyImported && row.validationState == ImportRowValidationState.WARNING
                    StagingRowFilter.ERROR -> !row.isAlreadyImported && row.validationState == ImportRowValidationState.ERROR
                    StagingRowFilter.ALREADY_IMPORTED -> row.isAlreadyImported
                }
            }
            .map { row ->
                toDisplayItem(
                    row = row,
                    currency = refs.currency,
                    accountsById = accountsById,
                    categoriesById = categoriesById,
                    delimiterChar = selectedDelimiterChar,
                    secondaryColumns = selectedSecondaryColumns
                )
            }

        val matchingProfiles = if (selectedBatch != null && selectedBatch.headerFingerprint.isNotBlank()) {
            staging.mappingProfiles.filter { it.headerFingerprint == selectedBatch.headerFingerprint }
        } else {
            emptyList()
        }

        val exportSpec = local.exportFilter.toExportFilter()
        val exportCount = refs.transactions.count { tx ->
            val matchStart = exportSpec.startEpochDay?.let { tx.occurredDateEpochDay >= it } ?: true
            val matchEnd = exportSpec.endEpochDay?.let { tx.occurredDateEpochDay <= it } ?: true
            val matchAccount = exportSpec.accountId?.let { accId ->
                tx.sourceAccountId == accId || tx.destinationAccountId == accId
            } ?: true
            val matchFlow = exportSpec.flowType?.let { tx.flowType == it } ?: true
            matchStart && matchEnd && matchAccount && matchFlow
        }

        CsvImportExportUiState(
            isLoading = false,
            primaryCurrency = refs.currency,
            todayEpochDay = todayEpochDay,
            selectedTab = local.selectedTab,
            allAccounts = refs.accounts,
            activeAccounts = refs.accounts.filter { !it.isArchived },
            allCategories = refs.categories,
            activeCategories = refs.categories.filter { !it.isArchived },
            activeStagingBatches = staging.activeStagingBatches,
            selectedStagingBatch = selectedBatch,
            selectedBatchHeaders = selectedHeaders,
            selectedBatchColumnMappings = selectedMappings,
            selectedBatchConfidenceScores = selectedConfidences,
            selectedBatchStatementMetadata = selectedMetadata,
            mappingProfiles = staging.mappingProfiles,
            matchingProfilesForSelectedBatch = matchingProfiles,
            stagingRowFilter = local.stagingRowFilter,
            allStagingRows = staging.stagingRows,
            filteredStagingRows = filteredRows,
            stagingSummary = summary,
            exportFilter = local.exportFilter,
            matchingExportCount = exportCount,
            importBatches = staging.importBatches,
            dialogState = local.dialogState,
            isBusy = local.isBusy,
            feedbackMessage = local.feedbackMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CsvImportExportUiState(
            todayEpochDay = LedgerPostingPlanner.epochDayFromMillis(timeProvider.currentTimeMillis())
        )
    )

    fun selectTab(tab: CsvTransferTab) {
        controls.update { it.copy(selectedTab = tab) }
    }

    fun selectStagingBatch(stagingBatchId: String) {
        controls.update {
            it.copy(
                selectedStagingBatchId = stagingBatchId,
                stagingRowFilter = StagingRowFilter.ALL
            )
        }
    }

    fun selectStagingRowFilter(filter: StagingRowFilter) {
        controls.update { it.copy(stagingRowFilter = filter) }
    }

    fun stageImportedCsv(
        fileName: String,
        csvText: String,
        sourceUriString: String? = null,
        preferredFormat: ImportSourceFormat? = null
    ) {
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, feedbackMessage = null) }
            try {
                when (
                    val result = csvImportExportRepository.inspectCsvForStaging(
                        fileName = fileName,
                        csvText = csvText,
                        sourceUriString = sourceUriString,
                        preferredFormat = preferredFormat
                    )
                ) {
                    is CsvPreStagingResult.StagedNativeDirectly -> {
                        val batch = result.batch
                        controls.update {
                            it.copy(
                                isBusy = false,
                                selectedTab = CsvTransferTab.IMPORT,
                                selectedStagingBatchId = batch.id,
                                stagingRowFilter = StagingRowFilter.ALL,
                                feedbackMessage = "Staged '${batch.fileName}' as ${batch.sourceFormat.displayName}."
                            )
                        }
                    }
                    is CsvPreStagingResult.NeedsGenericConfirmation -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                selectedTab = CsvTransferTab.IMPORT,
                                dialogState = CsvDialogState.ConfirmGenericPreStaging(result.pending)
                            )
                        }
                    }
                    is CsvPreStagingResult.Failure -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = result.message
                            )
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        feedbackMessage = t.message ?: "Failed to inspect CSV file."
                    )
                }
            }
        }
    }

    fun reanalyzePendingPreStaging(
        delimiterOption: CsvDelimiterOption,
        headerRowIndexOverride: Int?,
        useMatchedProfile: Boolean = (controls.value.dialogState as? CsvDialogState.ConfirmGenericPreStaging)?.pending?.isUsingMatchedProfile ?: true
    ) {
        val dialog = controls.value.dialogState as? CsvDialogState.ConfirmGenericPreStaging ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, feedbackMessage = null) }
            try {
                when (
                    val result = csvImportExportRepository.reanalyzePendingGenericCsv(
                        pending = dialog.pending,
                        delimiterOption = delimiterOption,
                        headerRowIndexOverride = headerRowIndexOverride,
                        useMatchedProfile = useMatchedProfile
                    )
                ) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                dialogState = CsvDialogState.ConfirmGenericPreStaging(result.value)
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = result.message
                            )
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        feedbackMessage = t.message ?: "Failed to re-analyze CSV table header."
                    )
                }
            }
        }
    }

    fun confirmPendingGenericPreStaging(
        selectedAccountId: String?,
        selectedDateFormatOption: CsvDateFormatOption?,
        defaultExpenseCategoryId: String? = null,
        defaultIncomeCategoryId: String? = null
    ) {
        val dialog = controls.value.dialogState as? CsvDialogState.ConfirmGenericPreStaging ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None, feedbackMessage = null) }
            try {
                when (
                    val result = csvImportExportRepository.stageConfirmedGenericCsv(
                        pending = dialog.pending,
                        selectedAccountId = selectedAccountId,
                        selectedDateFormatOption = selectedDateFormatOption,
                        defaultExpenseCategoryId = defaultExpenseCategoryId,
                        defaultIncomeCategoryId = defaultIncomeCategoryId
                    )
                ) {
                    is CsvStageResult.Success -> {
                        val batch = result.batch
                        val profileNote = batch.matchedProfileName?.let {
                            " • Applied saved profile '$it' (revalidated)"
                        } ?: ""
                        controls.update {
                            it.copy(
                                isBusy = false,
                                selectedTab = CsvTransferTab.IMPORT,
                                selectedStagingBatchId = batch.id,
                                stagingRowFilter = StagingRowFilter.ALL,
                                feedbackMessage = "Staged '${batch.fileName}' as ${batch.sourceFormat.displayName}$profileNote."
                            )
                        }
                    }
                    is CsvStageResult.Failure -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = result.message
                            )
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        feedbackMessage = t.message ?: "Failed to stage CSV file."
                    )
                }
            }
        }
    }

    fun openBulkResolveDialog() {
        val state = uiState.value
        val batch = state.selectedStagingBatch ?: return
        controls.update {
            it.copy(
                dialogState = CsvDialogState.BulkResolveStaging(
                    stagingBatch = batch,
                    headers = state.selectedBatchHeaders,
                    columnMappings = state.selectedBatchColumnMappings,
                    rows = state.allStagingRows,
                    summary = state.stagingSummary
                )
            )
        }
    }

    fun applyBulkResolution(request: BulkStagingResolutionRequest) {
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None, feedbackMessage = null) }
            try {
                when (val result = csvImportExportRepository.applyBulkResolutionToStagingBatch(request)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = if (result.value > 0) {
                                    "Updated ${result.value} staging row(s) and revalidated batch."
                                } else {
                                    "Applied bulk configuration and revalidated batch."
                                }
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = result.message
                            )
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        feedbackMessage = t.message ?: "Failed to apply bulk staging updates."
                    )
                }
            }
        }
    }

    fun openConfigureFormatDialog() {
        val state = uiState.value
        val batch = state.selectedStagingBatch ?: return
        val inspection = if (batch.sourceFormat == ImportSourceFormat.GENERIC_CSV) {
            csvImportExportRepository.getInspectionForBatch(batch)?.inspection
        } else {
            null
        }
        val currentHeaderIndex = inspection?.candidateHeaders
            ?.firstOrNull { it.headers == state.selectedBatchHeaders }
            ?.recordIndex
            ?: inspection?.candidateHeaders?.firstOrNull()?.recordIndex

        controls.update {
            it.copy(
                dialogState = CsvDialogState.ConfigureGenericFormatAndMappings(
                    stagingBatch = batch,
                    headers = state.selectedBatchHeaders,
                    currentMappings = state.selectedBatchColumnMappings,
                    confidenceScores = state.selectedBatchConfidenceScores,
                    candidateHeaders = inspection?.candidateHeaders.orEmpty(),
                    currentHeaderRowIndex = currentHeaderIndex,
                    statementMetadata = inspection?.statementMetadata ?: state.selectedBatchStatementMetadata
                )
            )
        }
    }

    fun applyGenericConfiguration(config: GenericBatchConfigUpdate) {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None) }
            try {
                when (val result = csvImportExportRepository.updateGenericBatchConfiguration(batchId, config)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = "Updated format & column mapping and revalidated all rows."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(isBusy = false, feedbackMessage = result.message)
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to update format configuration.")
                }
            }
        }
    }

    fun openSaveProfileDialog() {
        val batch = uiState.value.selectedStagingBatch ?: return
        controls.update { it.copy(dialogState = CsvDialogState.SaveMappingProfile(batch)) }
    }

    fun saveMappingProfile(profileName: String) {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None) }
            try {
                when (val result = csvImportExportRepository.saveMappingProfileForBatch(batchId, profileName)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = "Saved mapping profile '${result.value.name}'."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(isBusy = false, feedbackMessage = result.message)
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to save mapping profile.")
                }
            }
        }
    }

    fun openProfilesManagerDialog() {
        val state = uiState.value
        controls.update {
            it.copy(
                dialogState = CsvDialogState.ManageSavedProfiles(
                    stagingBatch = state.selectedStagingBatch,
                    matchingProfiles = state.matchingProfilesForSelectedBatch,
                    allProfiles = state.mappingProfiles
                )
            )
        }
    }

    fun applySavedProfile(profileId: String) {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None) }
            try {
                when (val result = csvImportExportRepository.applyMappingProfileToBatch(batchId, profileId)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = "Applied saved mapping profile and revalidated all rows against ledger."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(isBusy = false, feedbackMessage = result.message)
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to apply profile.")
                }
            }
        }
    }

    fun deleteSavedProfile(profileId: String) {
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                when (val result = csvImportExportRepository.deleteMappingProfile(profileId)) {
                    is CsvActionResult.Success -> {
                        val remaining = uiState.value.mappingProfiles.filterNot { it.id == profileId }
                        val remainingMatching = uiState.value.matchingProfilesForSelectedBatch.filterNot { it.id == profileId }
                        controls.update {
                            it.copy(
                                isBusy = false,
                                dialogState = if (it.dialogState is CsvDialogState.ManageSavedProfiles) {
                                    CsvDialogState.ManageSavedProfiles(
                                        stagingBatch = uiState.value.selectedStagingBatch,
                                        matchingProfiles = remainingMatching,
                                        allProfiles = remaining
                                    )
                                } else {
                                    it.dialogState
                                },
                                feedbackMessage = "Deleted saved mapping profile."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update { it.copy(isBusy = false, feedbackMessage = result.message) }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to delete profile.")
                }
            }
        }
    }

    fun revalidateCurrentBatch() {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                when (val result = csvImportExportRepository.revalidateStagingBatch(batchId)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = "Staging rows revalidated against current accounts, categories, and ledger."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update { it.copy(isBusy = false, feedbackMessage = result.message) }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Revalidation failed.")
                }
            }
        }
    }

    fun openEditRowDialog(row: CsvImportStagingRowEntity) {
        controls.update { it.copy(dialogState = CsvDialogState.EditRow(row)) }
    }

    fun saveRowEdit(
        rowId: String,
        patch: StagingRowEditPatch
    ) {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                when (val result = csvImportExportRepository.updateStagingRowMapping(batchId, rowId, patch)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                dialogState = CsvDialogState.None,
                                feedbackMessage = "Row updated and revalidated."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                dialogState = CsvDialogState.None,
                                feedbackMessage = result.message
                            )
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        dialogState = CsvDialogState.None,
                        feedbackMessage = t.message ?: "Failed to update staging row."
                    )
                }
            }
        }
    }

    fun toggleWarningAcknowledged(
        rowId: String,
        acknowledged: Boolean
    ) {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                when (val result = csvImportExportRepository.acknowledgeWarningRow(batchId, rowId, acknowledged)) {
                    is CsvActionResult.Success -> {
                        controls.update { it.copy(isBusy = false) }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update { it.copy(isBusy = false, feedbackMessage = result.message) }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to update acknowledgement.")
                }
            }
        }
    }

    fun acknowledgeAllEligibleWarnings() {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                when (val result = csvImportExportRepository.acknowledgeAllEligibleWarnings(batchId)) {
                    is CsvActionResult.Success -> {
                        val count = result.value
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = if (count > 0) {
                                    "Acknowledged $count warning row(s)."
                                } else {
                                    "No remaining warning rows needed acknowledgement."
                                }
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update { it.copy(isBusy = false, feedbackMessage = result.message) }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to acknowledge warnings.")
                }
            }
        }
    }

    fun setRowIncluded(
        rowId: String,
        included: Boolean
    ) {
        val batchId = uiState.value.selectedStagingBatch?.id ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                when (val result = csvImportExportRepository.setRowIncludedForCommit(batchId, rowId, included)) {
                    is CsvActionResult.Success -> controls.update { it.copy(isBusy = false) }
                    is CsvActionResult.Failure -> controls.update {
                        it.copy(isBusy = false, feedbackMessage = result.message)
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to update row selection.")
                }
            }
        }
    }

    fun requestCommitCurrentBatch() {
        val state = uiState.value
        val batch = state.selectedStagingBatch ?: return
        controls.update {
            it.copy(
                dialogState = CsvDialogState.ConfirmCommit(
                    stagingBatch = batch,
                    summary = state.stagingSummary
                )
            )
        }
    }

    fun confirmCommit() {
        val dialog = controls.value.dialogState as? CsvDialogState.ConfirmCommit ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None) }
            try {
                when (val result = csvImportExportRepository.commitStagingBatch(dialog.stagingBatch.id)) {
                    is CsvActionResult.Success -> {
                        val batch = result.value
                        val skippedNote = if (batch.skippedAlreadyImportedCount > 0) {
                            " (${batch.skippedAlreadyImportedCount} already imported skipped)"
                        } else {
                            ""
                        }
                        controls.update {
                            it.copy(
                                isBusy = false,
                                selectedStagingBatchId = null,
                                selectedTab = CsvTransferTab.BATCHES,
                                feedbackMessage = "Committed ${batch.committedRowCount} transaction(s)$skippedNote."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update {
                            it.copy(isBusy = false, feedbackMessage = result.message)
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        feedbackMessage = t.message ?: "Failed to commit import batch."
                    )
                }
            }
        }
    }

    fun requestDiscardCurrentBatch() {
        val batch = uiState.value.selectedStagingBatch ?: return
        controls.update { it.copy(dialogState = CsvDialogState.ConfirmDiscard(batch)) }
    }

    fun confirmDiscard() {
        val dialog = controls.value.dialogState as? CsvDialogState.ConfirmDiscard ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None) }
            try {
                when (val result = csvImportExportRepository.discardStagingBatch(dialog.stagingBatch.id)) {
                    is CsvActionResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                selectedStagingBatchId = null,
                                feedbackMessage = "Discarded staging batch '${dialog.stagingBatch.fileName}'."
                            )
                        }
                    }
                    is CsvActionResult.Failure -> {
                        controls.update { it.copy(isBusy = false, feedbackMessage = result.message) }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to discard staging batch.")
                }
            }
        }
    }

    fun requestUndoBatch(batchId: String) {
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true) }
            try {
                val evaluation = csvImportExportRepository.evaluateBatchUndoEligibility(batchId)
                if (evaluation.isEligible && evaluation.batch != null) {
                    controls.update {
                        it.copy(
                            isBusy = false,
                            dialogState = CsvDialogState.ConfirmUndo(evaluation)
                        )
                    }
                } else {
                    controls.update {
                        it.copy(
                            isBusy = false,
                            dialogState = CsvDialogState.UndoBlocked(
                                batchFileName = evaluation.batch?.fileName ?: "Import Batch",
                                summaryMessage = evaluation.summaryMessage,
                                blockingRecords = evaluation.blockingRecords
                            )
                        )
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(
                        isBusy = false,
                        feedbackMessage = t.message ?: "Unable to verify undo eligibility."
                    )
                }
            }
        }
    }

    fun confirmUndoBatch() {
        val dialog = controls.value.dialogState as? CsvDialogState.ConfirmUndo ?: return
        val batch = dialog.evaluation.batch ?: return
        viewModelScope.launch {
            controls.update { it.copy(isBusy = true, dialogState = CsvDialogState.None) }
            try {
                when (val result = csvImportExportRepository.undoImportBatch(batch.id)) {
                    is CsvUndoResult.Success -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                feedbackMessage = "Undid '${result.undoneBatch.fileName}' and safely reversed ${result.revertedTransactionCount} transaction(s)."
                            )
                        }
                    }
                    is CsvUndoResult.Blocked -> {
                        controls.update {
                            it.copy(
                                isBusy = false,
                                dialogState = CsvDialogState.UndoBlocked(
                                    batchFileName = batch.fileName,
                                    summaryMessage = result.summaryMessage,
                                    blockingRecords = result.blockingRecords
                                )
                            )
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                controls.update {
                    it.copy(isBusy = false, feedbackMessage = t.message ?: "Failed to undo import batch.")
                }
            }
        }
    }

    fun setExportUseDateRange(enabled: Boolean) {
        val today = uiState.value.todayEpochDay
        controls.update { state ->
            val current = state.exportFilter
            val start = current.startEpochDay ?: (today - 30L).coerceAtLeast(0L)
            val end = current.endEpochDay ?: today
            state.copy(
                exportFilter = current.copy(
                    useDateRange = enabled,
                    startEpochDay = start,
                    endEpochDay = end
                )
            )
        }
    }

    fun setExportStartEpochDay(epochDay: Long) {
        controls.update { state ->
            val current = state.exportFilter
            val adjustedEnd = current.endEpochDay?.let { maxOf(it, epochDay) }
            state.copy(
                exportFilter = current.copy(
                    startEpochDay = epochDay,
                    endEpochDay = adjustedEnd
                )
            )
        }
    }

    fun setExportEndEpochDay(epochDay: Long) {
        controls.update { state ->
            val current = state.exportFilter
            val adjustedStart = current.startEpochDay?.let { minOf(it, epochDay) }
            state.copy(
                exportFilter = current.copy(
                    startEpochDay = adjustedStart,
                    endEpochDay = epochDay
                )
            )
        }
    }

    fun setExportAccountFilter(accountId: String?) {
        controls.update { state ->
            state.copy(exportFilter = state.exportFilter.copy(selectedAccountId = accountId))
        }
    }

    fun setExportFlowFilter(flowType: FlowType?) {
        controls.update { state ->
            state.copy(exportFilter = state.exportFilter.copy(selectedFlowType = flowType))
        }
    }

    fun suggestedExportFileName(): String {
        val today = LocalDate.ofEpochDay(uiState.value.todayEpochDay)
        return "silver-finances-export-$today.csv"
    }

    suspend fun generateNativeCsvExport(): CsvExportResult {
        return csvImportExportRepository.exportNativeCsv(
            controls.value.exportFilter.toExportFilter()
        )
    }

    fun reportExternalFeedback(message: String) {
        controls.update { it.copy(feedbackMessage = message) }
    }

    fun dismissDialog() {
        controls.update { it.copy(dialogState = CsvDialogState.None) }
    }

    fun dismissFeedback() {
        controls.update { it.copy(feedbackMessage = null) }
    }

    private fun computeStagingSummary(rows: List<CsvImportStagingRowEntity>): StagingSummary {
        var readyNewOk = 0
        var alreadyImported = 0
        var warningIncluded = 0
        var warningAck = 0
        var warningUnack = 0
        var errorIncluded = 0
        var excluded = 0
        var unresolvedAccount = 0
        var missingExpenseCat = 0
        var missingIncomeCat = 0

        for (row in rows) {
            if (row.isAlreadyImported) {
                alreadyImported++
                continue
            }
            if (!row.isIncludedForCommit) {
                excluded++
                continue
            }
            if (row.resolvedSourceAccountId == null) {
                unresolvedAccount++
            }
            if (row.resolvedCategoryId == null) {
                when (row.flowType) {
                    FlowType.EXPENSE -> missingExpenseCat++
                    FlowType.INCOME -> missingIncomeCat++
                    else -> Unit
                }
            }
            when (row.validationState) {
                ImportRowValidationState.OK -> readyNewOk++
                ImportRowValidationState.WARNING -> {
                    warningIncluded++
                    if (row.isWarningAcknowledged) warningAck++ else warningUnack++
                }
                ImportRowValidationState.ERROR -> errorIncluded++
            }
        }

        return StagingSummary(
            totalCount = rows.size,
            readyNewOkCount = readyNewOk,
            alreadyImportedCount = alreadyImported,
            warningIncludedCount = warningIncluded,
            warningAcknowledgedCount = warningAck,
            warningUnacknowledgedCount = warningUnack,
            errorIncludedCount = errorIncluded,
            excludedCount = excluded,
            unresolvedAccountCount = unresolvedAccount,
            missingExpenseCategoryCount = missingExpenseCat,
            missingIncomeCategoryCount = missingIncomeCat
        )
    }

    private fun toDisplayItem(
        row: CsvImportStagingRowEntity,
        currency: SupportedCurrency,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>,
        delimiterChar: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>
    ): StagingRowDisplayItem {
        val srcAccount = row.resolvedSourceAccountId?.let { accountsById[it] }
        val srcName = srcAccount?.name
            ?: row.rawSourceAccountName?.ifBlank { row.rawSourceAccountId }
        val destName = row.resolvedDestinationAccountId?.let { accountsById[it]?.name }
            ?: row.rawDestinationAccountName?.ifBlank { row.rawDestinationAccountId }
        val category = row.resolvedCategoryId?.let { categoriesById[it] }
        val parentCat = category?.parentCategoryId?.let { categoriesById[it] }
        val categoryLabel = when {
            category != null && parentCat != null && parentCat.id != category.id ->
                "${parentCat.name} • ${category.name}"
            category != null -> category.name
            else -> listOfNotNull(
                row.rawCategoryName?.takeIf { it.isNotBlank() },
                row.rawSubcategoryName?.takeIf { it.isNotBlank() }
            ).joinToString(" • ").ifBlank { null }
        }
        val effectiveCurrency = srcAccount?.currencyCode
            ?.let { SupportedCurrency.fromCodeOrDefault(it) }
            ?: row.rawCurrencyCode?.let { SupportedCurrency.fromCodeOrDefault(it) }
            ?: currency
        val formattedAmount = row.amountMinorUnits?.let {
            MoneyFormatter.format(Money(it), effectiveCurrency)
        } ?: row.rawAmountMinorUnits
        val formattedDate = row.occurredDateEpochDay?.let {
            LocalDate.ofEpochDay(it).toString()
        } ?: row.rawOccurredDate
        val messages = row.validationMessages
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val secondaryInfo = if (secondaryColumns.isNotEmpty() && row.rawCsvRow.isNotBlank()) {
            GenericCsvCodec.extractSecondaryDisplaySummary(
                rawCsvRow = row.rawCsvRow,
                delimiter = delimiterChar,
                secondaryColumns = secondaryColumns
            )
        } else {
            null
        }

        return StagingRowDisplayItem(
            row = row,
            sourceAccountName = srcName,
            destinationAccountName = destName,
            categoryDisplayName = categoryLabel,
            formattedAmount = formattedAmount,
            formattedDate = formattedDate,
            messages = messages,
            secondaryInfoSummary = secondaryInfo
        )
    }

    private data class ReferenceBundle(
        val currency: SupportedCurrency,
        val accounts: List<AccountEntity>,
        val categories: List<CategoryEntity>,
        val transactions: List<TransactionEntity>
    )

    private data class StagingBundle(
        val activeStagingBatches: List<CsvImportStagingBatchEntity>,
        val selectedStagingBatch: CsvImportStagingBatchEntity?,
        val stagingRows: List<CsvImportStagingRowEntity>,
        val importBatches: List<ImportBatchEntity>,
        val mappingProfiles: List<CsvMappingProfileEntity>
    )
}
