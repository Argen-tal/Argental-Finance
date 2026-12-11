package com.argental.finance.data.repository

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.AccountDao
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.CsvImportStagingDao
import com.argental.finance.data.local.dao.CsvMappingProfileDao
import com.argental.finance.data.local.dao.ImportBatchDao
import com.argental.finance.data.local.dao.LedgerEntryDao
import com.argental.finance.data.local.dao.ReconciliationDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.data.local.entity.CsvMappingProfileEntity
import com.argental.finance.data.local.entity.ImportBatchEntity
import com.argental.finance.data.local.entity.ImportBatchItemEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.csv.CsvRfc4180Parser
import com.argental.finance.domain.csv.CsvRfc4180Writer
import com.argental.finance.domain.csv.GenericCsvCodec
import com.argental.finance.domain.csv.GenericCsvInspectionResult
import com.argental.finance.domain.csv.GenericCsvParseResult
import com.argental.finance.domain.csv.GenericCsvParsedRow
import com.argental.finance.domain.csv.HeaderCandidateInfo
import com.argental.finance.domain.csv.HeaderDetectionConfidence
import com.argental.finance.domain.csv.MeaningReviewHint
import com.argental.finance.domain.csv.NativeCsvCodec
import com.argental.finance.domain.csv.NativeCsvParseResult
import com.argental.finance.domain.csv.NativeCsvParsedRow
import com.argental.finance.domain.csv.ResolvedDateDetection
import com.argental.finance.domain.csv.SecondaryColumnRole
import com.argental.finance.domain.csv.StatementMetadataSummary
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvExportFilter
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportBatchStatus
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import com.argental.finance.domain.model.ImportStagingBatchStatus
import com.argental.finance.domain.model.TransactionOrigin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CsvExportResult(
    val csvContent: String,
    val exportedCount: Int
)

sealed interface CsvStageResult {
    data class Success(val batch: CsvImportStagingBatchEntity) : CsvStageResult
    data class Failure(val message: String) : CsvStageResult
}

data class PendingGenericCsvImport(
    val fileName: String,
    val csvText: String,
    val sourceUriString: String?,
    val delimiterOption: CsvDelimiterOption,
    val resolvedDelimiter: Char,
    val selectedHeaderRecordIndex: Int,
    val selectedHeaderRowNumber: Int,
    val headers: List<String>,
    val headerFingerprint: String,
    val headerDetectionConfidence: HeaderDetectionConfidence,
    val requiresHeaderConfirmation: Boolean,
    val headerConfirmationReason: String?,
    val candidateHeaders: List<HeaderCandidateInfo>,
    val statementMetadata: StatementMetadataSummary,
    val skippedLeadingRowCount: Int,
    val skippedTrailingSummaryRowCount: Int,
    val dataRowCount: Int,
    val columnMappings: Map<CsvTargetField, Int>,
    val confidenceScores: Map<CsvTargetField, Int>,
    val secondaryColumns: Map<SecondaryColumnRole, Int>,
    val suggestedConvention: CsvDebitCreditConvention,
    val dateDetection: ResolvedDateDetection,
    val suggestedDateFormatOption: CsvDateFormatOption,
    val detectedNumberFormat: CsvNumberFormatOption,
    val matchedProfile: CsvMappingProfileEntity?,
    val isUsingMatchedProfile: Boolean = matchedProfile != null,
    val recommendedAccountId: String?,
    val hasExplicitSourceAccountColumn: Boolean
)

sealed interface CsvPreStagingResult {
    data class StagedNativeDirectly(val batch: CsvImportStagingBatchEntity) : CsvPreStagingResult
    data class NeedsGenericConfirmation(val pending: PendingGenericCsvImport) : CsvPreStagingResult
    data class Failure(val message: String) : CsvPreStagingResult
}

data class StagingRowEditPatch(
    val flowType: FlowType?,
    val amountMinorUnits: Long?,
    val occurredDateEpochDay: Long?,
    val sourceAccountId: String?,
    val destinationAccountId: String?,
    val categoryId: String?,
    val note: String,
    val transferLinkId: String?,
    val bankReference: String? = null
)

data class GenericBatchConfigUpdate(
    val delimiterOption: CsvDelimiterOption,
    val dateFormatOption: CsvDateFormatOption,
    val numberFormatOption: CsvNumberFormatOption,
    val debitCreditConvention: CsvDebitCreditConvention,
    val defaultAccountId: String?,
    val columnMappings: Map<CsvTargetField, Int>,
    val headerRowIndexOverride: Int? = null
)

enum class BulkKeywordAction(val displayName: String) {
    NONE("No Keyword Rule"),
    ASSIGN_CATEGORY("Assign Category to Matches"),
    MARK_INTERNAL_TRANSFER("Convert Matches to Internal Transfer"),
    EXCLUDE_ROWS("Exclude Matching Rows")
}

data class BulkStagingResolutionRequest(
    val stagingBatchId: String,
    val unmapBogusSourceAccountColumn: Boolean = false,
    val assignSourceAccountIdForUnresolved: String? = null,
    val defaultExpenseCategoryId: String? = null,
    val defaultIncomeCategoryId: String? = null,
    val keywordQuery: String = "",
    val keywordAction: BulkKeywordAction = BulkKeywordAction.NONE,
    val keywordTargetCategoryId: String? = null,
    val keywordTargetDestinationAccountId: String? = null
)

sealed interface CsvActionResult<out T> {
    data class Success<T>(val value: T) : CsvActionResult<T>
    data class Failure(val message: String) : CsvActionResult<Nothing>
}

data class UndoBlockingRecord(
    val recordId: String,
    val recordType: String,
    val summary: String,
    val reason: String
)

data class ImportBatchUndoEvaluation(
    val batch: ImportBatchEntity?,
    val isEligible: Boolean,
    val blockingRecords: List<UndoBlockingRecord>,
    val summaryMessage: String
)

sealed interface CsvUndoResult {
    data class Success(
        val undoneBatch: ImportBatchEntity,
        val revertedTransactionCount: Int
    ) : CsvUndoResult

    data class Blocked(
        val summaryMessage: String,
        val blockingRecords: List<UndoBlockingRecord>
    ) : CsvUndoResult
}

@Singleton
class CsvImportExportRepository @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val ledgerEntryDao: LedgerEntryDao,
    private val reconciliationDao: ReconciliationDao,
    private val csvImportStagingDao: CsvImportStagingDao,
    private val importBatchDao: ImportBatchDao,
    private val csvMappingProfileDao: CsvMappingProfileDao,
    private val primaryCurrencyStore: PrimaryCurrencyStore,
    private val timeProvider: TimeProvider
) {

    fun observeActiveStagingBatches(): Flow<List<CsvImportStagingBatchEntity>> =
        csvImportStagingDao.observeActiveStagingBatches()

    fun observeStagingRows(stagingBatchId: String): Flow<List<CsvImportStagingRowEntity>> =
        csvImportStagingDao.observeRowsForBatch(stagingBatchId)

    fun observeImportBatches(): Flow<List<ImportBatchEntity>> =
        importBatchDao.observeAllBatches()

    fun observeMappingProfiles(): Flow<List<CsvMappingProfileEntity>> =
        csvMappingProfileDao.observeAllProfiles()

    suspend fun countMatchingTransactions(filter: CsvExportFilter): Int =
        loadFilteredTransactions(filter).size

    suspend fun exportNativeCsv(
        filter: CsvExportFilter = CsvExportFilter()
    ): CsvExportResult {
        val transactions = loadFilteredTransactions(filter)
        val accountsById = accountDao.getAllAccounts().associateBy { it.id }
        val categoriesById = categoryDao.observeAllCategories().first().associateBy { it.id }
        val csvContent = NativeCsvCodec.exportTransactions(
            transactions = transactions,
            accountsById = accountsById,
            categoriesById = categoriesById
        )
        return CsvExportResult(
            csvContent = csvContent,
            exportedCount = transactions.size
        )
    }

    suspend fun inspectCsvForStaging(
        fileName: String,
        csvText: String,
        sourceUriString: String? = null,
        preferredFormat: ImportSourceFormat? = null
    ): CsvPreStagingResult {
        if (preferredFormat == ImportSourceFormat.NATIVE_V1) {
            return when (val nativeRes = NativeCsvCodec.parseNativeCsv(csvText)) {
                is NativeCsvParseResult.Success -> {
                    when (val staged = persistNativeStagingBatch(fileName, csvText, sourceUriString, nativeRes)) {
                        is CsvStageResult.Success -> CsvPreStagingResult.StagedNativeDirectly(staged.batch)
                        is CsvStageResult.Failure -> CsvPreStagingResult.Failure(staged.message)
                    }
                }
                is NativeCsvParseResult.Failure -> CsvPreStagingResult.Failure(nativeRes.message)
            }
        }

        if (preferredFormat == null) {
            val nativeAttempt = NativeCsvCodec.parseNativeCsv(csvText)
            if (nativeAttempt is NativeCsvParseResult.Success) {
                return when (val staged = persistNativeStagingBatch(fileName, csvText, sourceUriString, nativeAttempt)) {
                    is CsvStageResult.Success -> CsvPreStagingResult.StagedNativeDirectly(staged.batch)
                    is CsvStageResult.Failure -> CsvPreStagingResult.Failure(staged.message)
                }
            }
        }

        return when (
            val analysis = buildPendingGenericAnalysis(
                fileName = fileName,
                csvText = csvText,
                sourceUriString = sourceUriString,
                delimiterOption = CsvDelimiterOption.AUTO,
                headerRowIndexOverride = null
            )
        ) {
            is CsvActionResult.Success -> CsvPreStagingResult.NeedsGenericConfirmation(analysis.value)
            is CsvActionResult.Failure -> CsvPreStagingResult.Failure(analysis.message)
        }
    }

    suspend fun reanalyzePendingGenericCsv(
        pending: PendingGenericCsvImport,
        delimiterOption: CsvDelimiterOption,
        headerRowIndexOverride: Int?,
        useMatchedProfile: Boolean = pending.isUsingMatchedProfile
    ): CsvActionResult<PendingGenericCsvImport> {
        return buildPendingGenericAnalysis(
            fileName = pending.fileName,
            csvText = pending.csvText,
            sourceUriString = pending.sourceUriString,
            delimiterOption = delimiterOption,
            headerRowIndexOverride = headerRowIndexOverride,
            useMatchedProfile = useMatchedProfile
        )
    }

    suspend fun stageConfirmedGenericCsv(
        pending: PendingGenericCsvImport,
        selectedAccountId: String?,
        selectedDateFormatOption: CsvDateFormatOption? = null,
        defaultExpenseCategoryId: String? = null,
        defaultIncomeCategoryId: String? = null
    ): CsvStageResult {
        val cleanAccountId = selectedAccountId?.takeIf { it.isNotBlank() }
        val activeAccounts = accountDao.getAllAccounts().filter { !it.isArchived }
        if (cleanAccountId != null && activeAccounts.none { it.id == cleanAccountId }) {
            return CsvStageResult.Failure("Selected account is archived or no longer exists.")
        }
        if (cleanAccountId == null && !pending.hasExplicitSourceAccountColumn) {
            return CsvStageResult.Failure("Please select an active destination/source account before staging.")
        }

        val allCategories = categoryDao.observeAllCategories().first()
        val categoriesById = allCategories.associateBy { it.id }

        val cleanExpenseCatId = defaultExpenseCategoryId?.takeIf { it.isNotBlank() }
        if (cleanExpenseCatId != null) {
            val cat = categoriesById[cleanExpenseCatId]
                ?: return CsvStageResult.Failure("Selected default Expense category no longer exists.")
            if (cat.isArchived) {
                return CsvStageResult.Failure("Selected default Expense category '${cat.name}' is archived.")
            }
            if (cat.flowType != FlowType.EXPENSE) {
                return CsvStageResult.Failure("Category '${cat.name}' is not an Expense category.")
            }
        }

        val cleanIncomeCatId = defaultIncomeCategoryId?.takeIf { it.isNotBlank() }
        if (cleanIncomeCatId != null) {
            val cat = categoriesById[cleanIncomeCatId]
                ?: return CsvStageResult.Failure("Selected default Income category no longer exists.")
            if (cat.isArchived) {
                return CsvStageResult.Failure("Selected default Income category '${cat.name}' is archived.")
            }
            if (cat.flowType != FlowType.INCOME) {
                return CsvStageResult.Failure("Category '${cat.name}' is not an Income category.")
            }
        }

        val profile = if (pending.isUsingMatchedProfile) pending.matchedProfile else null
        val effectiveDateOption = selectedDateFormatOption ?: pending.suggestedDateFormatOption
        val effectiveNumberOption = profile?.numberFormatOption ?: CsvNumberFormatOption.AUTO
        val effectiveConvention = if (profile != null && profile.headerFingerprint == pending.headerFingerprint) {
            profile.debitCreditConvention
        } else {
            pending.suggestedConvention
        }

        return transactionRunner.runInTransaction {
            val now = timeProvider.currentTimeMillis()
            val batchId = UUID.randomUUID().toString()
            val cleanFileName = pending.fileName.trim().ifBlank { "external-import.csv" }

            val parsed = when (
                val p = GenericCsvCodec.parseWithMappings(
                    rawCsvText = pending.csvText,
                    delimiterOption = pending.delimiterOption,
                    columnMappings = pending.columnMappings,
                    headerRowIndexOverride = pending.selectedHeaderRecordIndex,
                    expectedHeaders = pending.headers
                )
            ) {
                is GenericCsvParseResult.Success -> p
                is GenericCsvParseResult.Failure -> return@runInTransaction CsvStageResult.Failure(p.message)
            }

            if (profile != null && profile.headerFingerprint == parsed.headerFingerprint) {
                csvMappingProfileDao.updateProfile(profile.copy(lastUsedAtEpochMillis = now))
            }

            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()
            val fallbackCurrency = primaryCurrencyStore.primaryCurrency.value

            val built = buildGenericRowsAndBatchMetadata(
                batchId = batchId,
                fileName = cleanFileName,
                sourceUriString = pending.sourceUriString,
                rawCsvContent = pending.csvText,
                parsed = parsed,
                delimiterOption = pending.delimiterOption,
                resolvedDelimiter = parsed.resolvedDelimiter,
                dateFormatOption = effectiveDateOption,
                numberFormatOption = effectiveNumberOption,
                convention = effectiveConvention,
                defaultAccountId = cleanAccountId,
                columnMappings = pending.columnMappings,
                confidenceScores = pending.confidenceScores,
                matchedProfileId = if (profile?.headerFingerprint == parsed.headerFingerprint) profile.id else null,
                matchedProfileName = if (profile?.headerFingerprint == parsed.headerFingerprint) profile.name else null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                accounts = accounts,
                categories = categories,
                fallbackCurrency = fallbackCurrency,
                defaultExpenseCategoryId = cleanExpenseCatId,
                defaultIncomeCategoryId = cleanIncomeCatId
            )

            val validatedRows = revalidateRowsInternal(
                batch = built.batch,
                rows = built.rows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.insertBatch(built.batch)
            csvImportStagingDao.insertRows(validatedRows)
            CsvStageResult.Success(built.batch)
        }
    }

    suspend fun stageNativeCsvImport(
        fileName: String,
        csvText: String,
        sourceUriString: String? = null
    ): CsvStageResult {
        return stageCsvImport(
            fileName = fileName,
            csvText = csvText,
            sourceUriString = sourceUriString,
            preferredFormat = ImportSourceFormat.NATIVE_V1
        )
    }

    suspend fun stageCsvImport(
        fileName: String,
        csvText: String,
        sourceUriString: String? = null,
        preferredFormat: ImportSourceFormat? = null
    ): CsvStageResult {
        if (preferredFormat == ImportSourceFormat.NATIVE_V1) {
            val nativeRes = NativeCsvCodec.parseNativeCsv(csvText)
            return when (nativeRes) {
                is NativeCsvParseResult.Success -> persistNativeStagingBatch(
                    fileName = fileName,
                    csvText = csvText,
                    sourceUriString = sourceUriString,
                    parsed = nativeRes
                )
                is NativeCsvParseResult.Failure -> CsvStageResult.Failure(nativeRes.message)
            }
        }

        if (preferredFormat == null) {
            val nativeAttempt = NativeCsvCodec.parseNativeCsv(csvText)
            if (nativeAttempt is NativeCsvParseResult.Success) {
                return persistNativeStagingBatch(
                    fileName = fileName,
                    csvText = csvText,
                    sourceUriString = sourceUriString,
                    parsed = nativeAttempt
                )
            }
        }

        return when (
            val analysis = buildPendingGenericAnalysis(
                fileName = fileName,
                csvText = csvText,
                sourceUriString = sourceUriString,
                delimiterOption = CsvDelimiterOption.AUTO,
                headerRowIndexOverride = null
            )
        ) {
            is CsvActionResult.Success -> {
                val pending = analysis.value
                val fallbackAccId = pending.recommendedAccountId
                    ?: accountDao.getAllAccounts().firstOrNull { !it.isArchived }?.id
                if (fallbackAccId == null && !pending.hasExplicitSourceAccountColumn) {
                    CsvStageResult.Failure("No active accounts exist. Create an account before importing.")
                } else {
                    stageConfirmedGenericCsv(pending, fallbackAccId, pending.suggestedDateFormatOption)
                }
            }
            is CsvActionResult.Failure -> CsvStageResult.Failure(analysis.message)
        }
    }

    fun getInspectionForBatch(batch: CsvImportStagingBatchEntity): GenericCsvInspectionResult.Success? {
        val rawCsv = batch.rawCsvContent ?: return null
        val storedHeaders = CsvRfc4180Parser.parseSingleRecord(batch.serializedHeaders, delimiter = ',').orEmpty()
        return GenericCsvCodec.inspectCsv(
            rawCsvText = rawCsv,
            delimiterOption = batch.delimiterOption,
            headerRowIndexOverride = null,
            expectedHeaders = storedHeaders
        ) as? GenericCsvInspectionResult.Success
    }

    private suspend fun buildPendingGenericAnalysis(
        fileName: String,
        csvText: String,
        sourceUriString: String?,
        delimiterOption: CsvDelimiterOption,
        headerRowIndexOverride: Int?,
        useMatchedProfile: Boolean = true
    ): CsvActionResult<PendingGenericCsvImport> {
        val inspection = when (
            val res = GenericCsvCodec.inspectCsv(
                rawCsvText = csvText,
                delimiterOption = delimiterOption,
                headerRowIndexOverride = headerRowIndexOverride
            )
        ) {
            is GenericCsvInspectionResult.Success -> res.inspection
            is GenericCsvInspectionResult.Failure -> return CsvActionResult.Failure(res.message)
        }

        if (inspection.dataRowCount == 0 && !inspection.requiresHeaderConfirmation) {
            return CsvActionResult.Failure("CSV contains headers at Row ${inspection.selectedHeaderRowNumber} but no transaction rows.")
        }

        val matchingProfiles = csvMappingProfileDao.getProfilesByFingerprint(inspection.headerFingerprint)
        val matchedProfile = matchingProfiles.firstOrNull()

        var effectiveDelimiterOption = delimiterOption
        var finalInspection = inspection

        if (headerRowIndexOverride == null &&
            delimiterOption == CsvDelimiterOption.AUTO &&
            matchedProfile != null &&
            matchedProfile.delimiterOption.delimiterChar != null &&
            matchedProfile.delimiterOption.delimiterChar != inspection.resolvedDelimiter
        ) {
            val reInspected = GenericCsvCodec.inspectCsv(
                rawCsvText = csvText,
                delimiterOption = matchedProfile.delimiterOption,
                headerRowIndexOverride = null
            ) as? GenericCsvInspectionResult.Success
            if (reInspected != null && reInspected.inspection.headerFingerprint == matchedProfile.headerFingerprint) {
                effectiveDelimiterOption = matchedProfile.delimiterOption
                finalInspection = reInspected.inspection
            }
        }

        val activeAccounts = accountDao.getAllAccounts().filter { !it.isArchived }
        val activeIds = activeAccounts.map { it.id }.toSet()

        val effectiveMappings: Map<CsvTargetField, Int>
        val effectiveConfidences: Map<CsvTargetField, Int>
        val effectiveConvention: CsvDebitCreditConvention
        val effectiveDateOption: CsvDateFormatOption

        val fingerprintMatchesProfile = matchedProfile != null &&
            matchedProfile.headerFingerprint == finalInspection.headerFingerprint
        val applyMatchedProfile = fingerprintMatchesProfile && useMatchedProfile

        if (applyMatchedProfile) {
            val profileNonNull = matchedProfile!!
            val restored = GenericCsvCodec.deserializeColumnMappings(profileNonNull.serializedColumnMappings)
                .filterValues { it in finalInspection.headers.indices }
            val sanitized = sanitizeMappedColumns(
                mappings = restored,
                headers = finalInspection.headers,
                sampleRows = finalInspection.sampleBodyRows
            )
            effectiveMappings = sanitized
            effectiveConfidences = sanitized.keys.associateWith { 100 }
            effectiveConvention = profileNonNull.debitCreditConvention
            effectiveDateOption = profileNonNull.dateFormatOption
        } else {
            val sanitizedAuto = sanitizeMappedColumns(
                mappings = finalInspection.autoDetection.columnMappings,
                headers = finalInspection.headers,
                sampleRows = finalInspection.sampleBodyRows
            )
            effectiveMappings = sanitizedAuto
            effectiveConfidences = finalInspection.autoDetection.confidenceScores
                .filterKeys { it in sanitizedAuto }
            effectiveConvention = finalInspection.autoDetection.suggestedConvention
            effectiveDateOption = CsvDateFormatOption.AUTO
        }

        val effectiveSecondary = GenericCsvCodec.detectSecondaryColumns(
            headers = finalInspection.headers,
            excludedColumns = effectiveMappings.values.toSet()
        )

        val srcColIdx = effectiveMappings[CsvTargetField.SOURCE_ACCOUNT]
        val hasExplicitSrcCol = srcColIdx != null && finalInspection.sampleBodyRows.any { row ->
            !row.getOrNull(srcColIdx).isNullOrBlank()
        }

        val profileAccountId = matchedProfile?.defaultAccountId?.takeIf { it in activeIds }
        val recommendedAccountId = profileAccountId
            ?: recommendAccountFromMetadata(finalInspection.statementMetadata, activeAccounts)
            ?: if (activeAccounts.size == 1) activeAccounts.first().id else null

        return CsvActionResult.Success(
            PendingGenericCsvImport(
                fileName = fileName.trim().ifBlank { "external-import.csv" },
                csvText = csvText,
                sourceUriString = sourceUriString,
                delimiterOption = effectiveDelimiterOption,
                resolvedDelimiter = finalInspection.resolvedDelimiter,
                selectedHeaderRecordIndex = finalInspection.selectedHeaderRecordIndex,
                selectedHeaderRowNumber = finalInspection.selectedHeaderRowNumber,
                headers = finalInspection.headers,
                headerFingerprint = finalInspection.headerFingerprint,
                headerDetectionConfidence = finalInspection.headerDetectionConfidence,
                requiresHeaderConfirmation = finalInspection.requiresHeaderConfirmation,
                headerConfirmationReason = finalInspection.headerConfirmationReason,
                candidateHeaders = if (finalInspection.candidateHeaders.isNotEmpty()) {
                    finalInspection.candidateHeaders
                } else {
                    finalInspection.allNonBlankRowCandidates
                },
                statementMetadata = finalInspection.statementMetadata,
                skippedLeadingRowCount = finalInspection.skippedLeadingRowCount,
                skippedTrailingSummaryRowCount = finalInspection.skippedTrailingSummaryRowCount,
                dataRowCount = finalInspection.dataRowCount,
                columnMappings = effectiveMappings,
                confidenceScores = effectiveConfidences,
                secondaryColumns = effectiveSecondary,
                suggestedConvention = effectiveConvention,
                dateDetection = finalInspection.dateDetection,
                suggestedDateFormatOption = effectiveDateOption,
                detectedNumberFormat = finalInspection.detectedNumberFormat,
                matchedProfile = matchedProfile?.takeIf { it.headerFingerprint == finalInspection.headerFingerprint },
                isUsingMatchedProfile = applyMatchedProfile,
                recommendedAccountId = recommendedAccountId,
                hasExplicitSourceAccountColumn = hasExplicitSrcCol
            )
        )
    }

    private fun sanitizeMappedColumns(
        mappings: Map<CsvTargetField, Int>,
        headers: List<String>,
        sampleRows: List<List<String>>
    ): Map<CsvTargetField, Int> {
        val srcIdx = mappings[CsvTargetField.SOURCE_ACCOUNT] ?: return mappings
        val header = headers.getOrNull(srcIdx).orEmpty()
        val samples = sampleRows
            .take(20)
            .mapNotNull { it.getOrNull(srcIdx)?.trim()?.takeIf { v -> v.isNotEmpty() } }
        if (GenericCsvCodec.isLikelyChannelColumn(header, samples)) {
            return mappings.toMutableMap().apply { remove(CsvTargetField.SOURCE_ACCOUNT) }
        }
        return mappings
    }

    private fun recommendAccountFromMetadata(
        metadata: StatementMetadataSummary,
        activeAccounts: List<AccountEntity>
    ): String? {
        if (activeAccounts.isEmpty()) return null
        val lowerMetaName = metadata.accountName?.trim()?.lowercase(Locale.ROOT)
        val lowerMetaBank = metadata.bankOrProvider?.trim()?.lowercase(Locale.ROOT)
        val metaCurrency = metadata.currencyCode?.trim()

        if (!lowerMetaName.isNullOrEmpty()) {
            val exact = activeAccounts.filter { it.name.trim().lowercase(Locale.ROOT) == lowerMetaName }
            if (exact.size == 1) return exact.first().id
            val partial = activeAccounts.filter {
                val accLower = it.name.trim().lowercase(Locale.ROOT)
                accLower.contains(lowerMetaName) || lowerMetaName.contains(accLower)
            }
            if (partial.size == 1) return partial.first().id
        }

        if (!lowerMetaBank.isNullOrEmpty()) {
            val bankMatches = activeAccounts.filter { acc ->
                val accLower = acc.name.trim().lowercase(Locale.ROOT)
                val currencyOk = metaCurrency == null || acc.currencyCode.equals(metaCurrency, ignoreCase = true)
                currencyOk && (accLower.contains(lowerMetaBank) || lowerMetaBank.contains(accLower))
            }
            if (bankMatches.size == 1) return bankMatches.first().id
        }

        if (!metaCurrency.isNullOrEmpty()) {
            val ccyMatches = activeAccounts.filter { it.currencyCode.equals(metaCurrency, ignoreCase = true) }
            if (ccyMatches.size == 1) return ccyMatches.first().id
        }

        return null
    }

    private suspend fun persistNativeStagingBatch(
        fileName: String,
        csvText: String,
        sourceUriString: String?,
        parsed: NativeCsvParseResult.Success
    ): CsvStageResult {
        val batch = transactionRunner.runInTransaction {
            val now = timeProvider.currentTimeMillis()
            val batchId = UUID.randomUUID().toString()
            val cleanFileName = fileName.trim().ifBlank { "silver-finances-import.csv" }

            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()

            val stagingBatch = CsvImportStagingBatchEntity(
                id = batchId,
                fileName = cleanFileName,
                sourceUriString = sourceUriString,
                sourceFormat = ImportSourceFormat.NATIVE_V1,
                schemaVersion = NativeCsvCodec.SCHEMA_VERSION_1,
                detectedDelimiter = ",",
                serializedHeaders = CsvRfc4180Writer.encodeRow(parsed.headers),
                status = ImportStagingBatchStatus.STAGING,
                committedBatchId = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                rawCsvContent = csvText,
                headerFingerprint = GenericCsvCodec.computeHeaderFingerprint(parsed.headers),
                delimiterOption = CsvDelimiterOption.COMMA,
                dateFormatOption = CsvDateFormatOption.ISO_YYYY_MM_DD,
                resolvedDateFormatName = CsvDateFormatOption.ISO_YYYY_MM_DD.name,
                numberFormatOption = CsvNumberFormatOption.DOT_DECIMAL,
                resolvedNumberFormatName = CsvNumberFormatOption.DOT_DECIMAL.name
            )

            val initialRows = parsed.rows.map { rawRow ->
                buildInitialNativeStagingRow(
                    stagingBatchId = batchId,
                    rawRow = rawRow,
                    accounts = accounts,
                    categories = categories
                )
            }

            val validatedRows = revalidateRowsInternal(
                batch = stagingBatch,
                rows = initialRows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.insertBatch(stagingBatch)
            csvImportStagingDao.insertRows(validatedRows)
            stagingBatch
        }

        return CsvStageResult.Success(batch)
    }

    suspend fun updateGenericBatchConfiguration(
        stagingBatchId: String,
        config: GenericBatchConfigUpdate
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be reconfigured.")
            }
            if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) {
                abortAction("Format & column mapping edits apply to Generic External CSV imports.")
            }
            val rawCsv = batch.rawCsvContent
                ?: abortAction("Original CSV content is unavailable for re-parsing.")

            val storedHeaders = CsvRfc4180Parser.parseSingleRecord(batch.serializedHeaders, delimiter = ',').orEmpty()
            val expectedHeaders = if (config.headerRowIndexOverride == null &&
                config.delimiterOption == batch.delimiterOption
            ) {
                storedHeaders
            } else {
                emptyList()
            }

            val effectiveMappings = if (config.headerRowIndexOverride != null) {
                val reInspected = GenericCsvCodec.inspectCsv(
                    rawCsvText = rawCsv,
                    delimiterOption = config.delimiterOption,
                    headerRowIndexOverride = config.headerRowIndexOverride
                )
                if (reInspected is GenericCsvInspectionResult.Success &&
                    reInspected.inspection.headers != storedHeaders
                ) {
                    reInspected.inspection.autoDetection.columnMappings
                } else {
                    config.columnMappings
                }
            } else {
                config.columnMappings
            }

            val parsed = when (
                val res = GenericCsvCodec.parseWithMappings(
                    rawCsvText = rawCsv,
                    delimiterOption = config.delimiterOption,
                    columnMappings = effectiveMappings,
                    headerRowIndexOverride = config.headerRowIndexOverride,
                    expectedHeaders = expectedHeaders.ifEmpty { null }
                )
            ) {
                is GenericCsvParseResult.Success -> res
                is GenericCsvParseResult.Failure -> abortAction(res.message)
            }

            val existingRowsByIndex = csvImportStagingDao.getRowsForBatch(stagingBatchId)
                .associateBy { it.rowIndex }

            val now = timeProvider.currentTimeMillis()
            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()
            val fallbackCurrency = primaryCurrencyStore.primaryCurrency.value

            val existingConfidences = GenericCsvCodec.deserializeConfidenceScores(batch.serializedColumnConfidences)
            val updatedConfidences = effectiveMappings.keys.associateWith { field ->
                existingConfidences[field] ?: 100
            }

            val rebuilt = buildGenericRowsAndBatchMetadata(
                batchId = batch.id,
                fileName = batch.fileName,
                sourceUriString = batch.sourceUriString,
                rawCsvContent = rawCsv,
                parsed = parsed,
                delimiterOption = config.delimiterOption,
                resolvedDelimiter = parsed.resolvedDelimiter,
                dateFormatOption = config.dateFormatOption,
                numberFormatOption = config.numberFormatOption,
                convention = config.debitCreditConvention,
                defaultAccountId = config.defaultAccountId,
                columnMappings = effectiveMappings,
                confidenceScores = updatedConfidences,
                matchedProfileId = batch.matchedProfileId,
                matchedProfileName = batch.matchedProfileName,
                createdAtEpochMillis = batch.createdAtEpochMillis,
                updatedAtEpochMillis = now,
                accounts = accounts,
                categories = categories,
                fallbackCurrency = fallbackCurrency,
                existingRowsByIndex = existingRowsByIndex
            )

            val revalidated = revalidateRowsInternal(
                batch = rebuilt.batch,
                rows = rebuilt.rows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.deleteRowsForBatch(batch.id)
            csvImportStagingDao.insertRows(revalidated)
            csvImportStagingDao.updateBatch(rebuilt.batch)
        }
    }

    suspend fun saveMappingProfileForBatch(
        stagingBatchId: String,
        profileName: String
    ): CsvActionResult<CsvMappingProfileEntity> {
        return executeActionAtomic {
            val cleanName = profileName.trim()
            if (cleanName.isEmpty()) {
                abortAction("Profile name cannot be empty.")
            }
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) {
                abortAction("Mapping profiles are only saved for Generic External CSV imports.")
            }

            val now = timeProvider.currentTimeMillis()
            val headers = CsvRfc4180Parser.parseSingleRecord(
                rawRow = batch.serializedHeaders,
                delimiter = ','
            ).orEmpty()
            val preview = headers.take(6).joinToString(" • ").ifBlank { batch.fileName }
            val existing = batch.matchedProfileId?.let { csvMappingProfileDao.getProfileById(it) }

            val profile = if (existing != null && existing.name.equals(cleanName, ignoreCase = true)) {
                existing.copy(
                    name = cleanName,
                    headerFingerprint = batch.headerFingerprint,
                    headerPreview = preview,
                    delimiterOption = batch.delimiterOption,
                    dateFormatOption = batch.dateFormatOption,
                    numberFormatOption = batch.numberFormatOption,
                    debitCreditConvention = batch.debitCreditConvention,
                    defaultAccountId = batch.defaultAccountId,
                    serializedColumnMappings = batch.serializedColumnMappings,
                    updatedAtEpochMillis = now,
                    lastUsedAtEpochMillis = now
                ).also { csvMappingProfileDao.updateProfile(it) }
            } else {
                CsvMappingProfileEntity(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    headerFingerprint = batch.headerFingerprint,
                    headerPreview = preview,
                    delimiterOption = batch.delimiterOption,
                    dateFormatOption = batch.dateFormatOption,
                    numberFormatOption = batch.numberFormatOption,
                    debitCreditConvention = batch.debitCreditConvention,
                    defaultAccountId = batch.defaultAccountId,
                    serializedColumnMappings = batch.serializedColumnMappings,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    lastUsedAtEpochMillis = now
                ).also { csvMappingProfileDao.insertProfile(it) }
            }

            csvImportStagingDao.updateBatch(
                batch.copy(
                    matchedProfileId = profile.id,
                    matchedProfileName = profile.name,
                    updatedAtEpochMillis = now
                )
            )
            profile
        }
    }

    suspend fun applyMappingProfileToBatch(
        stagingBatchId: String,
        profileId: String
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be updated.")
            }
            if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) {
                abortAction("Mapping profiles only apply to Generic External CSV imports.")
            }
            val rawCsv = batch.rawCsvContent
                ?: abortAction("Original CSV content is unavailable for re-parsing.")
            val profile = csvMappingProfileDao.getProfileById(profileId)
                ?: abortAction("Saved mapping profile not found.")

            val expectedHeaders = CsvRfc4180Parser.parseSingleRecord(batch.serializedHeaders, ',').orEmpty()
            val profileMappings = GenericCsvCodec.deserializeColumnMappings(profile.serializedColumnMappings)
            val parsed = when (
                val res = GenericCsvCodec.parseWithMappings(
                    rawCsvText = rawCsv,
                    delimiterOption = profile.delimiterOption,
                    columnMappings = profileMappings,
                    expectedHeaders = expectedHeaders.ifEmpty { null }
                )
            ) {
                is GenericCsvParseResult.Success -> res
                is GenericCsvParseResult.Failure -> abortAction(res.message)
            }

            val rawSampleRows = parsed.rows.take(20).map { row ->
                CsvRfc4180Parser.parseSingleRecord(row.rawCsvRow, parsed.resolvedDelimiter).orEmpty()
            }
            val validMappings = sanitizeMappedColumns(
                mappings = profileMappings.filterValues { it in parsed.headers.indices },
                headers = parsed.headers,
                sampleRows = rawSampleRows
            )
            val confidences = validMappings.keys.associateWith { 100 }
            val existingRowsByIndex = csvImportStagingDao.getRowsForBatch(stagingBatchId)
                .associateBy { it.rowIndex }

            val now = timeProvider.currentTimeMillis()
            val accounts = accountDao.getAllAccounts()
            val activeAccountIds = accounts.filter { !it.isArchived }.map { it.id }.toSet()
            val revalidatedDefaultAccountId = profile.defaultAccountId?.takeIf { it in activeAccountIds }
                ?: batch.defaultAccountId?.takeIf { it in activeAccountIds }

            val categories = categoryDao.observeAllCategories().first()
            val fallbackCurrency = primaryCurrencyStore.primaryCurrency.value

            val rebuilt = buildGenericRowsAndBatchMetadata(
                batchId = batch.id,
                fileName = batch.fileName,
                sourceUriString = batch.sourceUriString,
                rawCsvContent = rawCsv,
                parsed = parsed,
                delimiterOption = profile.delimiterOption,
                resolvedDelimiter = parsed.resolvedDelimiter,
                dateFormatOption = profile.dateFormatOption,
                numberFormatOption = profile.numberFormatOption,
                convention = profile.debitCreditConvention,
                defaultAccountId = revalidatedDefaultAccountId,
                columnMappings = validMappings,
                confidenceScores = confidences,
                matchedProfileId = profile.id,
                matchedProfileName = profile.name,
                createdAtEpochMillis = batch.createdAtEpochMillis,
                updatedAtEpochMillis = now,
                accounts = accounts,
                categories = categories,
                fallbackCurrency = fallbackCurrency,
                existingRowsByIndex = existingRowsByIndex
            )

            val revalidated = revalidateRowsInternal(
                batch = rebuilt.batch,
                rows = rebuilt.rows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvMappingProfileDao.updateProfile(profile.copy(lastUsedAtEpochMillis = now))
            csvImportStagingDao.deleteRowsForBatch(batch.id)
            csvImportStagingDao.insertRows(revalidated)
            csvImportStagingDao.updateBatch(rebuilt.batch)
        }
    }

    suspend fun deleteMappingProfile(profileId: String): CsvActionResult<Unit> {
        return executeActionAtomic {
            csvMappingProfileDao.deleteProfileById(profileId)
        }
    }

    suspend fun applyBulkResolutionToStagingBatch(
        request: BulkStagingResolutionRequest
    ): CsvActionResult<Int> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(request.stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be updated.")
            }

            val accounts = accountDao.getAllAccounts()
            val accountsById = accounts.associateBy { it.id }
            val activeAccountIds = accounts.filter { !it.isArchived }.map { it.id }.toSet()

            val categories = categoryDao.observeAllCategories().first()
            val categoriesById = categories.associateBy { it.id }

            val assignAccId = request.assignSourceAccountIdForUnresolved?.takeIf { it.isNotBlank() }
            if (assignAccId != null && assignAccId !in activeAccountIds) {
                abortAction("Selected Source Account is archived or does not exist.")
            }

            val expCat = request.defaultExpenseCategoryId?.takeIf { it.isNotBlank() }?.let { id ->
                val cat = categoriesById[id] ?: abortAction("Selected Expense category not found.")
                if (cat.isArchived) abortAction("Selected Expense category '${cat.name}' is archived.")
                if (cat.flowType != FlowType.EXPENSE) {
                    abortAction("Category '${cat.name}' is not an Expense category.")
                }
                cat
            }

            val incCat = request.defaultIncomeCategoryId?.takeIf { it.isNotBlank() }?.let { id ->
                val cat = categoriesById[id] ?: abortAction("Selected Income category not found.")
                if (cat.isArchived) abortAction("Selected Income category '${cat.name}' is archived.")
                if (cat.flowType != FlowType.INCOME) {
                    abortAction("Category '${cat.name}' is not an Income category.")
                }
                cat
            }

            val trimmedKeyword = request.keywordQuery.trim().lowercase(Locale.ROOT)
            val useKeywordRule = trimmedKeyword.isNotEmpty() && request.keywordAction != BulkKeywordAction.NONE

            val kwCategory = if (useKeywordRule && request.keywordAction == BulkKeywordAction.ASSIGN_CATEGORY) {
                val catId = request.keywordTargetCategoryId?.takeIf { it.isNotBlank() }
                    ?: abortAction("Select a target category for the keyword rule.")
                val cat = categoriesById[catId] ?: abortAction("Selected keyword category not found.")
                if (cat.isArchived) abortAction("Selected keyword category '${cat.name}' is archived.")
                cat
            } else {
                null
            }

            val kwDestAccountId = if (useKeywordRule && request.keywordAction == BulkKeywordAction.MARK_INTERNAL_TRANSFER) {
                val destId = request.keywordTargetDestinationAccountId?.takeIf { it.isNotBlank() }
                    ?: abortAction("Select a destination account to convert matching rows to Internal Transfer.")
                if (destId !in activeAccountIds) {
                    abortAction("Selected destination account is archived or does not exist.")
                }
                destId
            } else {
                null
            }

            val now = timeProvider.currentTimeMillis()
            var updatedBatch = batch

            if (request.unmapBogusSourceAccountColumn && batch.sourceFormat == ImportSourceFormat.GENERIC_CSV) {
                val mappings = GenericCsvCodec.deserializeColumnMappings(batch.serializedColumnMappings).toMutableMap()
                val confidences = GenericCsvCodec.deserializeConfidenceScores(batch.serializedColumnConfidences).toMutableMap()
                mappings.remove(CsvTargetField.SOURCE_ACCOUNT)
                confidences.remove(CsvTargetField.SOURCE_ACCOUNT)
                updatedBatch = updatedBatch.copy(
                    serializedColumnMappings = GenericCsvCodec.serializeColumnMappings(mappings),
                    serializedColumnConfidences = GenericCsvCodec.serializeConfidenceScores(confidences),
                    defaultAccountId = assignAccId ?: updatedBatch.defaultAccountId,
                    updatedAtEpochMillis = now
                )
            } else if (assignAccId != null && updatedBatch.defaultAccountId == null) {
                updatedBatch = updatedBatch.copy(
                    defaultAccountId = assignAccId,
                    updatedAtEpochMillis = now
                )
            } else {
                updatedBatch = updatedBatch.copy(updatedAtEpochMillis = now)
            }

            val existingRows = csvImportStagingDao.getRowsForBatch(batch.id)
            var modifiedCount = 0

            val updatedRows = existingRows.map { row ->
                if (row.isAlreadyImported) return@map row

                var working = row
                var changed = false

                if (request.unmapBogusSourceAccountColumn &&
                    (working.rawSourceAccountName != null || working.rawSourceAccountId != null)
                ) {
                    working = working.copy(
                        rawSourceAccountId = null,
                        rawSourceAccountName = null
                    )
                    changed = true
                }

                if (assignAccId != null) {
                    val srcMissingOrArchived = working.resolvedSourceAccountId == null ||
                        working.resolvedSourceAccountId !in activeAccountIds
                    if (srcMissingOrArchived) {
                        working = working.copy(
                            resolvedSourceAccountId = assignAccId,
                            rawSourceAccountId = null,
                            rawSourceAccountName = if (request.unmapBogusSourceAccountColumn) null else working.rawSourceAccountName
                        )
                        changed = true
                    }
                }

                if (useKeywordRule) {
                    val matchesKeyword =
                        working.note.lowercase(Locale.ROOT).contains(trimmedKeyword) ||
                            (working.rawCategoryName?.lowercase(Locale.ROOT)?.contains(trimmedKeyword) == true) ||
                            (working.rawSubcategoryName?.lowercase(Locale.ROOT)?.contains(trimmedKeyword) == true) ||
                            (working.rawBankReference?.lowercase(Locale.ROOT)?.contains(trimmedKeyword) == true)

                    if (matchesKeyword) {
                        when (request.keywordAction) {
                            BulkKeywordAction.EXCLUDE_ROWS -> {
                                if (working.isIncludedForCommit) {
                                    working = working.copy(isIncludedForCommit = false)
                                    changed = true
                                }
                            }
                            BulkKeywordAction.MARK_INTERNAL_TRANSFER -> {
                                val destId = kwDestAccountId!!
                                if (working.resolvedSourceAccountId == destId) {
                                    val accName = accountsById[destId]?.name ?: "selected account"
                                    abortAction("Cannot convert row #${working.rowIndex} to Internal Transfer because source and destination accounts are both '$accName'.")
                                }
                                working = working.copy(
                                    flowType = FlowType.INTERNAL_TRANSFER,
                                    resolvedDestinationAccountId = destId,
                                    resolvedCategoryId = null,
                                    isIncludedForCommit = true
                                )
                                changed = true
                            }
                            BulkKeywordAction.ASSIGN_CATEGORY -> {
                                val targetCat = kwCategory!!
                                if (working.flowType == targetCat.flowType) {
                                    working = working.copy(resolvedCategoryId = targetCat.id)
                                    changed = true
                                }
                            }
                            BulkKeywordAction.NONE -> Unit
                        }
                    }
                }

                if (working.isIncludedForCommit && working.resolvedCategoryId == null) {
                    when (working.flowType) {
                        FlowType.EXPENSE -> if (expCat != null) {
                            working = working.copy(resolvedCategoryId = expCat.id)
                            changed = true
                        }
                        FlowType.INCOME -> if (incCat != null) {
                            working = working.copy(resolvedCategoryId = incCat.id)
                            changed = true
                        }
                        else -> Unit
                    }
                }

                if (changed) modifiedCount++
                working
            }

            val revalidated = revalidateRowsInternal(
                batch = updatedBatch,
                rows = updatedRows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(updatedBatch)
            modifiedCount
        }
    }

    suspend fun revalidateStagingBatch(stagingBatchId: String): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be revalidated.")
            }

            val now = timeProvider.currentTimeMillis()
            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = rows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
        }
    }

    suspend fun updateStagingRowMapping(
        stagingBatchId: String,
        rowId: String,
        patch: StagingRowEditPatch
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be edited.")
            }

            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val target = rows.firstOrNull { it.id == rowId }
                ?: abortAction("Staging row not found.")

            val cleanedDestId = when (patch.flowType) {
                FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT ->
                    patch.destinationAccountId?.takeIf { it.isNotBlank() }
                else -> null
            }

            val cleanedCatId = when (patch.flowType) {
                FlowType.INCOME, FlowType.EXPENSE ->
                    patch.categoryId?.takeIf { it.isNotBlank() }
                else -> null
            }

            val updatedBankRef = patch.bankReference?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (patch.bankReference == null) target.resolvedBankReference else null

            val updatedTarget = target.copy(
                flowType = patch.flowType,
                amountMinorUnits = patch.amountMinorUnits,
                occurredDateEpochDay = patch.occurredDateEpochDay,
                resolvedSourceAccountId = patch.sourceAccountId?.takeIf { it.isNotBlank() },
                resolvedDestinationAccountId = cleanedDestId,
                resolvedCategoryId = cleanedCatId,
                note = patch.note.trim(),
                transferLinkId = patch.transferLinkId?.trim()?.takeIf { it.isNotEmpty() },
                resolvedBankReference = updatedBankRef,
                isWarningAcknowledged = false
            )

            val updatedList = rows.map { if (it.id == rowId) updatedTarget else it }
            val now = timeProvider.currentTimeMillis()
            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedList,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
        }
    }

    suspend fun acknowledgeWarningRow(
        stagingBatchId: String,
        rowId: String,
        acknowledged: Boolean
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be updated.")
            }
            val row = csvImportStagingDao.getRowById(rowId)
                ?: abortAction("Staging row not found.")
            if (row.stagingBatchId != stagingBatchId) {
                abortAction("Staging row does not belong to this batch.")
            }
            if (row.validationState != ImportRowValidationState.WARNING) {
                abortAction("Only Warning rows require acknowledgement.")
            }

            if (acknowledged) {
                val accountsById = accountDao.getAllAccounts().associateBy { it.id }
                val categoriesById = categoryDao.observeAllCategories().first().associateBy { it.id }
                val mappingError = checkRequiredMappingsPresentAndActive(row, accountsById, categoriesById)
                if (mappingError != null) {
                    abortAction(mappingError)
                }
            }

            val now = timeProvider.currentTimeMillis()
            csvImportStagingDao.updateRow(row.copy(isWarningAcknowledged = acknowledged))
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
        }
    }

    suspend fun acknowledgeAllEligibleWarnings(stagingBatchId: String): CsvActionResult<Int> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be updated.")
            }

            val accountsById = accountDao.getAllAccounts().associateBy { it.id }
            val categoriesById = categoryDao.observeAllCategories().first().associateBy { it.id }
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)

            var acknowledgedCount = 0
            val updated = rows.map { row ->
                if (!row.isAlreadyImported &&
                    row.isIncludedForCommit &&
                    row.validationState == ImportRowValidationState.WARNING &&
                    !row.isWarningAcknowledged &&
                    checkRequiredMappingsPresentAndActive(row, accountsById, categoriesById) == null
                ) {
                    acknowledgedCount++
                    row.copy(isWarningAcknowledged = true)
                } else {
                    row
                }
            }

            if (acknowledgedCount == 0) {
                val hasUnmapped = rows.any {
                    !it.isAlreadyImported &&
                        it.isIncludedForCommit &&
                        it.validationState == ImportRowValidationState.WARNING &&
                        !it.isWarningAcknowledged
                }
                if (hasUnmapped) {
                    abortAction("Remaining Warning rows are missing required account or category mappings and must be mapped manually first.")
                }
            }

            val now = timeProvider.currentTimeMillis()
            csvImportStagingDao.updateRows(updated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
            acknowledgedCount
        }
    }

    suspend fun setRowIncludedForCommit(
        stagingBatchId: String,
        rowId: String,
        included: Boolean
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Only active staging batches can be modified.")
            }

            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            if (rows.none { it.id == rowId }) {
                abortAction("Staging row not found.")
            }

            val updatedList = rows.map { row ->
                if (row.id == rowId) {
                    row.copy(isIncludedForCommit = included)
                } else {
                    row
                }
            }

            val now = timeProvider.currentTimeMillis()
            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedList,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )

            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
        }
    }

    suspend fun discardStagingBatch(stagingBatchId: String): CsvActionResult<Unit> {
        return executeActionAtomic {
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("Staging batch is not active.")
            }
            val now = timeProvider.currentTimeMillis()
            csvImportStagingDao.updateBatchStatus(
                stagingBatchId = stagingBatchId,
                status = ImportStagingBatchStatus.DISCARDED,
                committedBatchId = null,
                updatedAtEpochMillis = now
            )
        }
    }

    suspend fun commitStagingBatch(stagingBatchId: String): CsvActionResult<ImportBatchEntity> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("This staging batch has already been ${batch.status.displayName.lowercase()}.")
            }

            val accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()
            val currentRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = currentRows,
                accounts = accounts,
                categories = categories,
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)

            val includedNewRows = revalidated.filter { it.isIncludedForCommit && !it.isAlreadyImported }
            val skippedAlreadyImportedCount = revalidated.count { it.isAlreadyImported }

            val unresolvedErrors = includedNewRows.filter {
                it.validationState == ImportRowValidationState.ERROR
            }
            if (unresolvedErrors.isNotEmpty()) {
                abortAction(
                    "Cannot commit: ${unresolvedErrors.size} included row(s) have errors. Resolve or exclude Error rows before committing."
                )
            }

            val unacknowledgedWarnings = includedNewRows.filter {
                it.validationState == ImportRowValidationState.WARNING && !it.isWarningAcknowledged
            }
            if (unacknowledgedWarnings.isNotEmpty()) {
                abortAction(
                    "Cannot commit: ${unacknowledgedWarnings.size} included Warning row(s) require explicit review and acknowledgement."
                )
            }

            if (includedNewRows.isEmpty()) {
                val detail = if (skippedAlreadyImportedCount > 0) {
                    "All $skippedAlreadyImportedCount row(s) are already in your ledger (no new transactions to commit)."
                } else {
                    "No eligible rows are selected to commit."
                }
                abortAction(detail)
            }

            val committedIdsSet = includedNewRows.map { it.resolvedTransactionId }.toSet()
            for (row in includedNewRows) {
                val linkId = row.transferLinkId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val dbSiblings = transactionDao.getTransactionsByLinkedGroupId(linkId)
                val hasDbCounterpart = dbSiblings.any { it.id !in committedIdsSet }
                val hasBatchCounterpart = includedNewRows.any {
                    it.id != row.id && it.transferLinkId?.trim() == linkId
                }
                if (!hasDbCounterpart && !hasBatchCounterpart) {
                    abortAction(
                        "Cannot commit row ${row.rowIndex}: transferLinkId '$linkId' is missing its counterpart."
                    )
                }
            }

            val importBatchId = UUID.randomUUID().toString()
            val importBatch = ImportBatchEntity(
                id = importBatchId,
                stagingBatchId = stagingBatchId,
                fileName = batch.fileName,
                sourceFormat = batch.sourceFormat,
                committedAtEpochMillis = now,
                committedRowCount = includedNewRows.size,
                skippedAlreadyImportedCount = skippedAlreadyImportedCount,
                status = ImportBatchStatus.COMMITTED,
                undoneAtEpochMillis = null
            )
            importBatchDao.insertBatch(importBatch)

            val batchItems = mutableListOf<ImportBatchItemEntity>()
            val committedRowIdsToTxId = linkedMapOf<String, String>()
            val todayEpochDay = LedgerPostingPlanner.epochDayFromMillis(now)

            for (row in includedNewRows) {
                val flowType = row.flowType
                    ?: abortAction("Row ${row.rowIndex}: Flow type is missing.")
                val amountMinorUnits = row.amountMinorUnits
                    ?: abortAction("Row ${row.rowIndex}: Amount is missing.")
                val occurredDateEpochDay = row.occurredDateEpochDay
                    ?: abortAction("Row ${row.rowIndex}: Date is missing.")
                val sourceAccountId = row.resolvedSourceAccountId
                    ?: abortAction("Row ${row.rowIndex}: Source account is not mapped.")

                val sourceAccount = accountDao.getAccountById(sourceAccountId)
                    ?: abortAction("Row ${row.rowIndex}: Source account not found.")
                val destinationAccount = row.resolvedDestinationAccountId?.let { destId ->
                    accountDao.getAccountById(destId)
                        ?: abortAction("Row ${row.rowIndex}: Destination account not found.")
                }
                val category = row.resolvedCategoryId?.let { catId ->
                    categoryDao.getCategoryById(catId)
                        ?: abortAction("Row ${row.rowIndex}: Category not found.")
                }

                val safeOrigin = when (row.origin) {
                    TransactionOrigin.RECONCILIATION_ADJUSTMENT ->
                        abortAction("Row ${row.rowIndex}: Reconciliation adjustments cannot be imported.")
                    TransactionOrigin.RECURRING_CONFIRMED,
                    TransactionOrigin.STANDARD -> row.origin
                }

                val draft = TransactionDraft(
                    flowType = flowType,
                    amountMinorUnits = amountMinorUnits,
                    sourceAccountId = sourceAccount.id,
                    destinationAccountId = destinationAccount?.id,
                    categoryId = category?.id,
                    occurredDateEpochDay = occurredDateEpochDay,
                    note = row.note.trim(),
                    origin = safeOrigin,
                    linkedGroupId = row.transferLinkId?.trim()?.takeIf { it.isNotEmpty() },
                    recurringScheduleId = row.recurringScheduleId?.trim()?.takeIf { it.isNotEmpty() }
                )

                val createdAt = row.rawCreatedAtEpochMillis?.takeIf { it in 1L..now } ?: now
                val planned = when (
                    val planResult = LedgerPostingPlanner.planSingleTransaction(
                        transactionId = row.resolvedTransactionId,
                        draft = draft,
                        sourceAccount = sourceAccount,
                        destinationAccount = destinationAccount,
                        category = category,
                        nowEpochMillis = now,
                        createdAtEpochMillis = createdAt,
                        maxOccurredDateEpochDay = todayEpochDay,
                        importBatchId = importBatchId,
                        modifiedAfterImport = false,
                        externalReference = row.resolvedBankReference
                    )
                ) {
                    is AccountingResult.Success -> planResult.value
                    is AccountingResult.Failure ->
                        abortAction("Row ${row.rowIndex}: ${planResult.error.message}")
                }

                transactionDao.insertTransaction(planned.transaction)
                ledgerEntryDao.insertEntries(planned.ledgerEntries)
                for ((accountId, delta) in planned.accountBalanceDeltas) {
                    if (delta != 0L) {
                        accountDao.applyBalanceDelta(accountId, delta, now)
                    }
                }

                batchItems.add(
                    ImportBatchItemEntity(
                        id = UUID.randomUUID().toString(),
                        batchId = importBatchId,
                        transactionId = planned.transaction.id,
                        snapshotFlowType = planned.transaction.flowType,
                        snapshotAmountMinorUnits = planned.transaction.amountMinorUnits,
                        snapshotSourceAccountId = planned.transaction.sourceAccountId,
                        snapshotDestinationAccountId = planned.transaction.destinationAccountId,
                        snapshotCategoryId = planned.transaction.categoryId,
                        snapshotOccurredDateEpochDay = planned.transaction.occurredDateEpochDay,
                        snapshotNote = planned.transaction.note,
                        snapshotLinkedGroupId = planned.transaction.linkedGroupId,
                        committedUpdatedAtEpochMillis = planned.transaction.updatedAtEpochMillis,
                        snapshotExternalReference = planned.transaction.externalReference
                    )
                )
                committedRowIdsToTxId[row.id] = planned.transaction.id
            }

            importBatchDao.insertItems(batchItems)

            val updatedStagingRows = revalidated.map { row ->
                val txId = committedRowIdsToTxId[row.id]
                if (txId != null) row.copy(committedTransactionId = txId) else row
            }
            csvImportStagingDao.updateRows(updatedStagingRows)

            csvImportStagingDao.updateBatchStatus(
                stagingBatchId = stagingBatchId,
                status = ImportStagingBatchStatus.COMMITTED,
                committedBatchId = importBatchId,
                updatedAtEpochMillis = now
            )

            importBatch
        }
    }

    suspend fun evaluateBatchUndoEligibility(batchId: String): ImportBatchUndoEvaluation {
        return transactionRunner.runInTransaction {
            evaluateBatchUndoEligibilityInternal(batchId)
        }
    }

    suspend fun undoImportBatch(batchId: String): CsvUndoResult {
        return transactionRunner.runInTransaction {
            val evaluation = evaluateBatchUndoEligibilityInternal(batchId)
            val batch = evaluation.batch
            if (!evaluation.isEligible || batch == null) {
                return@runInTransaction CsvUndoResult.Blocked(
                    summaryMessage = evaluation.summaryMessage,
                    blockingRecords = evaluation.blockingRecords
                )
            }

            val now = timeProvider.currentTimeMillis()
            val batchItems = importBatchDao.getItemsForBatch(batchId)
            val transactions = batchItems.map { item ->
                transactionDao.getTransactionById(item.transactionId)
                    ?: return@runInTransaction CsvUndoResult.Blocked(
                        summaryMessage = "Transaction ${item.transactionId} disappeared before undo.",
                        blockingRecords = listOf(
                            UndoBlockingRecord(
                                recordId = item.transactionId,
                                recordType = "Missing Transaction",
                                summary = item.snapshotFlowType.displayName,
                                reason = "Transaction no longer exists in ledger."
                            )
                        )
                    )
            }

            val allAccountsById = accountDao.getAllAccounts().associateBy { it.id }

            for (tx in transactions) {
                val entries = ledgerEntryDao.getEntriesForTransaction(tx.id)
                val reversalResult = LedgerPostingPlanner.computeReversalDeltas(entries, allAccountsById)
                if (reversalResult is AccountingResult.Failure) {
                    return@runInTransaction CsvUndoResult.Blocked(
                        summaryMessage = reversalResult.error.message,
                        blockingRecords = listOf(
                            UndoBlockingRecord(
                                recordId = tx.id,
                                recordType = "Transaction",
                                summary = tx.note.ifBlank { tx.flowType.displayName },
                                reason = reversalResult.error.message
                            )
                        )
                    )
                }

                val deltas = (reversalResult as AccountingResult.Success).value
                for ((accountId, delta) in deltas) {
                    if (delta != 0L) {
                        accountDao.applyBalanceDelta(accountId, delta, now)
                    }
                }
                transactionDao.deleteTransactionById(tx.id)
            }

            importBatchDao.markBatchUndone(batchId = batch.id, undoneAtEpochMillis = now)
            val undoneBatch = importBatchDao.getBatchById(batch.id)
                ?: batch.copy(status = ImportBatchStatus.UNDONE, undoneAtEpochMillis = now)

            CsvUndoResult.Success(
                undoneBatch = undoneBatch,
                revertedTransactionCount = transactions.size
            )
        }
    }

    private suspend fun evaluateBatchUndoEligibilityInternal(
        batchId: String
    ): ImportBatchUndoEvaluation {
        val batch = importBatchDao.getBatchById(batchId)
            ?: return ImportBatchUndoEvaluation(
                batch = null,
                isEligible = false,
                blockingRecords = emptyList(),
                summaryMessage = "Import batch not found."
            )

        if (batch.status != ImportBatchStatus.COMMITTED) {
            return ImportBatchUndoEvaluation(
                batch = batch,
                isEligible = false,
                blockingRecords = listOf(
                    UndoBlockingRecord(
                        recordId = batch.id,
                        recordType = "Import Batch",
                        summary = batch.fileName,
                        reason = "This batch was already undone."
                    )
                ),
                summaryMessage = "This import batch has already been undone."
            )
        }

        val batchItems = importBatchDao.getItemsForBatch(batch.id)
        if (batchItems.isEmpty()) {
            return ImportBatchUndoEvaluation(
                batch = batch,
                isEligible = false,
                blockingRecords = listOf(
                    UndoBlockingRecord(
                        recordId = batch.id,
                        recordType = "Import Batch",
                        summary = batch.fileName,
                        reason = "No tracked import items exist for this batch."
                    )
                ),
                summaryMessage = "Cannot undo batch: no tracked transaction items found."
            )
        }

        val blockingRecords = mutableListOf<UndoBlockingRecord>()
        val batchTxIds = batchItems.map { it.transactionId }.toSet()
        val allTransactions = transactionDao.getAllTransactions()
        val allTransactionsById = allTransactions.associateBy { it.id }
        val allAccountsById = accountDao.getAllAccounts().associateBy { it.id }

        val untaggedInBatch = allTransactions.filter {
            it.importBatchId == batch.id && it.id !in batchTxIds
        }
        for (extraTx in untaggedInBatch) {
            blockingRecords.add(
                UndoBlockingRecord(
                    recordId = extraTx.id,
                    recordType = "External Batch Reference",
                    summary = extraTx.note.ifBlank { extraTx.flowType.displayName },
                    reason = "Transaction is associated with this batch but missing from the batch audit snapshot."
                )
            )
        }

        val touchedAccountIds = linkedSetOf<String>()
        val cumulativeReversalDeltaByAccount = linkedMapOf<String, Long>()
        val presentBatchTransactions = mutableListOf<TransactionEntity>()

        for (item in batchItems) {
            val tx = allTransactionsById[item.transactionId]
            if (tx == null) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = item.transactionId,
                        recordType = "Deleted Transaction",
                        summary = "${item.snapshotFlowType.displayName}: ${item.snapshotNote.ifBlank { "No note" }}",
                        reason = "Transaction was manually deleted after import."
                    )
                )
                continue
            }

            presentBatchTransactions.add(tx)
            touchedAccountIds.add(tx.sourceAccountId)
            tx.destinationAccountId?.let { touchedAccountIds.add(it) }

            val snapshotDiffs = findSnapshotDrift(tx, item)
            if (tx.modifiedAfterImport ||
                tx.updatedAtEpochMillis > batch.committedAtEpochMillis ||
                tx.updatedAtEpochMillis > item.committedUpdatedAtEpochMillis ||
                snapshotDiffs.isNotEmpty()
            ) {
                val detail = if (snapshotDiffs.isNotEmpty()) {
                    "Modified after import (${snapshotDiffs.joinToString()})."
                } else {
                    "Edited after import."
                }
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = tx.id,
                        recordType = "Edited Transaction",
                        summary = tx.note.ifBlank { tx.flowType.displayName },
                        reason = detail
                    )
                )
            }

            if (tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = tx.id,
                        recordType = "Reconciliation Transaction",
                        summary = tx.note.ifBlank { "Reconciliation Adjustment" },
                        reason = "Reconciliation adjustments are immutable audit records."
                    )
                )
            }

            val adjRec = reconciliationDao.getReconciliationByAdjustmentTransactionId(tx.id)
            if (adjRec != null) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = adjRec.id,
                        recordType = "Reconciliation Record",
                        summary = "Reconciliation on ${LocalDate.ofEpochDay(adjRec.effectiveDateEpochDay)}",
                        reason = "Transaction is directly referenced by reconciliation record ${adjRec.id}."
                    )
                )
            }

            val txGroupId = tx.linkedGroupId
            if (txGroupId != null) {
                val externalSiblings = allTransactions.filter {
                    it.id !in batchTxIds && (it.linkedGroupId == txGroupId || it.linkedGroupId == tx.id)
                }
                for (sibling in externalSiblings) {
                    blockingRecords.add(
                        UndoBlockingRecord(
                            recordId = sibling.id,
                            recordType = "Linked Transaction",
                            summary = sibling.note.ifBlank { sibling.flowType.displayName },
                            reason = "Transaction is linked to external operation '${sibling.id}' outside this batch."
                        )
                    )
                }

                val missingGroupMembers = batchItems.filter {
                    it.snapshotLinkedGroupId == txGroupId && allTransactionsById[it.transactionId] == null
                }
                if (missingGroupMembers.isNotEmpty()) {
                    blockingRecords.add(
                        UndoBlockingRecord(
                            recordId = tx.id,
                            recordType = "Broken Link Group",
                            summary = tx.note.ifBlank { tx.flowType.displayName },
                            reason = "Linked pair transaction(s) in group '$txGroupId' were deleted."
                        )
                    )
                }
            }

            val referencingExternal = allTransactions.filter {
                it.id !in batchTxIds && it.linkedGroupId == tx.id
            }
            for (ext in referencingExternal) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = ext.id,
                        recordType = "Dependent Linked Record",
                        summary = ext.note.ifBlank { ext.flowType.displayName },
                        reason = "External transaction '${ext.id}' links to imported transaction '${tx.id}'."
                    )
                )
            }

            val entries = ledgerEntryDao.getEntriesForTransaction(tx.id)
            val reversal = LedgerPostingPlanner.computeReversalDeltas(entries, allAccountsById)
            when (reversal) {
                is AccountingResult.Failure -> {
                    blockingRecords.add(
                        UndoBlockingRecord(
                            recordId = tx.id,
                            recordType = "Ledger Entry Error",
                            summary = tx.note.ifBlank { tx.flowType.displayName },
                            reason = reversal.error.message
                        )
                    )
                }
                is AccountingResult.Success -> {
                    for ((accId, delta) in reversal.value) {
                        touchedAccountIds.add(accId)
                        val prev = cumulativeReversalDeltaByAccount[accId] ?: 0L
                        cumulativeReversalDeltaByAccount[accId] = try {
                            java.lang.Math.addExact(prev, delta)
                        } catch (_: ArithmeticException) {
                            blockingRecords.add(
                                UndoBlockingRecord(
                                    recordId = accId,
                                    recordType = "Account Overflow",
                                    summary = allAccountsById[accId]?.name ?: accId,
                                    reason = "Reversal balance calculation overflowed."
                                )
                            )
                            prev
                        }
                    }
                }
            }
        }

        for (accountId in touchedAccountIds) {
            val account = allAccountsById[accountId]
            if (account == null) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = accountId,
                        recordType = "Missing Account",
                        summary = accountId,
                        reason = "Referenced account no longer exists."
                    )
                )
                continue
            }

            if (account.isArchived) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = account.id,
                        recordType = "Archived Account",
                        summary = account.name,
                        reason = "Account '${account.name}' is archived; unarchive before modifying ledger history."
                    )
                )
            }

            val latestActiveRec = reconciliationDao.getLatestActiveReconciliationForAccount(account.id)
            if (latestActiveRec != null && latestActiveRec.reconciledAtEpochMillis >= batch.committedAtEpochMillis) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = latestActiveRec.id,
                        recordType = "Post-Import Reconciliation",
                        summary = "${account.name} reconciled ${LocalDate.ofEpochDay(latestActiveRec.effectiveDateEpochDay)}",
                        reason = "Account '${account.name}' was reconciled after this import batch was committed."
                    )
                )
            }

            val reversalDelta = cumulativeReversalDeltaByAccount[account.id] ?: 0L
            val projectedBalance = try {
                java.lang.Math.addExact(account.currentBalanceMinorUnits, reversalDelta)
            } catch (_: ArithmeticException) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        recordId = account.id,
                        recordType = "Account Overflow",
                        summary = account.name,
                        reason = "Projected reversal balance overflows 64-bit integer."
                    )
                )
                0L
            }

            if (projectedBalance < 0L) {
                val laterDependentTxs = allTransactions.filter { tx ->
                    tx.id !in batchTxIds &&
                        tx.createdAtEpochMillis >= batch.committedAtEpochMillis &&
                        (tx.sourceAccountId == account.id || tx.destinationAccountId == account.id)
                }
                if (laterDependentTxs.isEmpty()) {
                    blockingRecords.add(
                        UndoBlockingRecord(
                            recordId = account.id,
                            recordType = "Balance Dependency",
                            summary = account.name,
                            reason = "Reversing this batch would drive '${account.name}' below zero."
                        )
                    )
                } else {
                    for (depTx in laterDependentTxs) {
                        blockingRecords.add(
                            UndoBlockingRecord(
                                recordId = depTx.id,
                                recordType = "Later Dependent Transaction",
                                summary = "${account.name}: ${depTx.note.ifBlank { depTx.flowType.displayName }}",
                                reason = "Subsequent activity on '${account.name}' depends on funds imported in this batch (undo would leave balance negative)."
                            )
                        )
                    }
                }
            }
        }

        val uniqueBlocking = blockingRecords.distinctBy { "${it.recordType}:${it.recordId}:${it.reason}" }
        val isEligible = uniqueBlocking.isEmpty()
        val summaryMessage = if (isEligible) {
            "All ${presentBatchTransactions.size} transaction(s) in '${batch.fileName}' can be safely undone atomically."
        } else {
            "Undo blocked (${uniqueBlocking.size} issue${if (uniqueBlocking.size == 1) "" else "s"}). No changes were made."
        }

        return ImportBatchUndoEvaluation(
            batch = batch,
            isEligible = isEligible,
            blockingRecords = uniqueBlocking,
            summaryMessage = summaryMessage
        )
    }

    private suspend fun loadFilteredTransactions(filter: CsvExportFilter): List<TransactionEntity> {
        val base = if (filter.startEpochDay != null && filter.endEpochDay != null) {
            val minDay = minOf(filter.startEpochDay, filter.endEpochDay)
            val maxDay = maxOf(filter.startEpochDay, filter.endEpochDay)
            transactionDao.getTransactionsInDateRange(minDay, maxDay)
        } else {
            transactionDao.getAllTransactions()
        }

        return base.filter { tx ->
            val matchesStart = filter.startEpochDay?.let { tx.occurredDateEpochDay >= it } ?: true
            val matchesEnd = filter.endEpochDay?.let { tx.occurredDateEpochDay <= it } ?: true
            val matchesAccount = filter.accountId?.let { accId ->
                tx.sourceAccountId == accId || tx.destinationAccountId == accId
            } ?: true
            val matchesFlow = filter.flowType?.let { tx.flowType == it } ?: true
            matchesStart && matchesEnd && matchesAccount && matchesFlow
        }
    }

    private data class BuiltGenericBatchResult(
        val batch: CsvImportStagingBatchEntity,
        val rows: List<CsvImportStagingRowEntity>
    )

    private fun buildGenericRowsAndBatchMetadata(
        batchId: String,
        fileName: String,
        sourceUriString: String?,
        rawCsvContent: String,
        parsed: GenericCsvParseResult.Success,
        delimiterOption: CsvDelimiterOption,
        resolvedDelimiter: Char,
        dateFormatOption: CsvDateFormatOption,
        numberFormatOption: CsvNumberFormatOption,
        convention: CsvDebitCreditConvention,
        defaultAccountId: String?,
        columnMappings: Map<CsvTargetField, Int>,
        confidenceScores: Map<CsvTargetField, Int>,
        matchedProfileId: String?,
        matchedProfileName: String?,
        createdAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        fallbackCurrency: SupportedCurrency,
        existingRowsByIndex: Map<Int, CsvImportStagingRowEntity> = emptyMap(),
        defaultExpenseCategoryId: String? = null,
        defaultIncomeCategoryId: String? = null
    ): BuiltGenericBatchResult {
        val dateDetection = if (dateFormatOption == CsvDateFormatOption.AUTO) {
            GenericCsvCodec.detectDateFormat(parsed.rows.map { it.rawDate })
        } else {
            null
        }
        val effectiveDateFormat = dateDetection?.resolvedFormat ?: dateFormatOption
        val isDateAmbiguous = dateDetection?.isAmbiguous ?: false

        val numberSamples = parsed.rows.flatMap { row ->
            listOf(row.rawAmount, row.rawDebit, row.rawCredit)
                .filter { !GenericCsvCodec.isEmptyAmountPlaceholder(it) }
        }
        val effectiveNumberFormat = if (numberFormatOption == CsvNumberFormatOption.AUTO) {
            GenericCsvCodec.detectNumberFormat(numberSamples)
        } else {
            numberFormatOption
        }

        val accountsById = accounts.associateBy { it.id }
        val activeAccountsByLowerName = accounts
            .filter { !it.isArchived }
            .groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val allAccountsByLowerName = accounts.groupBy { it.name.trim().lowercase(Locale.ROOT) }

        val batch = CsvImportStagingBatchEntity(
            id = batchId,
            fileName = fileName,
            sourceUriString = sourceUriString,
            sourceFormat = ImportSourceFormat.GENERIC_CSV,
            schemaVersion = null,
            detectedDelimiter = resolvedDelimiter.toString(),
            serializedHeaders = CsvRfc4180Writer.encodeRow(parsed.headers),
            status = ImportStagingBatchStatus.STAGING,
            committedBatchId = null,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
            rawCsvContent = rawCsvContent,
            headerFingerprint = parsed.headerFingerprint,
            matchedProfileId = matchedProfileId,
            matchedProfileName = matchedProfileName,
            delimiterOption = delimiterOption,
            dateFormatOption = dateFormatOption,
            resolvedDateFormatName = effectiveDateFormat.name,
            isDateFormatAmbiguous = isDateAmbiguous,
            numberFormatOption = numberFormatOption,
            resolvedNumberFormatName = effectiveNumberFormat.name,
            debitCreditConvention = convention,
            defaultAccountId = defaultAccountId,
            serializedColumnMappings = GenericCsvCodec.serializeColumnMappings(columnMappings),
            serializedColumnConfidences = GenericCsvCodec.serializeConfidenceScores(confidenceScores)
        )

        val rows = parsed.rows.map { rawRow ->
            buildInitialGenericStagingRow(
                stagingBatchId = batchId,
                rawRow = rawRow,
                effectiveDateFormat = effectiveDateFormat,
                effectiveNumberFormat = effectiveNumberFormat,
                convention = convention,
                defaultAccountId = defaultAccountId,
                accountsById = accountsById,
                activeAccountsByLowerName = activeAccountsByLowerName,
                allAccountsByLowerName = allAccountsByLowerName,
                categories = categories,
                fallbackCurrency = fallbackCurrency,
                existingRow = existingRowsByIndex[rawRow.dataRowIndex],
                defaultExpenseCategoryId = defaultExpenseCategoryId,
                defaultIncomeCategoryId = defaultIncomeCategoryId
            )
        }

        return BuiltGenericBatchResult(batch = batch, rows = rows)
    }

    private fun buildInitialGenericStagingRow(
        stagingBatchId: String,
        rawRow: GenericCsvParsedRow,
        effectiveDateFormat: CsvDateFormatOption,
        effectiveNumberFormat: CsvNumberFormatOption,
        convention: CsvDebitCreditConvention,
        defaultAccountId: String?,
        accountsById: Map<String, AccountEntity>,
        activeAccountsByLowerName: Map<String, List<AccountEntity>>,
        allAccountsByLowerName: Map<String, List<AccountEntity>>,
        categories: List<CategoryEntity>,
        fallbackCurrency: SupportedCurrency,
        existingRow: CsvImportStagingRowEntity?,
        defaultExpenseCategoryId: String? = null,
        defaultIncomeCategoryId: String? = null
    ): CsvImportStagingRowEntity {
        val explicitRawAccount = rawRow.rawSourceAccount.trim()
        val resolvedSource = if (explicitRawAccount.isNotEmpty() &&
            !GenericCsvCodec.isEmptyAmountPlaceholder(explicitRawAccount)
        ) {
            resolveAccountId(
                rawId = explicitRawAccount,
                rawName = explicitRawAccount,
                accountsById = accountsById,
                activeByLowerName = activeAccountsByLowerName,
                allByLowerName = allAccountsByLowerName
            )
        } else {
            defaultAccountId?.takeIf { accountsById.containsKey(it) }
        }

        val sourceCurrency = resolvedSource?.let { accountsById[it]?.currencyCode }
        val explicitCurrency = rawRow.rawCurrency.trim().takeIf { it.isNotEmpty() }?.let { code ->
            SupportedCurrency.entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
        }
        val parsingCurrency = explicitCurrency
            ?: SupportedCurrency.fromCodeOrDefault(sourceCurrency ?: fallbackCurrency.code)

        val flowAndAmount = GenericCsvCodec.resolveFlowAndAmount(
            convention = convention,
            rawAmount = rawRow.rawAmount,
            rawDebit = rawRow.rawDebit,
            rawCredit = rawRow.rawCredit,
            rawFlowType = rawRow.rawFlowType,
            numberFormat = effectiveNumberFormat,
            currency = parsingCurrency
        )
        val parsedFlowType = flowAndAmount.flowType
        val parsedAmount = flowAndAmount.positiveAmountMinorUnits
        val parsedEpochDay = GenericCsvCodec.parseRegionalDate(rawRow.rawDate, effectiveDateFormat)

        val resolvedDest = if (
            parsedFlowType == FlowType.INTERNAL_TRANSFER ||
            parsedFlowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
        ) {
            resolveAccountId(
                rawId = rawRow.rawDestinationAccount,
                rawName = rawRow.rawDestinationAccount,
                accountsById = accountsById,
                activeByLowerName = activeAccountsByLowerName,
                allByLowerName = allAccountsByLowerName
            )?.takeIf { it != resolvedSource }
        } else {
            null
        }

        val categoriesById = categories.associateBy { it.id }
        val hasCsvCategoryHint = rawRow.rawCategory.isNotBlank() || rawRow.rawSubcategory.isNotBlank()
        val resolvedCategory = if (
            parsedFlowType == FlowType.INCOME || parsedFlowType == FlowType.EXPENSE
        ) {
            val matchedFromCsv = resolveCategoryId(
                rawCategoryId = rawRow.rawCategory,
                rawCategoryName = rawRow.rawCategory,
                rawSubcategoryId = rawRow.rawSubcategory,
                rawSubcategoryName = rawRow.rawSubcategory,
                expectedFlowType = parsedFlowType,
                categories = categories,
                categoriesById = categoriesById
            )
            matchedFromCsv ?: if (!hasCsvCategoryHint) {
                when (parsedFlowType) {
                    FlowType.EXPENSE -> defaultExpenseCategoryId
                    FlowType.INCOME -> defaultIncomeCategoryId
                    else -> null
                }
            } else {
                null
            }
        } else {
            null
        }

        val rawAmountDisplay = when {
            !GenericCsvCodec.isEmptyAmountPlaceholder(rawRow.rawAmount) -> rawRow.rawAmount
            !GenericCsvCodec.isEmptyAmountPlaceholder(rawRow.rawDebit) ||
                !GenericCsvCodec.isEmptyAmountPlaceholder(rawRow.rawCredit) ->
                listOfNotNull(
                    rawRow.rawDebit.takeIf { !GenericCsvCodec.isEmptyAmountPlaceholder(it) }?.let { "DR $it" },
                    rawRow.rawCredit.takeIf { !GenericCsvCodec.isEmptyAmountPlaceholder(it) }?.let { "CR $it" }
                ).joinToString(" / ")
            else -> ""
        }

        val bankRef = rawRow.rawBankReference.trim()
            .takeIf { !GenericCsvCodec.isEmptyAmountPlaceholder(it) }

        return CsvImportStagingRowEntity(
            id = existingRow?.id ?: UUID.randomUUID().toString(),
            stagingBatchId = stagingBatchId,
            rowIndex = rawRow.dataRowIndex,
            rawCsvRow = rawRow.rawCsvRow,
            rawSchemaVersion = null,
            rawTransactionId = null,
            rawFlowType = rawRow.rawFlowType.ifBlank { null },
            rawAmountMinorUnits = rawAmountDisplay.ifBlank { null },
            rawCurrencyCode = rawRow.rawCurrency.ifBlank { null },
            rawOccurredDate = rawRow.rawDate.ifBlank { null },
            rawSourceAccountId = null,
            rawSourceAccountName = explicitRawAccount.takeIf {
                it.isNotEmpty() && !GenericCsvCodec.isEmptyAmountPlaceholder(it)
            },
            rawDestinationAccountId = null,
            rawDestinationAccountName = rawRow.rawDestinationAccount.ifBlank { null },
            rawCategoryId = null,
            rawCategoryName = rawRow.rawCategory.ifBlank { null },
            rawSubcategoryId = null,
            rawSubcategoryName = rawRow.rawSubcategory.ifBlank { null },
            rawNote = rawRow.rawDescription,
            rawOrigin = TransactionOrigin.STANDARD.name,
            rawTransferLinkId = null,
            rawRecurringScheduleId = null,
            rawReconciliationDirection = null,
            rawCreatedAtEpochMillis = null,
            rawUpdatedAtEpochMillis = null,
            resolvedTransactionId = existingRow?.resolvedTransactionId ?: UUID.randomUUID().toString(),
            flowType = parsedFlowType,
            amountMinorUnits = parsedAmount,
            occurredDateEpochDay = parsedEpochDay,
            resolvedSourceAccountId = resolvedSource,
            resolvedDestinationAccountId = resolvedDest,
            resolvedCategoryId = resolvedCategory,
            note = rawRow.rawDescription.trim(),
            origin = TransactionOrigin.STANDARD,
            transferLinkId = null,
            recurringScheduleId = null,
            validationState = ImportRowValidationState.ERROR,
            isAlreadyImported = false,
            validationMessages = flowAndAmount.errorMessage.orEmpty(),
            isWarningAcknowledged = false,
            isIncludedForCommit = existingRow?.isIncludedForCommit ?: true,
            committedTransactionId = null,
            rawBankReference = bankRef,
            resolvedBankReference = bankRef,
            duplicateMatchTier = null,
            duplicateEvidenceSummary = null
        )
    }

    private fun buildInitialNativeStagingRow(
        stagingBatchId: String,
        rawRow: NativeCsvParsedRow,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): CsvImportStagingRowEntity {
        val parsedFlowType = parseEnumIgnoreCase<FlowType>(rawRow.flowType)
        val parsedAmount = rawRow.amountMinorUnits.toLongOrNull()
        val parsedEpochDay = parseIsoDateEpochDay(rawRow.occurredDate)
        val parsedOrigin = parseEnumIgnoreCase<TransactionOrigin>(rawRow.origin)
            ?: TransactionOrigin.STANDARD
        val parsedCreatedAt = rawRow.createdAtEpochMillis.toLongOrNull()
        val parsedUpdatedAt = rawRow.updatedAtEpochMillis.toLongOrNull()
        val resolvedTxId = rawRow.transactionId.trim().ifBlank { UUID.randomUUID().toString() }

        val accountsById = accounts.associateBy { it.id }
        val activeAccountsByLowerName = accounts
            .filter { !it.isArchived }
            .groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val allAccountsByLowerName = accounts.groupBy { it.name.trim().lowercase(Locale.ROOT) }

        val resolvedSource = resolveAccountId(
            rawId = rawRow.sourceAccountId,
            rawName = rawRow.sourceAccountName,
            accountsById = accountsById,
            activeByLowerName = activeAccountsByLowerName,
            allByLowerName = allAccountsByLowerName
        )

        val resolvedDest = if (
            parsedFlowType == FlowType.INTERNAL_TRANSFER ||
            parsedFlowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
        ) {
            resolveAccountId(
                rawId = rawRow.destinationAccountId,
                rawName = rawRow.destinationAccountName,
                accountsById = accountsById,
                activeByLowerName = activeAccountsByLowerName,
                allByLowerName = allAccountsByLowerName
            )
        } else {
            rawRow.destinationAccountId.takeIf { it.isNotBlank() }?.let { accountsById[it]?.id }
        }

        val categoriesById = categories.associateBy { it.id }
        val resolvedCategory = if (
            parsedFlowType == FlowType.INCOME || parsedFlowType == FlowType.EXPENSE
        ) {
            resolveCategoryId(
                rawCategoryId = rawRow.categoryId,
                rawCategoryName = rawRow.categoryName,
                rawSubcategoryId = rawRow.subcategoryId,
                rawSubcategoryName = rawRow.subcategoryName,
                expectedFlowType = parsedFlowType,
                categories = categories,
                categoriesById = categoriesById
            )
        } else {
            rawRow.subcategoryId.takeIf { it.isNotBlank() }?.let { categoriesById[it]?.id }
                ?: rawRow.categoryId.takeIf { it.isNotBlank() }?.let { categoriesById[it]?.id }
        }

        return CsvImportStagingRowEntity(
            id = UUID.randomUUID().toString(),
            stagingBatchId = stagingBatchId,
            rowIndex = rawRow.dataRowIndex,
            rawCsvRow = rawRow.rawCsvRow,
            rawSchemaVersion = rawRow.schemaVersion.ifBlank { null },
            rawTransactionId = rawRow.transactionId.ifBlank { null },
            rawFlowType = rawRow.flowType.ifBlank { null },
            rawAmountMinorUnits = rawRow.amountMinorUnits.ifBlank { null },
            rawCurrencyCode = rawRow.currencyCode.ifBlank { null },
            rawOccurredDate = rawRow.occurredDate.ifBlank { null },
            rawSourceAccountId = rawRow.sourceAccountId.ifBlank { null },
            rawSourceAccountName = rawRow.sourceAccountName.ifBlank { null },
            rawDestinationAccountId = rawRow.destinationAccountId.ifBlank { null },
            rawDestinationAccountName = rawRow.destinationAccountName.ifBlank { null },
            rawCategoryId = rawRow.categoryId.ifBlank { null },
            rawCategoryName = rawRow.categoryName.ifBlank { null },
            rawSubcategoryId = rawRow.subcategoryId.ifBlank { null },
            rawSubcategoryName = rawRow.subcategoryName.ifBlank { null },
            rawNote = rawRow.note,
            rawOrigin = rawRow.origin.ifBlank { null },
            rawTransferLinkId = rawRow.transferLinkId.ifBlank { null },
            rawRecurringScheduleId = rawRow.recurringScheduleId.ifBlank { null },
            rawReconciliationDirection = rawRow.reconciliationAccountDirection.ifBlank { null },
            rawCreatedAtEpochMillis = parsedCreatedAt,
            rawUpdatedAtEpochMillis = parsedUpdatedAt,
            resolvedTransactionId = resolvedTxId,
            flowType = parsedFlowType,
            amountMinorUnits = parsedAmount,
            occurredDateEpochDay = parsedEpochDay,
            resolvedSourceAccountId = resolvedSource,
            resolvedDestinationAccountId = resolvedDest,
            resolvedCategoryId = resolvedCategory,
            note = rawRow.note.trim(),
            origin = parsedOrigin,
            transferLinkId = rawRow.transferLinkId.ifBlank { null },
            recurringScheduleId = rawRow.recurringScheduleId.ifBlank { null },
            validationState = ImportRowValidationState.ERROR,
            isAlreadyImported = false,
            validationMessages = "",
            isWarningAcknowledged = false,
            isIncludedForCommit = true,
            committedTransactionId = null
        )
    }

    private suspend fun revalidateRowsInternal(
        batch: CsvImportStagingBatchEntity,
        rows: List<CsvImportStagingRowEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        nowEpochMillis: Long
    ): List<CsvImportStagingRowEntity> {
        val todayEpochDay = LedgerPostingPlanner.epochDayFromMillis(nowEpochMillis)
        val accountsById = accounts.associateBy { it.id }
        val activeAccountsByLowerName = accounts
            .filter { !it.isArchived }
            .groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val allAccountsByLowerName = accounts.groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val categoriesById = categories.associateBy { it.id }

        val allDbTransactions = transactionDao.getAllTransactions()
        val dbById = allDbTransactions.associateBy { it.id }
        val dbByExtRef = allDbTransactions
            .filter { !it.externalReference.isNullOrBlank() }
            .groupBy { it.externalReference!!.trim().lowercase(Locale.ROOT) }

        val txIdOccurrences = rows.groupingBy { it.resolvedTransactionId.trim() }.eachCount()
        val bankRefOccurrences = rows
            .mapNotNull { it.resolvedBankReference?.trim()?.takeIf { r -> r.isNotEmpty() }?.lowercase(Locale.ROOT) }
            .groupingBy { it }
            .eachCount()

        val exactSigIndices = linkedMapOf<String, Int>()
        val exactSigTotals = linkedMapOf<String, Int>()
        val looseSigIndices = linkedMapOf<String, Int>()
        val looseSigTotals = linkedMapOf<String, Int>()

        for (r in rows) {
            val accId = r.resolvedSourceAccountId
            val day = r.occurredDateEpochDay
            val amt = r.amountMinorUnits
            if (accId != null && day != null && amt != null) {
                val looseKey = "$accId|$day|$amt"
                looseSigTotals[looseKey] = (looseSigTotals[looseKey] ?: 0) + 1
                val normNote = GenericCsvCodec.normalizeDescription(r.note)
                if (normNote.isNotEmpty()) {
                    val exactKey = "$accId|$day|$amt|$normNote"
                    exactSigTotals[exactKey] = (exactSigTotals[exactKey] ?: 0) + 1
                }
            }
        }

        val mappedFields = GenericCsvCodec.deserializeColumnMappings(batch.serializedColumnMappings)
        val isGeneric = batch.sourceFormat == ImportSourceFormat.GENERIC_CSV
        val batchInspection = if (isGeneric) getInspectionForBatch(batch)?.inspection else null
        val batchMetadataCurrency = batchInspection?.statementMetadata?.currencyCode
        val batchOwnerName = batchInspection?.statementMetadata?.accountName
        val activeAccountNames = accounts.filter { !it.isArchived }.map { it.name }
        val secondaryCols = if (isGeneric) {
            val headers = CsvRfc4180Parser.parseSingleRecord(batch.serializedHeaders, ',').orEmpty()
            GenericCsvCodec.detectSecondaryColumns(headers, mappedFields.values.toSet())
        } else {
            emptyMap()
        }
        val delimiterChar = batch.detectedDelimiter.firstOrNull() ?: ','
        val defaultAccount = batch.defaultAccountId?.let { accountsById[it] }

        val result = ArrayList<CsvImportStagingRowEntity>(rows.size)
        for (row in rows) {
            val errors = mutableListOf<String>()
            val warnings = mutableListOf<String>()
            var duplicateTier: Int? = null
            var duplicateEvidence: String? = null

            if (isGeneric) {
                if (!mappedFields.containsKey(CsvTargetField.DATE)) {
                    errors += "Date column is not mapped — open Format & Mapping to select the Date column."
                }
                val hasAmountCol = when (batch.debitCreditConvention) {
                    CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS ->
                        mappedFields.containsKey(CsvTargetField.DEBIT) ||
                            mappedFields.containsKey(CsvTargetField.CREDIT)
                    else -> mappedFields.containsKey(CsvTargetField.AMOUNT) ||
                        (batch.debitCreditConvention == CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN &&
                            (mappedFields.containsKey(CsvTargetField.DEBIT) || mappedFields.containsKey(CsvTargetField.CREDIT)))
                }
                if (!hasAmountCol) {
                    errors += "Amount / Debit / Credit column is not mapped for the selected convention."
                }
                if (batch.debitCreditConvention == CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN &&
                    !mappedFields.containsKey(CsvTargetField.FLOW_TYPE)
                ) {
                    errors += "Type / Direction column is required for the Explicit Type convention."
                }
                if (batch.isDateFormatAmbiguous && row.occurredDateEpochDay != null) {
                    warnings += "Date format auto-detected (all values <= 12); confirm DD/MM vs MM/DD in Format & Mapping."
                }
            } else {
                if (row.rawSchemaVersion != null && row.rawSchemaVersion != NativeCsvCodec.SCHEMA_VERSION_1) {
                    errors += "Unsupported schemaVersion '${row.rawSchemaVersion}' (expected '${NativeCsvCodec.SCHEMA_VERSION_1}')."
                }
                if (row.rawTransactionId.isNullOrBlank()) {
                    warnings += "Row was missing transactionId; assigned '${row.resolvedTransactionId}'."
                }
            }

            if ((txIdOccurrences[row.resolvedTransactionId.trim()] ?: 0) > 1) {
                errors += "Duplicate transactionId '${row.resolvedTransactionId}' appears multiple times in this CSV."
            }

            val flowType = row.flowType
            val amountMinorUnits = row.amountMinorUnits

            if (isGeneric && (flowType == null || amountMinorUnits == null || amountMinorUnits <= 0L)) {
                val rawFields = CsvRfc4180Parser.parseSingleRecord(row.rawCsvRow, delimiterChar).orEmpty()
                if (rawFields.isNotEmpty()) {
                    val currency = SupportedCurrency.fromCodeOrDefault(
                        row.rawCurrencyCode
                            ?: batchMetadataCurrency
                            ?: row.resolvedSourceAccountId?.let { accountsById[it]?.currencyCode }
                            ?: primaryCurrencyStore.primaryCurrency.value.code
                    )
                    val numOpt = batch.resolvedNumberFormatName?.let { name ->
                        enumValues<CsvNumberFormatOption>().firstOrNull { it.name == name }
                    } ?: batch.numberFormatOption
                    val amtRes = GenericCsvCodec.resolveFlowAndAmount(
                        convention = batch.debitCreditConvention,
                        rawAmount = mappedFields[CsvTargetField.AMOUNT]?.let { rawFields.getOrNull(it).orEmpty() }.orEmpty(),
                        rawDebit = mappedFields[CsvTargetField.DEBIT]?.let { rawFields.getOrNull(it).orEmpty() }.orEmpty(),
                        rawCredit = mappedFields[CsvTargetField.CREDIT]?.let { rawFields.getOrNull(it).orEmpty() }.orEmpty(),
                        rawFlowType = row.rawFlowType.orEmpty(),
                        numberFormat = numOpt,
                        currency = currency
                    )
                    amtRes.errorMessage?.let { errors += it }
                }
            }

            if (flowType == null && errors.isEmpty()) {
                val hint = row.rawFlowType?.takeIf { it.isNotBlank() } ?: "missing"
                errors += "Invalid or missing transaction type ($hint)."
            }
            if ((amountMinorUnits == null || amountMinorUnits <= 0L) && errors.isEmpty()) {
                errors += "Amount (${row.rawAmountMinorUnits.orEmpty().ifBlank { "blank" }}) could not be parsed as a positive value."
            }

            val occurredDateEpochDay = row.occurredDateEpochDay
            if (occurredDateEpochDay == null) {
                errors += "Invalid date '${row.rawOccurredDate.orEmpty().ifBlank { "(blank)" }}' for selected date format."
            } else if (occurredDateEpochDay > todayEpochDay) {
                errors += "Future transaction dates are not allowed."
            }

            val existingTx = dbById[row.resolvedTransactionId]
            if (existingTx != null) {
                val diffs = findExistingTransactionConflicts(existingTx, row)
                if (diffs.isEmpty() && flowType != null && amountMinorUnits != null && occurredDateEpochDay != null) {
                    result.add(
                        row.copy(
                            validationState = ImportRowValidationState.OK,
                            isAlreadyImported = true,
                            validationMessages = "Already in ledger (identical transaction ID and content) — will be skipped safely.",
                            isWarningAcknowledged = false,
                            duplicateMatchTier = 1,
                            duplicateEvidenceSummary = "Priority 1: Exact transaction ID match in ledger."
                        )
                    )
                    continue
                } else {
                    duplicateTier = 1
                    duplicateEvidence = "Priority 1: Transaction ID '${existingTx.id}' conflicts with existing ledger record."
                    val detail = if (diffs.isEmpty()) "row data invalid" else diffs.joinToString()
                    errors += "Transaction ID '${existingTx.id}' already exists in ledger with different content ($detail). Existing records are never overwritten."
                }
            }

            if (flowType == FlowType.RECONCILIATION_ADJUSTMENT ||
                row.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT
            ) {
                errors += "Reconciliation adjustments are audit records tied to reconciliation snapshots and cannot be imported via CSV."
            }

            val sourceAccount = row.resolvedSourceAccountId?.let { accountsById[it] }
            if (sourceAccount == null) {
                val hint = row.rawSourceAccountName?.ifBlank { row.rawSourceAccountId.orEmpty() }
                    ?: row.rawSourceAccountId.orEmpty()
                val ambiguityHint = describeAccountMatchIssue(
                    rawId = row.rawSourceAccountId.orEmpty(),
                    rawName = row.rawSourceAccountName.orEmpty(),
                    activeByLowerName = activeAccountsByLowerName,
                    allByLowerName = allAccountsByLowerName
                )
                if (isGeneric && hint.isNotBlank() && defaultAccount != null) {
                    warnings += "CSV account '$hint' $ambiguityHint and was not overwritten by '${defaultAccount.name}' — map manually."
                } else {
                    warnings += "Source account '${hint.ifBlank { "(blank)" }}' $ambiguityHint — map manually or set Default Account."
                }
            } else {
                if (sourceAccount.isArchived) {
                    warnings += "Source account '${sourceAccount.name}' is archived — remap to an active account."
                }
                val explicitRawSrc = row.rawSourceAccountName?.trim().orEmpty()
                if (isGeneric && explicitRawSrc.isNotEmpty() && defaultAccount != null && sourceAccount.id != defaultAccount.id) {
                    warnings += "CSV account '${sourceAccount.name}' differs from selected import account '${defaultAccount.name}' — preserved CSV account for review."
                }
                val rowCurrencyToCheck = row.rawCurrencyCode?.trim()?.takeIf { it.isNotEmpty() }
                    ?: batchMetadataCurrency
                if (!rowCurrencyToCheck.isNullOrBlank() &&
                    !rowCurrencyToCheck.equals(sourceAccount.currencyCode, ignoreCase = true)
                ) {
                    warnings += "Statement/CSV currency '$rowCurrencyToCheck' differs from '${sourceAccount.name}' (${sourceAccount.currencyCode})."
                }
            }

            val destAccount = row.resolvedDestinationAccountId?.let { accountsById[it] }
            if (flowType == FlowType.INTERNAL_TRANSFER || flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                if (destAccount == null) {
                    val hint = row.rawDestinationAccountName?.ifBlank { row.rawDestinationAccountId.orEmpty() }
                        ?: row.rawDestinationAccountId.orEmpty()
                    val ambiguityHint = describeAccountMatchIssue(
                        rawId = row.rawDestinationAccountId.orEmpty(),
                        rawName = row.rawDestinationAccountName.orEmpty(),
                        activeByLowerName = activeAccountsByLowerName,
                        allByLowerName = allAccountsByLowerName
                    )
                    warnings += "Destination account '${hint.ifBlank { "(blank)" }}' $ambiguityHint — map manually."
                } else {
                    if (destAccount.isArchived) {
                        warnings += "Destination account '${destAccount.name}' is archived — remap to an active account."
                    }
                    if (sourceAccount != null && sourceAccount.id == destAccount.id) {
                        errors += "Source and destination accounts cannot be the same account ('${sourceAccount.name}')."
                    }
                }
            } else if (row.resolvedDestinationAccountId != null) {
                errors += "Destination account is not applicable for ${flowType?.displayName ?: "this flow type"}."
            }

            if (isGeneric && (flowType == FlowType.EXPENSE || flowType == FlowType.INCOME)) {
                val channelText = GenericCsvCodec.extractChannelFromRawRow(row.rawCsvRow, delimiterChar, secondaryCols)
                val meaning = GenericCsvCodec.analyzeMeaningHint(
                    description = row.note,
                    channel = channelText,
                    flowType = flowType,
                    accountOwnerName = batchOwnerName,
                    activeAccountNames = activeAccountNames
                )
                if (meaning.hint != MeaningReviewHint.NONE && meaning.warningMessage != null) {
                    warnings += meaning.warningMessage
                }
            }

            val category = row.resolvedCategoryId?.let { categoriesById[it] }
            if (flowType == FlowType.INCOME || flowType == FlowType.EXPENSE) {
                if (category == null) {
                    val catHint = row.rawSubcategoryName?.ifBlank { row.rawCategoryName.orEmpty() }
                        ?: row.rawCategoryName.orEmpty()
                    val issueDesc = describeCategoryMatchIssue(
                        rawCategoryName = row.rawCategoryName.orEmpty(),
                        rawSubcategoryName = row.rawSubcategoryName.orEmpty(),
                        expectedFlowType = flowType,
                        categories = categories
                    )
                    warnings += "Category '${catHint.ifBlank { "(blank)" }}' $issueDesc — map manually."
                } else {
                    if (category.isArchived) {
                        warnings += "Category '${category.name}' is archived — remap to an active category."
                    }
                    if (category.flowType != flowType) {
                        errors += "Category '${category.name}' (${category.flowType.displayName}) does not match flow type (${flowType.displayName})."
                    }
                }
            } else if (row.resolvedCategoryId != null) {
                errors += "Categories are not used for ${flowType?.displayName ?: "this flow type"}."
            }

            if (existingTx == null) {
                val bankRef = row.resolvedBankReference?.trim()
                    ?.takeIf { it.isNotEmpty() && !GenericCsvCodec.isEmptyAmountPlaceholder(it) }
                val normRef = bankRef?.lowercase(Locale.ROOT)

                if (normRef != null) {
                    val refDbMatches = dbByExtRef[normRef].orEmpty().filter { dbTx ->
                        sourceAccount == null ||
                            dbTx.sourceAccountId == sourceAccount.id ||
                            dbTx.destinationAccountId == sourceAccount.id
                    }.ifEmpty { dbByExtRef[normRef].orEmpty() }

                    if (refDbMatches.isNotEmpty()) {
                        val firstMatch = refDbMatches.first()
                        duplicateTier = 2
                        duplicateEvidence =
                            "Priority 2 (Bank Reference): Matches ${refDbMatches.size} existing ledger record(s) with ref '$bankRef' (e.g., ${LocalDate.ofEpochDay(firstMatch.occurredDateEpochDay)})."
                        warnings += "Possible duplicate (Bank Reference '$bankRef'): matches existing transaction on ${LocalDate.ofEpochDay(firstMatch.occurredDateEpochDay)} — review before committing."
                    } else if ((bankRefOccurrences[normRef] ?: 0) > 1) {
                        val count = bankRefOccurrences[normRef] ?: 0
                        duplicateTier = 2
                        duplicateEvidence =
                            "Priority 2 (Bank Reference): Reference '$bankRef' appears $count times in this CSV."
                        warnings += "Duplicate Bank Reference '$bankRef' appears $count times in this CSV — verify each entry is distinct."
                    }
                }

                val looseKey = if (sourceAccount != null && occurredDateEpochDay != null && amountMinorUnits != null) {
                    "${sourceAccount.id}|$occurredDateEpochDay|$amountMinorUnits"
                } else {
                    null
                }
                val looseOrdinal = if (looseKey != null) {
                    val next = (looseSigIndices[looseKey] ?: 0) + 1
                    looseSigIndices[looseKey] = next
                    next
                } else {
                    1
                }
                val looseCsvCount = looseKey?.let { looseSigTotals[it] } ?: 1

                val normNote = GenericCsvCodec.normalizeDescription(row.note)
                val exactKey = if (looseKey != null && normNote.isNotEmpty()) {
                    "$looseKey|$normNote"
                } else {
                    null
                }
                val exactOrdinal = if (exactKey != null) {
                    val next = (exactSigIndices[exactKey] ?: 0) + 1
                    exactSigIndices[exactKey] = next
                    next
                } else {
                    1
                }
                val exactCsvCount = exactKey?.let { exactSigTotals[it] } ?: 1

                if (duplicateTier == null &&
                    sourceAccount != null &&
                    occurredDateEpochDay != null &&
                    amountMinorUnits != null &&
                    normNote.isNotEmpty()
                ) {
                    val p3DbMatches = allDbTransactions.filter { dbTx ->
                        (dbTx.sourceAccountId == sourceAccount.id || dbTx.destinationAccountId == sourceAccount.id) &&
                            dbTx.occurredDateEpochDay == occurredDateEpochDay &&
                            dbTx.amountMinorUnits == amountMinorUnits &&
                            notesCloselyMatch(normNote, GenericCsvCodec.normalizeDescription(dbTx.note))
                    }
                    if (p3DbMatches.isNotEmpty()) {
                        duplicateTier = 3
                        duplicateEvidence =
                            "Priority 3 & 4: ${p3DbMatches.size} DB record(s) and $exactCsvCount CSV row(s) match account '${sourceAccount.name}', ${LocalDate.ofEpochDay(occurredDateEpochDay)}, amount, and description (#$exactOrdinal of $exactCsvCount in CSV)."
                        warnings += "Possible duplicate (Account + Date + Amount + Description): ${p3DbMatches.size} matching transaction(s) already in ledger (CSV #$exactOrdinal of $exactCsvCount) — review; legitimate identical entries will not be discarded."
                    } else if (exactCsvCount > 1) {
                        duplicateTier = 4
                        duplicateEvidence =
                            "Priority 4 (Occurrence Count): 0 DB records, $exactCsvCount identical CSV rows for '${sourceAccount.name}' on ${LocalDate.ofEpochDay(occurredDateEpochDay)} (#$exactOrdinal of $exactCsvCount)."
                        warnings += "Repeated entry in CSV (#$exactOrdinal of $exactCsvCount identical rows on ${LocalDate.ofEpochDay(occurredDateEpochDay)}) — verify all $exactCsvCount occurred."
                    }
                }

                if (duplicateTier == null &&
                    sourceAccount != null &&
                    occurredDateEpochDay != null &&
                    amountMinorUnits != null
                ) {
                    val p4DbMatches = allDbTransactions.filter { dbTx ->
                        (dbTx.sourceAccountId == sourceAccount.id || dbTx.destinationAccountId == sourceAccount.id) &&
                            dbTx.occurredDateEpochDay == occurredDateEpochDay &&
                            dbTx.amountMinorUnits == amountMinorUnits
                    }
                    if (p4DbMatches.isNotEmpty()) {
                        duplicateTier = 4
                        duplicateEvidence =
                            "Priority 4 (Occurrence Count): ${p4DbMatches.size} DB record(s) and $looseCsvCount CSV row(s) match '${sourceAccount.name}', ${LocalDate.ofEpochDay(occurredDateEpochDay)}, and amount (#$looseOrdinal of $looseCsvCount in CSV)."
                        warnings += "Possible duplicate (Occurrence count): ${p4DbMatches.size} existing ledger transaction(s) share this account, date, and amount (CSV #$looseOrdinal of $looseCsvCount) — review and exclude duplicates or acknowledge if legitimate."
                    } else if (looseCsvCount > 1) {
                        duplicateTier = 4
                        duplicateEvidence =
                            "Priority 4 (Occurrence Count): 0 DB records, $looseCsvCount CSV rows share '${sourceAccount.name}', ${LocalDate.ofEpochDay(occurredDateEpochDay)}, and amount (#$looseOrdinal of $looseCsvCount)."
                        warnings += "Multiple CSV rows ($looseCsvCount) share this account, date, and amount (occurrence #$looseOrdinal of $looseCsvCount) — confirm each is distinct."
                    }
                }
            }

            val linkId = row.transferLinkId?.trim()?.takeIf { it.isNotEmpty() }
            if (linkId != null) {
                val dbSiblings = transactionDao.getTransactionsByLinkedGroupId(linkId)
                val hasDbCounterpart = dbSiblings.any { it.id != row.resolvedTransactionId }
                val csvCounterparts = rows.filter {
                    it.id != row.id && it.transferLinkId?.trim() == linkId
                }
                if (csvCounterparts.isEmpty() && !hasDbCounterpart) {
                    errors += "transferLinkId '$linkId' is missing its counterpart in both the CSV and the database (one-sided transfers cannot be committed)."
                } else if (!hasDbCounterpart && csvCounterparts.all { !it.isIncludedForCommit }) {
                    errors += "transferLinkId '$linkId' counterpart in this CSV is excluded from commit."
                }
            }

            if (errors.isEmpty() &&
                flowType != null &&
                flowType != FlowType.RECONCILIATION_ADJUSTMENT &&
                amountMinorUnits != null &&
                occurredDateEpochDay != null &&
                sourceAccount != null &&
                !sourceAccount.isArchived &&
                (flowType == FlowType.INCOME || flowType == FlowType.EXPENSE || (destAccount != null && !destAccount.isArchived && destAccount.id != sourceAccount.id)) &&
                (flowType == FlowType.INTERNAL_TRANSFER || flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT || (category != null && !category.isArchived))
            ) {
                val dryRun = LedgerPostingPlanner.planSingleTransaction(
                    transactionId = row.resolvedTransactionId,
                    draft = TransactionDraft(
                        flowType = flowType,
                        amountMinorUnits = amountMinorUnits,
                        sourceAccountId = sourceAccount.id,
                        destinationAccountId = destAccount?.id,
                        categoryId = category?.id,
                        occurredDateEpochDay = occurredDateEpochDay,
                        note = row.note.trim(),
                        origin = row.origin,
                        linkedGroupId = linkId,
                        recurringScheduleId = row.recurringScheduleId
                    ),
                    sourceAccount = sourceAccount,
                    destinationAccount = destAccount,
                    category = category,
                    nowEpochMillis = nowEpochMillis,
                    maxOccurredDateEpochDay = todayEpochDay,
                    externalReference = row.resolvedBankReference
                )
                if (dryRun is AccountingResult.Failure) {
                    errors += dryRun.error.message
                }
            }

            val nextState = when {
                errors.isNotEmpty() -> ImportRowValidationState.ERROR
                warnings.isNotEmpty() -> ImportRowValidationState.WARNING
                else -> ImportRowValidationState.OK
            }
            val combinedMessages = (errors + warnings).joinToString(separator = "\n")
            val keepAcknowledged = nextState == ImportRowValidationState.WARNING &&
                row.isWarningAcknowledged &&
                row.validationMessages == combinedMessages

            result.add(
                row.copy(
                    validationState = nextState,
                    isAlreadyImported = false,
                    validationMessages = combinedMessages,
                    isWarningAcknowledged = keepAcknowledged,
                    duplicateMatchTier = duplicateTier,
                    duplicateEvidenceSummary = duplicateEvidence
                )
            )
        }

        return result
    }

    private fun notesCloselyMatch(normA: String, normB: String): Boolean {
        if (normA.isEmpty() || normB.isEmpty()) return false
        if (normA == normB) return true
        return if (normA.length >= 5 && normB.length >= 5) {
            normA.contains(normB) || normB.contains(normA)
        } else {
            false
        }
    }

    private fun checkRequiredMappingsPresentAndActive(
        row: CsvImportStagingRowEntity,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): String? {
        val flowType = row.flowType ?: return "Row ${row.rowIndex}: Flow type is required."
        val src = row.resolvedSourceAccountId?.let { accountsById[it] }
            ?: return "Row ${row.rowIndex}: Map a source account before acknowledging."
        if (src.isArchived) {
            return "Row ${row.rowIndex}: Source account '${src.name}' is archived; map an active account first."
        }
        if (flowType == FlowType.INTERNAL_TRANSFER || flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
            val dest = row.resolvedDestinationAccountId?.let { accountsById[it] }
                ?: return "Row ${row.rowIndex}: Map a destination account before acknowledging."
            if (dest.isArchived) {
                return "Row ${row.rowIndex}: Destination account '${dest.name}' is archived; map an active account first."
            }
            if (dest.id == src.id) {
                return "Row ${row.rowIndex}: Source and destination accounts cannot be identical."
            }
        }
        if (flowType == FlowType.INCOME || flowType == FlowType.EXPENSE) {
            val cat = row.resolvedCategoryId?.let { categoriesById[it] }
                ?: return "Row ${row.rowIndex}: Map a category before acknowledging."
            if (cat.isArchived) {
                return "Row ${row.rowIndex}: Category '${cat.name}' is archived; map an active category first."
            }
        }
        return null
    }

    private fun resolveAccountId(
        rawId: String,
        rawName: String,
        accountsById: Map<String, AccountEntity>,
        activeByLowerName: Map<String, List<AccountEntity>>,
        allByLowerName: Map<String, List<AccountEntity>>
    ): String? {
        val trimmedId = rawId.trim()
        if (trimmedId.isNotEmpty()) {
            val byId = accountsById[trimmedId]
            if (byId != null) return byId.id
        }
        val lowerName = rawName.trim().lowercase(Locale.ROOT)
        if (lowerName.isEmpty()) return null
        val activeMatches = activeByLowerName[lowerName].orEmpty()
        if (activeMatches.size == 1) return activeMatches.first().id
        if (activeMatches.size > 1) return null
        val allMatches = allByLowerName[lowerName].orEmpty()
        return if (allMatches.size == 1) allMatches.first().id else null
    }

    private fun describeAccountMatchIssue(
        rawId: String,
        rawName: String,
        activeByLowerName: Map<String, List<AccountEntity>>,
        allByLowerName: Map<String, List<AccountEntity>>
    ): String {
        val lowerName = rawName.trim().lowercase(Locale.ROOT)
        if (lowerName.isNotEmpty()) {
            val activeCount = activeByLowerName[lowerName].orEmpty().size
            val allCount = allByLowerName[lowerName].orEmpty().size
            if (activeCount > 1 || allCount > 1) {
                return "matches multiple accounts ambiguously"
            }
        }
        return if (rawId.isBlank() && rawName.isBlank()) "is missing" else "was not found"
    }

    private fun resolveCategoryId(
        rawCategoryId: String,
        rawCategoryName: String,
        rawSubcategoryId: String,
        rawSubcategoryName: String,
        expectedFlowType: FlowType,
        categories: List<CategoryEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): String? {
        val trimmedSubId = rawSubcategoryId.trim()
        val trimmedCatId = rawCategoryId.trim()
        val lowerSubName = rawSubcategoryName.trim().lowercase(Locale.ROOT)
        val lowerCatName = rawCategoryName.trim().lowercase(Locale.ROOT)

        if (trimmedSubId.isNotEmpty()) {
            val subById = categoriesById[trimmedSubId]
            if (subById != null) return subById.id
        }

        if (lowerSubName.isNotEmpty()) {
            val resolvedParentId = resolveParentCategoryId(
                rawParentId = trimmedCatId,
                lowerParentName = lowerCatName,
                expectedFlowType = expectedFlowType,
                categories = categories,
                categoriesById = categoriesById
            )
            if (resolvedParentId != null) {
                val activeChildMatches = categories.filter {
                    !it.isArchived &&
                        it.parentCategoryId == resolvedParentId &&
                        it.flowType == expectedFlowType &&
                        it.name.trim().lowercase(Locale.ROOT) == lowerSubName
                }
                if (activeChildMatches.size == 1) return activeChildMatches.first().id
                if (activeChildMatches.size > 1) return null

                val allChildMatches = categories.filter {
                    it.parentCategoryId == resolvedParentId &&
                        it.flowType == expectedFlowType &&
                        it.name.trim().lowercase(Locale.ROOT) == lowerSubName
                }
                if (allChildMatches.size == 1) return allChildMatches.first().id
                if (allChildMatches.size > 1) return null
            }

            val activeSubMatches = categories.filter {
                !it.isArchived &&
                    it.parentCategoryId != null &&
                    it.flowType == expectedFlowType &&
                    it.name.trim().lowercase(Locale.ROOT) == lowerSubName
            }
            if (activeSubMatches.size == 1) return activeSubMatches.first().id
            if (activeSubMatches.size > 1) return null

            val allSubMatches = categories.filter {
                it.parentCategoryId != null &&
                    it.flowType == expectedFlowType &&
                    it.name.trim().lowercase(Locale.ROOT) == lowerSubName
            }
            if (allSubMatches.size == 1) return allSubMatches.first().id
            return null
        }

        if (trimmedCatId.isNotEmpty()) {
            val catById = categoriesById[trimmedCatId]
            if (catById != null) return catById.id
        }
        if (lowerCatName.isEmpty()) return null

        val activeParentMatches = categories.filter {
            !it.isArchived &&
                it.parentCategoryId == null &&
                it.flowType == expectedFlowType &&
                it.name.trim().lowercase(Locale.ROOT) == lowerCatName
        }
        if (activeParentMatches.size == 1) return activeParentMatches.first().id
        if (activeParentMatches.size > 1) return null

        val activeAnyMatches = categories.filter {
            !it.isArchived &&
                it.flowType == expectedFlowType &&
                it.name.trim().lowercase(Locale.ROOT) == lowerCatName
        }
        if (activeAnyMatches.size == 1) return activeAnyMatches.first().id
        if (activeAnyMatches.size > 1) return null

        val allAnyMatches = categories.filter {
            it.flowType == expectedFlowType &&
                it.name.trim().lowercase(Locale.ROOT) == lowerCatName
        }
        return if (allAnyMatches.size == 1) allAnyMatches.first().id else null
    }

    private fun resolveParentCategoryId(
        rawParentId: String,
        lowerParentName: String,
        expectedFlowType: FlowType,
        categories: List<CategoryEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): String? {
        if (rawParentId.isNotEmpty()) {
            val byId = categoriesById[rawParentId]
            if (byId != null && byId.parentCategoryId == null) return byId.id
        }
        if (lowerParentName.isEmpty()) return null
        val activeParents = categories.filter {
            !it.isArchived &&
                it.parentCategoryId == null &&
                it.flowType == expectedFlowType &&
                it.name.trim().lowercase(Locale.ROOT) == lowerParentName
        }
        if (activeParents.size == 1) return activeParents.first().id
        if (activeParents.size > 1) return null
        val allParents = categories.filter {
            it.parentCategoryId == null &&
                it.flowType == expectedFlowType &&
                it.name.trim().lowercase(Locale.ROOT) == lowerParentName
        }
        return if (allParents.size == 1) allParents.first().id else null
    }

    private fun describeCategoryMatchIssue(
        rawCategoryName: String,
        rawSubcategoryName: String,
        expectedFlowType: FlowType,
        categories: List<CategoryEntity>
    ): String {
        val targetLower = rawSubcategoryName.ifBlank { rawCategoryName }.trim().lowercase(Locale.ROOT)
        if (targetLower.isEmpty()) return "is missing"
        val matchCount = categories.count {
            it.flowType == expectedFlowType && it.name.trim().lowercase(Locale.ROOT) == targetLower
        }
        return if (matchCount > 1) "matches multiple categories ambiguously" else "was not found"
    }

    private fun findExistingTransactionConflicts(
        existing: TransactionEntity,
        row: CsvImportStagingRowEntity
    ): List<String> {
        val diffs = mutableListOf<String>()
        if (existing.flowType != row.flowType) diffs += "flowType"
        if (existing.amountMinorUnits != row.amountMinorUnits) diffs += "amount"
        if (existing.occurredDateEpochDay != row.occurredDateEpochDay) diffs += "occurredDate"
        if (existing.sourceAccountId != row.resolvedSourceAccountId) diffs += "sourceAccount"
        if (existing.destinationAccountId != row.resolvedDestinationAccountId) diffs += "destinationAccount"
        if (existing.categoryId != row.resolvedCategoryId) diffs += "category"
        if (existing.note.trim() != row.note.trim()) diffs += "note"
        val existingLink = existing.linkedGroupId?.trim().orEmpty()
        val rowLink = row.transferLinkId?.trim().orEmpty()
        if (existingLink != rowLink) diffs += "transferLinkId"
        val existingRecDir = existing.reconciliationAccountDirection?.name.orEmpty()
        val rowRecDir = row.rawReconciliationDirection?.trim().orEmpty()
        if (existing.flowType == FlowType.RECONCILIATION_ADJUSTMENT && existingRecDir != rowRecDir) {
            diffs += "reconciliationDirection"
        }
        return diffs
    }

    private fun findSnapshotDrift(
        tx: TransactionEntity,
        item: ImportBatchItemEntity
    ): List<String> {
        val diffs = mutableListOf<String>()
        if (tx.flowType != item.snapshotFlowType) diffs += "flowType"
        if (tx.amountMinorUnits != item.snapshotAmountMinorUnits) diffs += "amount"
        if (tx.sourceAccountId != item.snapshotSourceAccountId) diffs += "sourceAccount"
        if (tx.destinationAccountId != item.snapshotDestinationAccountId) diffs += "destinationAccount"
        if (tx.categoryId != item.snapshotCategoryId) diffs += "category"
        if (tx.occurredDateEpochDay != item.snapshotOccurredDateEpochDay) diffs += "date"
        if (tx.note.trim() != item.snapshotNote.trim()) diffs += "note"
        if ((tx.linkedGroupId ?: "") != (item.snapshotLinkedGroupId ?: "")) diffs += "linkedGroupId"
        if ((tx.externalReference ?: "") != (item.snapshotExternalReference ?: "")) diffs += "externalReference"
        return diffs
    }

    private fun parseIsoDateEpochDay(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            LocalDate.parse(trimmed).toEpochDay()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private inline fun <reified E : Enum<E>> parseEnumIgnoreCase(raw: String): E? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return enumValues<E>().firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
    }

    private suspend inline fun <T> executeActionAtomic(
        crossinline block: suspend () -> T
    ): CsvActionResult<T> {
        return try {
            val value = transactionRunner.runInTransaction { block() }
            CsvActionResult.Success(value)
        } catch (e: CsvAbortException) {
            CsvActionResult.Failure(e.message ?: "CSV operation failed.")
        }
    }

    private fun abortAction(message: String): Nothing {
        throw CsvAbortException(message)
    }

    private class CsvAbortException(message: String) : RuntimeException(message)
}
