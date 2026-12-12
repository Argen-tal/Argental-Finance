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
import com.argental.finance.domain.csv.CategoryIntent
import com.argental.finance.domain.csv.CsvDictionaries
import com.argental.finance.domain.csv.CsvRfc4180Parser
import com.argental.finance.domain.csv.CsvRfc4180Writer
import com.argental.finance.domain.csv.GenericCsvCodec
import com.argental.finance.domain.csv.GenericCsvInspectionResult
import com.argental.finance.domain.csv.GenericCsvInspectionSuccess
import com.argental.finance.domain.csv.GenericCsvParseResult
import com.argental.finance.domain.csv.GenericCsvParsedRow
import com.argental.finance.domain.csv.NativeCounterpartScope
import com.argental.finance.domain.csv.NativeCsvAccountRecord
import com.argental.finance.domain.csv.NativeCsvCategoryRecord
import com.argental.finance.domain.csv.NativeCsvCodec
import com.argental.finance.domain.csv.NativeCsvParseResult
import com.argental.finance.domain.csv.NativeCsvParsedRow
import com.argental.finance.domain.csv.NativeExportScope
import com.argental.finance.domain.csv.OwnAccountMatchResult
import com.argental.finance.domain.csv.StatementBalanceReconstructionReport
import com.argental.finance.domain.csv.StatementBalanceReconstructor
import com.argental.finance.domain.csv.SweepClassificationKind
import com.argental.finance.domain.csv.TransferDirectionHint
import com.argental.finance.domain.csv.VerifiedStatementFormat
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvExportFilter
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.EconomicClassification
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

enum class SweepHandlingMode(val displayName: String) {
    EXCLUDE_SWEEPS("Hide sweeps"),
    TRACK_IN_SAVINGS_ACCOUNT("Track in OWealth account")
}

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
    val sourceUriString: String?,
    val rawCsvText: String,
    val delimiterOption: CsvDelimiterOption,
    val headerRowIndexOverride: Int?,
    val inspection: GenericCsvInspectionSuccess,
    val matchedProfile: CsvMappingProfileEntity?,
    val isUsingMatchedProfile: Boolean = matchedProfile != null,
    val recommendedAccountId: String?,
    val suggestedDateFormatOption: CsvDateFormatOption,
    val detectedSweepCount: Int = 0,
    val verifiedSweepAccountLabel: String? = null
)

sealed interface CsvPreStagingResult {
    data class StagedNativeDirectly(val batch: CsvImportStagingBatchEntity) : CsvPreStagingResult
    data class NeedsGenericConfirmation(val pending: PendingGenericCsvImport) : CsvPreStagingResult
    data class Failure(val message: String) : CsvPreStagingResult
}

data class StagingRowEditPatch(
    val flowType: FlowType,
    val amountMinorUnits: Long,
    val occurredDateEpochDay: Long,
    val sourceAccountId: String,
    val destinationAccountId: String?,
    val categoryId: String?,
    val note: String
)

data class GenericBatchConfigUpdate(
    val delimiterOption: CsvDelimiterOption,
    val headerRowIndexOverride: Int? = null,
    val dateFormatOption: CsvDateFormatOption,
    val numberFormatOption: CsvNumberFormatOption,
    val debitCreditConvention: CsvDebitCreditConvention,
    val defaultAccountId: String?,
    val columnMappings: Map<CsvTargetField, Int>
)

sealed interface OwnNameResolutionAction {
    data object KeepUncategorized : OwnNameResolutionAction
    data class LinkExistingAccount(val accountId: String) : OwnNameResolutionAction
    data class CreateAndLinkAccount(
        val accountName: String,
        val accountType: AccountType = AccountType.BANK
    ) : OwnNameResolutionAction
}

data class OwnNameBankGroup(
    val institutionKey: String,
    val institutionDisplayName: String,
    val ownerNameSample: String,
    val rowCount: Int,
    val totalAmountMinorUnits: Long,
    val rowIds: List<String>,
    val candidateAccountIds: List<String> = emptyList(),
    val ambiguityReason: String? = null
)

data class CounterpartyGroupSummary(
    val normalizedKey: String,
    val displayName: String,
    val flowType: FlowType,
    val rowCount: Int,
    val totalAmountMinorUnits: Long,
    val assignedCategoryId: String?,
    val isUncategorized: Boolean,
    val rowIds: List<String>
)

data class BatchReviewInsights(
    val verifiedFormat: VerifiedStatementFormat? = null,
    val ownerName: String? = null,
    val sweepRowCount: Int = 0,
    val sweepHandlingMode: SweepHandlingMode = SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT,
    val sweepAccountName: String = "OWealth",
    val ownNameGroups: List<OwnNameBankGroup> = emptyList(),
    val uncategorizedCounterpartyGroups: List<CounterpartyGroupSummary> = emptyList(),
    val autoCategorizedCount: Int = 0,
    val uncategorizedRowCount: Int = 0
)

data class NativeMissingAccountSummary(
    val accountId: String,
    val name: String,
    val type: AccountType,
    val currencyCode: String,
    val openingBalanceMinorUnits: Long
)

data class NativeMissingCategorySummary(
    val categoryId: String,
    val name: String,
    val parentCategoryName: String?,
    val flowType: FlowType
)

data class NativeExternalCounterpartIssue(
    val rowId: String,
    val rowIndex: Int,
    val counterpartNameHint: String,
    val isMissingInLedger: Boolean,
    val amountMinorUnits: Long,
    val flowType: FlowType
)

data class NativeBatchReviewInsights(
    val exportScope: NativeExportScope = NativeExportScope.ALL_ACCOUNTS,
    val exportedAccountId: String? = null,
    val schemaVersion: String = NativeCsvCodec.SCHEMA_VERSION_1,
    val missingAccounts: List<NativeMissingAccountSummary> = emptyList(),
    val missingCategories: List<NativeMissingCategorySummary> = emptyList(),
    val externalCounterpartIssues: List<NativeExternalCounterpartIssue> = emptyList()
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

    companion object {
        const val TAG_SWEEP_EXCLUDED = "SWEEP_EXCLUDED"
        const val TAG_SWEEP_TRACKED = "SWEEP_TRACKED"
        const val TAG_OWN_NAME_EXTERNAL = "OWN_NAME_KEEP_EXTERNAL"
        const val TAG_NATIVE_EXTERNAL_COUNTERPART = "NATIVE_OUTSIDE_EXPORT"
        const val TAG_NATIVE_COUNTERPART_CONFIRMED = "NATIVE_OUTSIDE_CONFIRMED"
        const val TAG_NATIVE_RECON_AUDIT_EXCLUDED = "NATIVE_RECON_EXCLUDED"

        const val UNCATEGORIZED_EXPENSE_ID = "cat-sys-uncat-expense"
        const val UNCATEGORIZED_INCOME_ID = "cat-sys-uncat-income"
        const val BANK_FEES_EXPENSE_ID = "cat-sys-bank-fees"
    }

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

    suspend fun countMatchingIndividualTransactions(
        accountId: String,
        filter: CsvExportFilter = CsvExportFilter()
    ): Int = loadFilteredTransactions(filter.copy(accountId = accountId)).size

    suspend fun exportNativeCsv(
        filter: CsvExportFilter = CsvExportFilter()
    ): CsvExportResult = exportAllAccountsCsv(filter)

    suspend fun exportAllAccountsCsv(
        filter: CsvExportFilter = CsvExportFilter()
    ): CsvExportResult {
        val transactions = loadFilteredTransactions(filter)
        val accounts = accountDao.getAllAccounts()
        val categories = categoryDao.observeAllCategories().first()
        val csvContent = NativeCsvCodec.exportAllAccounts(
            accounts = accounts,
            categories = categories,
            transactions = transactions
        )
        return CsvExportResult(
            csvContent = csvContent,
            exportedCount = transactions.size
        )
    }

    suspend fun exportIndividualAccountCsv(
        accountId: String,
        filter: CsvExportFilter = CsvExportFilter()
    ): CsvActionResult<CsvExportResult> {
        val targetAccount = accountDao.getAccountById(accountId)
            ?: return CsvActionResult.Failure("Selected account not found.")
        val transactions = loadFilteredTransactions(filter.copy(accountId = accountId))
        val allAccountsById = accountDao.getAllAccounts().associateBy { it.id }
        val categoriesById = categoryDao.observeAllCategories().first().associateBy { it.id }
        val csvContent = NativeCsvCodec.exportIndividualAccount(
            targetAccount = targetAccount,
            allAccountsById = allAccountsById,
            categoriesById = categoriesById,
            transactions = transactions
        )
        return CsvActionResult.Success(
            CsvExportResult(
                csvContent = csvContent,
                exportedCount = transactions.size
            )
        )
    }

    suspend fun isAccountEligibleForStatementOpeningBalance(accountId: String?): Boolean {
        if (accountId.isNullOrBlank()) return false
        val account = accountDao.getAccountById(accountId) ?: return false
        if (account.openingBalanceMinorUnits != 0L) return false
        if (transactionDao.countTransactionsForAccount(accountId) > 0) return false
        if (ledgerEntryDao.getEntriesForAccount(accountId).isNotEmpty()) return false
        if (reconciliationDao.getLatestReconciliationForAccount(accountId) != null) return false
        return true
    }

    // ---------------------------------------------------------------------
    // Pre-Staging & Generic Analysis
    // ---------------------------------------------------------------------

    suspend fun inspectCsvForStaging(
        fileName: String,
        csvText: String,
        sourceUriString: String? = null,
        preferredFormat: ImportSourceFormat? = null
    ): CsvPreStagingResult {
        val trimmedFileName = fileName.trim().ifEmpty { "import.csv" }
        if (csvText.isBlank()) {
            return CsvPreStagingResult.Failure("Selected CSV file is empty.")
        }

        val effectiveFormat = preferredFormat ?: detectSourceFormat(csvText)
        if (effectiveFormat == ImportSourceFormat.NATIVE_V1) {
            return when (
                val staged = stageNativeCsvImport(
                    fileName = trimmedFileName,
                    csvText = csvText,
                    sourceUriString = sourceUriString
                )
            ) {
                is CsvStageResult.Success -> CsvPreStagingResult.StagedNativeDirectly(staged.batch)
                is CsvStageResult.Failure -> CsvPreStagingResult.Failure(staged.message)
            }
        }

        return buildPendingGenericAnalysis(
            fileName = trimmedFileName,
            sourceUriString = sourceUriString,
            rawCsvText = csvText,
            delimiterOption = CsvDelimiterOption.AUTO,
            headerRowIndexOverride = null,
            useMatchedProfile = true
        )
    }

    suspend fun reanalyzePendingGenericCsv(
        pending: PendingGenericCsvImport,
        delimiterOption: CsvDelimiterOption,
        headerRowIndexOverride: Int?,
        useMatchedProfile: Boolean = pending.isUsingMatchedProfile
    ): CsvPreStagingResult {
        return buildPendingGenericAnalysis(
            fileName = pending.fileName,
            sourceUriString = pending.sourceUriString,
            rawCsvText = pending.rawCsvText,
            delimiterOption = delimiterOption,
            headerRowIndexOverride = headerRowIndexOverride,
            useMatchedProfile = useMatchedProfile
        )
    }

    suspend fun stageConfirmedGenericCsv(
        pending: PendingGenericCsvImport,
        selectedAccountId: String?,
        selectedDateFormatOption: CsvDateFormatOption?,
        sweepHandlingMode: SweepHandlingMode = SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT,
        createAccountName: String? = null,
        createAccountType: AccountType = AccountType.BANK
    ): CsvStageResult {
        return try {
            val batch = transactionRunner.runInTransaction {
                val now = timeProvider.currentTimeMillis()
                var accounts = accountDao.getAllAccounts()
                val resolvedAccount = resolveOrCreatePrimaryAccount(
                    selectedAccountId = selectedAccountId,
                    createAccountName = createAccountName,
                    createAccountType = createAccountType,
                    existingAccounts = accounts,
                    nowEpochMillis = now
                )
                if (resolvedAccount != null && accounts.none { it.id == resolvedAccount.id }) {
                    accounts = accountDao.getAllAccounts()
                }

                val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
                val transactions = transactionDao.getAllTransactions()
                val inspection = pending.inspection
                val activeProfile = if (pending.isUsingMatchedProfile) pending.matchedProfile else null

                val rawMappings = activeProfile?.let {
                    GenericCsvCodec.deserializeColumnMappings(it.serializedColumnMappings)
                } ?: inspection.autoDetection.columnMappings

                val effectiveMappings = sanitizeMappedColumns(
                    mappings = rawMappings,
                    headers = inspection.headers,
                    sampleRows = inspection.sampleBodyRows
                )

                val effectiveDelimiter = activeProfile?.delimiterOption ?: pending.delimiterOption
                val effectiveDateOption = selectedDateFormatOption
                    ?: activeProfile?.dateFormatOption
                    ?: pending.suggestedDateFormatOption
                val effectiveNumberOption = activeProfile?.numberFormatOption
                    ?: inspection.detectedNumberFormat
                val effectiveConvention = activeProfile?.debitCreditConvention
                    ?: inspection.autoDetection.suggestedConvention
                val effectiveDefaultAccountId = resolvedAccount?.id
                    ?: activeProfile?.defaultAccountId?.takeIf { id -> accounts.any { it.id == id } }
                    ?: pending.recommendedAccountId

                val parseResult = GenericCsvCodec.parseWithMappings(
                    csvText = pending.rawCsvText,
                    delimiterOption = effectiveDelimiter,
                    columnMappings = effectiveMappings,
                    headerRowIndexOverride = pending.headerRowIndexOverride
                )

                when (parseResult) {
                    is GenericCsvParseResult.Failure -> abortAction(parseResult.message)
                    is GenericCsvParseResult.Success -> {
                        val stagingBatchId = UUID.randomUUID().toString()
                        val (initialRows, initialBatch) = buildGenericStagingBatchAndRows(
                            stagingBatchId = stagingBatchId,
                            fileName = pending.fileName,
                            sourceUriString = pending.sourceUriString,
                            rawCsvText = pending.rawCsvText,
                            parseResult = parseResult,
                            inspection = inspection,
                            columnMappings = effectiveMappings,
                            delimiterOption = effectiveDelimiter,
                            dateFormatOption = effectiveDateOption,
                            numberFormatOption = effectiveNumberOption,
                            convention = effectiveConvention,
                            defaultAccountId = effectiveDefaultAccountId,
                            matchedProfile = activeProfile,
                            sweepHandlingMode = sweepHandlingMode,
                            accounts = accounts,
                            categories = categories,
                            existingTransactions = transactions,
                            nowEpochMillis = now
                        )

                        val updatedAccounts = accountDao.getAllAccounts()
                        val revalidatedRows = revalidateRowsInternal(
                            batch = initialBatch,
                            rows = initialRows,
                            accounts = updatedAccounts,
                            categories = categories,
                            existingTransactions = transactions,
                            nowEpochMillis = now
                        )

                        csvImportStagingDao.insertBatch(initialBatch)
                        csvImportStagingDao.insertRows(revalidatedRows)
                        activeProfile?.let { profile ->
                            csvMappingProfileDao.updateProfile(
                                profile.copy(lastUsedAtEpochMillis = now, updatedAtEpochMillis = now)
                            )
                        }
                        initialBatch
                    }
                }
            }
            CsvStageResult.Success(batch)
        } catch (e: CsvAbortException) {
            CsvStageResult.Failure(e.message ?: "Failed to stage CSV file.")
        }
    }

    suspend fun stageNativeCsvImport(
        fileName: String,
        csvText: String,
        sourceUriString: String? = null
    ): CsvStageResult {
        val parseResult = NativeCsvCodec.parseNativeCsv(csvText)
        if (parseResult is NativeCsvParseResult.Failure) {
            return CsvStageResult.Failure(parseResult.message)
        }
        val parsed = parseResult as NativeCsvParseResult.Success
        if (parsed.rows.isEmpty()) {
            return CsvStageResult.Failure(
                if (parsed.accountRecords.isNotEmpty()) {
                    "This native CSV contains ${parsed.accountRecords.size} account(s) and 0 transaction rows to import."
                } else {
                    "CSV file contains headers but no transaction rows."
                }
            )
        }

        return try {
            val batch = transactionRunner.runInTransaction {
                val now = timeProvider.currentTimeMillis()
                val accounts = accountDao.getAllAccounts()
                val categories = categoryDao.observeAllCategories().first()
                val existingTxs = transactionDao.getAllTransactions()
                val batchId = UUID.randomUUID().toString()
                val headersSerialized = CsvRfc4180Writer.encodeRow(parsed.headers, delimiter = ',')

                val batch = CsvImportStagingBatchEntity(
                    id = batchId,
                    fileName = fileName.trim().ifEmpty { "native-import.csv" },
                    sourceUriString = sourceUriString,
                    sourceFormat = ImportSourceFormat.NATIVE_V1,
                    schemaVersion = parsed.schemaVersion,
                    detectedDelimiter = ",",
                    serializedHeaders = headersSerialized,
                    status = ImportStagingBatchStatus.STAGING,
                    committedBatchId = null,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    rawCsvContent = csvText,
                    defaultAccountId = parsed.exportedAccountId
                )

                val initialRows = parsed.rows.map { r ->
                    buildInitialNativeStagingRow(
                        stagingBatchId = batchId,
                        raw = r,
                        accounts = accounts,
                        categories = categories
                    )
                }

                val revalidated = revalidateRowsInternal(
                    batch = batch,
                    rows = initialRows,
                    accounts = accounts,
                    categories = categories,
                    existingTransactions = existingTxs,
                    nowEpochMillis = now
                )

                csvImportStagingDao.insertBatch(batch)
                csvImportStagingDao.insertRows(revalidated)
                batch
            }
            CsvStageResult.Success(batch)
        } catch (e: CsvAbortException) {
            CsvStageResult.Failure(e.message ?: "Failed to stage native CSV file.")
        }
    }

    fun getInspectionForBatch(batch: CsvImportStagingBatchEntity): GenericCsvInspectionSuccess? {
        if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) return null
        val csv = batch.rawCsvContent?.takeIf { it.isNotBlank() } ?: return null
        return when (val res = GenericCsvCodec.inspectCsv(csv, batch.delimiterOption)) {
            is GenericCsvInspectionResult.Success -> res.inspection
            is GenericCsvInspectionResult.Failure -> null
        }
    }

    fun computeStatementBalanceReconstruction(
        batch: CsvImportStagingBatchEntity,
        rows: List<CsvImportStagingRowEntity>,
        accounts: List<AccountEntity>,
        isHistoryConfirmedCompleteByUser: Boolean
    ): StatementBalanceReconstructionReport? {
        if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) return null
        val inspection = getInspectionForBatch(batch)
        val headers = inspection?.headers ?: if (batch.serializedHeaders.isNotBlank()) {
            CsvRfc4180Parser.parseSingleRecord(batch.serializedHeaders, delimiter = ',').orEmpty()
        } else {
            emptyList()
        }
        val mappings = GenericCsvCodec.deserializeColumnMappings(batch.serializedColumnMappings)
        val metadata = inspection?.statementMetadata ?: com.argental.finance.domain.csv.StatementMetadataSummary()
        val owningAccount = batch.defaultAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
        return StatementBalanceReconstructor.reconstruct(
            batch = batch,
            rows = rows,
            owningAccount = owningAccount,
            metadata = metadata,
            headers = headers,
            columnMappings = mappings,
            isHistoryConfirmedCompleteByUser = isHistoryConfirmedCompleteByUser,
            fallbackCurrency = primaryCurrencyStore.primaryCurrency.value
        )
    }

    fun buildNativeInsightsForBatch(
        batch: CsvImportStagingBatchEntity,
        rows: List<CsvImportStagingRowEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): NativeBatchReviewInsights? {
        if (batch.sourceFormat != ImportSourceFormat.NATIVE_V1) return null
        val rawCsv = batch.rawCsvContent?.takeIf { it.isNotBlank() } ?: return NativeBatchReviewInsights()
        val parsed = NativeCsvCodec.parseNativeCsv(rawCsv) as? NativeCsvParseResult.Success
            ?: return NativeBatchReviewInsights()

        val accountsById = accounts.associateBy { it.id }
        val accountLowerNames = accounts.map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
        val categoriesById = categories.associateBy { it.id }

        val missingAccounts = parsed.accountRecords.mapNotNull { rec ->
            val existsById = rec.accountId.isNotBlank() && accountsById.containsKey(rec.accountId)
            val existsByName = rec.name.isNotBlank() && accountLowerNames.contains(rec.name.trim().lowercase(Locale.ROOT))
            if (existsById || existsByName) {
                null
            } else {
                NativeMissingAccountSummary(
                    accountId = rec.accountId,
                    name = rec.name.ifBlank { rec.accountId },
                    type = rec.type ?: AccountType.BANK,
                    currencyCode = rec.currencyCode.ifBlank { primaryCurrencyStore.primaryCurrency.value.code },
                    openingBalanceMinorUnits = rec.openingBalanceMinorUnits
                )
            }
        }

        val missingCategories = parsed.categoryRecords.mapNotNull { rec ->
            val existsById = rec.categoryId.isNotBlank() && categoriesById.containsKey(rec.categoryId)
            val existsByName = rec.flowType != null && categories.any {
                it.flowType == rec.flowType && it.name.trim().equals(rec.name.trim(), ignoreCase = true)
            }
            if (existsById || existsByName || rec.flowType == null || rec.name.isBlank()) {
                null
            } else {
                NativeMissingCategorySummary(
                    categoryId = rec.categoryId,
                    name = rec.name,
                    parentCategoryName = rec.parentCategoryName,
                    flowType = rec.flowType
                )
            }
        }

        val externalIssues = rows.mapNotNull { row ->
            if (!row.isIncludedForCommit || row.isAlreadyImported) return@mapNotNull null
            if (row.rawReconciliationDirection != TAG_NATIVE_EXTERNAL_COUNTERPART) return@mapNotNull null
            val flow = row.flowType ?: return@mapNotNull null
            if (flow != FlowType.INTERNAL_TRANSFER && flow != FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                return@mapNotNull null
            }
            val missingCounterpart = row.resolvedSourceAccountId == null || row.resolvedDestinationAccountId == null
            val hint = when {
                row.resolvedSourceAccountId == null ->
                    row.rawSourceAccountName?.ifBlank { row.rawSourceAccountId } ?: "Outside Account"
                row.resolvedDestinationAccountId == null ->
                    row.rawDestinationAccountName?.ifBlank { row.rawDestinationAccountId } ?: "Outside Account"
                row.rawSourceAccountId != parsed.exportedAccountId ->
                    accountsById[row.resolvedSourceAccountId]?.name ?: "Outside Account"
                else ->
                    accountsById[row.resolvedDestinationAccountId]?.name ?: "Outside Account"
            }
            NativeExternalCounterpartIssue(
                rowId = row.id,
                rowIndex = row.rowIndex,
                counterpartNameHint = hint,
                isMissingInLedger = missingCounterpart,
                amountMinorUnits = row.amountMinorUnits ?: 0L,
                flowType = flow
            )
        }

        return NativeBatchReviewInsights(
            exportScope = parsed.exportScope,
            exportedAccountId = parsed.exportedAccountId,
            schemaVersion = parsed.schemaVersion,
            missingAccounts = missingAccounts,
            missingCategories = missingCategories,
            externalCounterpartIssues = externalIssues
        )
    }

    fun buildReviewInsightsForBatch(
        batch: CsvImportStagingBatchEntity,
        rows: List<CsvImportStagingRowEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): BatchReviewInsights {
        if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV || rows.isEmpty()) {
            return BatchReviewInsights()
        }
        val inspection = getInspectionForBatch(batch)
        val headers = inspection?.headers.orEmpty()
        val verifiedFormat = inspection?.verifiedFormat ?: CsvDictionaries.detectVerifiedStatementFormat(headers)
        val ownerFromMeta = inspection?.statementMetadata?.accountName?.takeIf { it.isNotBlank() }
        val ownerName = ownerFromMeta
            ?: batch.defaultAccountId?.let { id -> accounts.firstOrNull { it.id == id }?.name }
        val ownerIsFromMeta = ownerFromMeta != null
        val activeAccounts = accounts.filter { !it.isArchived }

        val sweepRows = rows.filter { row ->
            !CsvDictionaries.isVerifiedProviderOutgoingExpense(row.note, headers) && (
                row.rawReconciliationDirection == TAG_SWEEP_EXCLUDED ||
                    row.rawReconciliationDirection == TAG_SWEEP_TRACKED ||
                    CsvDictionaries.classifySweepOrTransferNarration(
                        description = row.note,
                        rawHeaders = headers
                    ).kind == SweepClassificationKind.VERIFIED_PROVIDER_SWEEP
                )
        }
        val sweepMode = if (sweepRows.isNotEmpty() && sweepRows.all { !it.isIncludedForCommit }) {
            SweepHandlingMode.EXCLUDE_SWEEPS
        } else {
            SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT
        }

        val uncategorizedIds = categories
            .filter { CsvDictionaries.normalizeText(it.name) == "uncategorized" }
            .map { it.id }
            .toSet()

        val ownNameByInst = linkedMapOf<String, MutableList<CsvImportStagingRowEntity>>()
        val ownNameCandidateIds = linkedMapOf<String, MutableSet<String>>()
        val ownNameReasons = linkedMapOf<String, String>()
        val cpBuckets = linkedMapOf<Pair<String, FlowType>, MutableList<CsvImportStagingRowEntity>>()
        val cpDisplayNames = linkedMapOf<Pair<String, FlowType>, String>()

        var autoCategorizedCount = 0
        var uncategorizedCount = 0

        for (row in rows) {
            if (row.isAlreadyImported || !row.isIncludedForCommit) continue
            val flow = row.flowType ?: continue

            val isSweepRow = row.rawReconciliationDirection == TAG_SWEEP_EXCLUDED ||
                row.rawReconciliationDirection == TAG_SWEEP_TRACKED
            if (isSweepRow) continue

            if (flow == FlowType.EXPENSE || flow == FlowType.INCOME) {
                val catId = row.resolvedCategoryId
                if (catId == null || catId in uncategorizedIds) {
                    uncategorizedCount++
                } else {
                    autoCategorizedCount++
                }
            }

            if (!CsvDictionaries.isVerifiedProviderOutgoingExpense(row.note, headers)) {
                val cp = CsvDictionaries.extractCounterpartyInfo(row.note)
                val matchQuality = if (cp != null) {
                    CsvDictionaries.evaluateOwnNameMatch(
                        ownerName = ownerName,
                        counterpartyName = cp.counterpartyName,
                        ownerNameIsFromMetadata = ownerIsFromMeta
                    )
                } else {
                    OwnNameMatchQuality.NONE
                }

                if (cp != null && matchQuality != OwnNameMatchQuality.NONE) {
                    val alreadyLinkedOrKept = flow == FlowType.INTERNAL_TRANSFER ||
                        row.rawReconciliationDirection == TAG_OWN_NAME_EXTERNAL
                    if (!alreadyLinkedOrKept) {
                        val instLabel = cp.institutionName?.takeIf { it.isNotBlank() } ?: "Other Bank / Unspecified"
                        ownNameByInst.getOrPut(instLabel) { mutableListOf() }.add(row)

                        val eval = CsvDictionaries.evaluateOwnAccountMatch(
                            institutionName = cp.institutionName,
                            counterpartyName = cp.counterpartyName,
                            ownNameQuality = matchQuality,
                            excludedAccountId = batch.defaultAccountId ?: row.resolvedSourceAccountId,
                            activeAccounts = activeAccounts
                        )
                        if (eval is OwnAccountMatchResult.Ambiguous) {
                            ownNameCandidateIds.getOrPut(instLabel) { linkedSetOf() }
                                .addAll(eval.candidates.map { it.id })
                            ownNameReasons.putIfAbsent(instLabel, eval.reason)
                        }
                    }
                    continue
                }
            }

            if (flow == FlowType.EXPENSE || flow == FlowType.INCOME) {
                val groupKey = CsvDictionaries.extractDisplayGroupKey(row.note) ?: continue
                val mapKey = groupKey.first to flow
                cpBuckets.getOrPut(mapKey) { mutableListOf() }.add(row)
                cpDisplayNames.putIfAbsent(mapKey, groupKey.second)
            }
        }

        val ownNameGroups = ownNameByInst.entries
            .map { (inst, groupRows) ->
                OwnNameBankGroup(
                    institutionKey = CsvDictionaries.normalizeText(inst),
                    institutionDisplayName = inst,
                    ownerNameSample = CsvDictionaries.extractCounterpartyInfo(groupRows.first().note)?.counterpartyName
                        ?: ownerName.orEmpty(),
                    rowCount = groupRows.size,
                    totalAmountMinorUnits = groupRows.sumOf { it.amountMinorUnits ?: 0L },
                    rowIds = groupRows.map { it.id },
                    candidateAccountIds = ownNameCandidateIds[inst]?.toList().orEmpty(),
                    ambiguityReason = ownNameReasons[inst]
                )
            }
            .sortedByDescending { it.rowCount }

        val cpGroups = cpBuckets.entries
            .mapNotNull { (key, groupRows) ->
                val (normKey, flow) = key
                val hasUncat = groupRows.any { it.resolvedCategoryId == null || it.resolvedCategoryId in uncategorizedIds }
                if (!hasUncat) return@mapNotNull null
                val assignedCats = groupRows.mapNotNull { it.resolvedCategoryId }.distinct()
                val dominantCat = if (assignedCats.size == 1) assignedCats.first() else null
                CounterpartyGroupSummary(
                    normalizedKey = normKey,
                    displayName = cpDisplayNames[key] ?: normKey,
                    flowType = flow,
                    rowCount = groupRows.size,
                    totalAmountMinorUnits = groupRows.sumOf { it.amountMinorUnits ?: 0L },
                    assignedCategoryId = dominantCat,
                    isUncategorized = dominantCat == null || dominantCat in uncategorizedIds,
                    rowIds = groupRows.map { it.id }
                )
            }
            .sortedWith(compareByDescending<CounterpartyGroupSummary> { it.rowCount }.thenByDescending { it.totalAmountMinorUnits })

        return BatchReviewInsights(
            verifiedFormat = verifiedFormat,
            ownerName = ownerName,
            sweepRowCount = sweepRows.size,
            sweepHandlingMode = sweepMode,
            sweepAccountName = verifiedFormat?.defaultSweepAccountName ?: "OWealth",
            ownNameGroups = ownNameGroups,
            uncategorizedCounterpartyGroups = cpGroups,
            autoCategorizedCount = autoCategorizedCount,
            uncategorizedRowCount = uncategorizedCount
        )
    }

    // ---------------------------------------------------------------------
    // Smart 1-Tap Staging Actions & Native Resolution Actions
    // ---------------------------------------------------------------------

    suspend fun restoreMissingNativeAccountsAndCategories(
        stagingBatchId: String
    ): CsvActionResult<String> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.sourceFormat != ImportSourceFormat.NATIVE_V1) {
                abortAction("Only Native Silver Finances CSV batches support account/category restoration.")
            }
            val rawCsv = batch.rawCsvContent?.takeIf { it.isNotBlank() }
                ?: abortAction("Original CSV content is missing from this batch.")
            val parsed = NativeCsvCodec.parseNativeCsv(rawCsv) as? NativeCsvParseResult.Success
                ?: abortAction("Could not re-parse Native CSV metadata.")

            var accounts = accountDao.getAllAccounts()
            var categories = categoryDao.observeAllCategories().first()

            var createdAccounts = 0
            var createdCategories = 0

            val parentsFirst = parsed.categoryRecords.sortedBy { it.parentCategoryId != null }
            for (catRec in parentsFirst) {
                val flow = catRec.flowType ?: continue
                val cleanName = catRec.name.trim().ifEmpty { continue }
                val existingById = catRec.categoryId.takeIf { it.isNotBlank() }?.let { id ->
                    categories.firstOrNull { it.id == id }
                }
                if (existingById != null) continue

                val resolvedParentId = if (catRec.parentCategoryId != null || !catRec.parentCategoryName.isNullOrBlank()) {
                    val parentById = catRec.parentCategoryId?.let { pid -> categories.firstOrNull { it.id == pid } }
                    val parentByName = catRec.parentCategoryName?.let { pname ->
                        categories.firstOrNull {
                            it.parentCategoryId == null && it.flowType == flow &&
                                it.name.trim().equals(pname.trim(), ignoreCase = true)
                        }
                    }
                    parentById?.id ?: parentByName?.id ?: run {
                        val newParentId = catRec.parentCategoryId?.takeIf { pid ->
                            categories.none { it.id == pid }
                        } ?: UUID.randomUUID().toString()
                        val parentEntity = CategoryEntity(
                            id = newParentId,
                            name = catRec.parentCategoryName?.trim()?.ifEmpty { "Imported Category" } ?: "Imported Category",
                            parentCategoryId = null,
                            flowType = flow,
                            economicClassification = if (flow == FlowType.EXPENSE) {
                                catRec.economicClassification ?: EconomicClassification.VARIABLE_ESSENTIAL
                            } else null,
                            isSystem = false,
                            isArchived = false,
                            sortOrder = (categories.maxOfOrNull { it.sortOrder } ?: 100) + 10
                        )
                        categoryDao.insertCategory(parentEntity)
                        categories = categoryDao.observeAllCategories().first()
                        createdCategories++
                        parentEntity.id
                    }
                } else null

                val existsSibling = categories.any {
                    it.parentCategoryId == resolvedParentId &&
                        it.flowType == flow &&
                        it.name.trim().equals(cleanName, ignoreCase = true)
                }
                if (!existsSibling) {
                    val newId = catRec.categoryId.takeIf { id ->
                        id.isNotBlank() && categories.none { it.id == id }
                    } ?: UUID.randomUUID().toString()
                    val parentEntity = resolvedParentId?.let { pid -> categories.firstOrNull { it.id == pid } }
                    val entity = CategoryEntity(
                        id = newId,
                        name = cleanName,
                        parentCategoryId = resolvedParentId,
                        flowType = flow,
                        economicClassification = if (flow == FlowType.EXPENSE) {
                            parentEntity?.economicClassification
                                ?: catRec.economicClassification
                                ?: EconomicClassification.VARIABLE_ESSENTIAL
                        } else null,
                        isSystem = false,
                        isArchived = catRec.isArchived,
                        sortOrder = (categories.maxOfOrNull { it.sortOrder } ?: 100) + 10
                    )
                    categoryDao.insertCategory(entity)
                    categories = categoryDao.observeAllCategories().first()
                    createdCategories++
                }
            }

            for (accRec in parsed.accountRecords) {
                val cleanName = accRec.name.trim().ifEmpty { continue }
                val existsById = accRec.accountId.isNotBlank() && accounts.any { it.id == accRec.accountId }
                val existsByName = accounts.any { it.name.trim().equals(cleanName, ignoreCase = true) }
                if (existsById || existsByName) continue

                val newAccId = accRec.accountId.takeIf { id ->
                    id.isNotBlank() && accounts.none { it.id == id }
                } ?: UUID.randomUUID().toString()
                val safeOpening = accRec.openingBalanceMinorUnits.coerceAtLeast(0L)
                val entity = AccountEntity(
                    id = newAccId,
                    name = cleanName,
                    type = accRec.type ?: AccountType.BANK,
                    currencyCode = accRec.currencyCode.ifBlank { primaryCurrencyStore.primaryCurrency.value.code },
                    openingBalanceMinorUnits = safeOpening,
                    currentBalanceMinorUnits = safeOpening,
                    lastReconciledAtEpochMillis = null,
                    lastReconciledBalanceMinorUnits = null,
                    isArchived = accRec.isArchived,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now
                )
                accountDao.insertAccount(entity)
                accounts = accountDao.getAllAccounts()
                createdAccounts++
            }

            val accountsById = accounts.associateBy { it.id }
            val categoriesById = categories.associateBy { it.id }
            val currentRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val resolvedRows = currentRows.map { row ->
                val newSrc = row.resolvedSourceAccountId ?: resolveAccountId(
                    row.rawSourceAccountId.orEmpty(),
                    row.rawSourceAccountName.orEmpty(),
                    accounts,
                    accountsById
                )
                val newDst = if (row.flowType == FlowType.INTERNAL_TRANSFER || row.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                    row.resolvedDestinationAccountId ?: resolveAccountId(
                        row.rawDestinationAccountId.orEmpty(),
                        row.rawDestinationAccountName.orEmpty(),
                        accounts,
                        accountsById
                    )
                } else row.resolvedDestinationAccountId
                val newCat = if (row.flowType == FlowType.EXPENSE || row.flowType == FlowType.INCOME) {
                    row.resolvedCategoryId ?: resolveCategoryId(
                        rawCategoryId = row.rawCategoryId.orEmpty(),
                        rawCategoryName = row.rawCategoryName.orEmpty(),
                        rawSubcategoryId = row.rawSubcategoryId.orEmpty(),
                        rawSubcategoryName = row.rawSubcategoryName.orEmpty(),
                        expectedFlowType = row.flowType,
                        categories = categories,
                        categoriesById = categoriesById
                    )
                } else row.resolvedCategoryId

                row.copy(
                    resolvedSourceAccountId = newSrc,
                    resolvedDestinationAccountId = newDst,
                    resolvedCategoryId = newCat
                )
            }

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = resolvedRows,
                accounts = accounts,
                categories = categories,
                existingTransactions = transactionDao.getAllTransactions(),
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
            "Restored $createdAccounts account(s) and $createdCategories category record(s)."
        }
    }

    suspend fun resolveNativeExternalCounterpart(
        stagingBatchId: String,
        rowId: String,
        action: OwnNameResolutionAction
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            var accounts = accountDao.getAllAccounts()
            val categories = categoryDao.observeAllCategories().first()
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val target = rows.firstOrNull { it.id == rowId }
                ?: abortAction("Staging row not found.")

            val exportedAccountId = batch.defaultAccountId

            val resolvedCounterpart: AccountEntity? = when (action) {
                is OwnNameResolutionAction.KeepUncategorized -> null
                is OwnNameResolutionAction.LinkExistingAccount -> {
                    accounts.firstOrNull { it.id == action.accountId && !it.isArchived }
                        ?: abortAction("Selected counterpart account not found or is archived.")
                }
                is OwnNameResolutionAction.CreateAndLinkAccount -> {
                    val cleanName = action.accountName.trim().ifEmpty {
                        abortAction("Account name cannot be blank.")
                    }
                    accounts.firstOrNull { it.name.trim().equals(cleanName, ignoreCase = true) }
                        ?: createAccountAtomic(cleanName, action.accountType, now).also {
                            accounts = accountDao.getAllAccounts()
                        }
                }
            }

            val updatedRow = if (resolvedCounterpart == null) {
                // Convert one-sided outside transfer to Expense/Income if user explicitly chooses not to track counterpart account
                val isIncomingToExported = exportedAccountId != null && target.resolvedDestinationAccountId == exportedAccountId
                val convertedFlow = if (isIncomingToExported) FlowType.INCOME else FlowType.EXPENSE
                val fallbackCats = ensureDefaultImportCategories(categories)
                val fallbackCatId = resolveAutoCategoryForRow(
                    rawCategory = "",
                    rawSubcategory = "",
                    description = target.note,
                    flowType = convertedFlow,
                    categories = fallbackCats,
                    categoriesById = fallbackCats.associateBy { it.id },
                    learnedCategoryMap = emptyMap()
                )
                target.copy(
                    flowType = convertedFlow,
                    resolvedSourceAccountId = exportedAccountId ?: target.resolvedSourceAccountId,
                    resolvedDestinationAccountId = null,
                    resolvedCategoryId = fallbackCatId,
                    rawReconciliationDirection = TAG_NATIVE_COUNTERPART_CONFIRMED,
                    isWarningAcknowledged = false
                )
            } else {
                val srcIsOutside = exportedAccountId != null &&
                    (target.resolvedSourceAccountId == null || target.rawSourceAccountId != exportedAccountId)
                val newSrc = if (srcIsOutside) resolvedCounterpart.id else (target.resolvedSourceAccountId ?: exportedAccountId)
                val newDst = if (srcIsOutside) (target.resolvedDestinationAccountId ?: exportedAccountId) else resolvedCounterpart.id
                if (newSrc == newDst) {
                    abortAction("Source and destination accounts cannot be the same account.")
                }
                target.copy(
                    resolvedSourceAccountId = newSrc,
                    resolvedDestinationAccountId = newDst,
                    rawReconciliationDirection = TAG_NATIVE_COUNTERPART_CONFIRMED,
                    isWarningAcknowledged = false
                )
            }

            val updatedList = rows.map { if (it.id == rowId) updatedRow else it }
            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedList,
                accounts = accounts,
                categories = categoryDao.observeAllCategories().first(),
                existingTransactions = transactionDao.getAllTransactions(),
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
        }
    }

    suspend fun updateBatchSweepMode(
        stagingBatchId: String,
        mode: SweepHandlingMode
    ): CsvActionResult<Int> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            var accounts = accountDao.getAllAccounts()
            val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
            val existingTxs = transactionDao.getAllTransactions()
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val inspection = getInspectionForBatch(batch)
            val headers = inspection?.headers.orEmpty()
            val verifiedFormat = inspection?.verifiedFormat ?: CsvDictionaries.detectVerifiedStatementFormat(headers)

            val sweepAccount = if (mode == SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT) {
                ensureSweepAccount(
                    desiredName = verifiedFormat?.defaultSweepAccountName ?: "OWealth",
                    primaryAccountId = batch.defaultAccountId,
                    accounts = accounts,
                    nowEpochMillis = now
                ).also { accounts = accountDao.getAllAccounts() }
            } else {
                null
            }

            var changed = 0
            val updatedRows = rows.map { row ->
                if (CsvDictionaries.isVerifiedProviderOutgoingExpense(row.note, headers)) {
                    return@map row
                }
                val cls = CsvDictionaries.classifySweepOrTransferNarration(
                    description = row.note,
                    rawHeaders = headers
                )
                val isSweep = row.rawReconciliationDirection == TAG_SWEEP_EXCLUDED ||
                    row.rawReconciliationDirection == TAG_SWEEP_TRACKED ||
                    cls.kind == SweepClassificationKind.VERIFIED_PROVIDER_SWEEP

                if (!isSweep) return@map row

                changed++
                if (mode == SweepHandlingMode.EXCLUDE_SWEEPS) {
                    row.copy(
                        isIncludedForCommit = false,
                        rawReconciliationDirection = TAG_SWEEP_EXCLUDED,
                        resolvedDestinationAccountId = null,
                        validationState = ImportRowValidationState.OK,
                        validationMessages = "",
                        isWarningAcknowledged = false
                    )
                } else {
                    val primaryAccId = batch.defaultAccountId ?: row.resolvedSourceAccountId
                    val isOutOfPrimary = cls.isSweepOutOfPrimaryWallet
                    val srcId = if (isOutOfPrimary) primaryAccId else sweepAccount?.id
                    val dstId = if (isOutOfPrimary) sweepAccount?.id else primaryAccId
                    row.copy(
                        isIncludedForCommit = true,
                        rawReconciliationDirection = TAG_SWEEP_TRACKED,
                        flowType = FlowType.INTERNAL_TRANSFER,
                        resolvedSourceAccountId = srcId,
                        resolvedDestinationAccountId = dstId,
                        resolvedCategoryId = null,
                        isWarningAcknowledged = false
                    )
                }
            }

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedRows,
                accounts = accounts,
                categories = categories,
                existingTransactions = existingTxs,
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
            changed
        }
    }

    suspend fun resolveOwnNameBankGroup(
        stagingBatchId: String,
        institutionKey: String,
        action: OwnNameResolutionAction
    ): CsvActionResult<Int> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            var accounts = accountDao.getAllAccounts()
            val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
            val existingTxs = transactionDao.getAllTransactions()
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val inspection = getInspectionForBatch(batch)
            val ownerFromMeta = inspection?.statementMetadata?.accountName?.takeIf { it.isNotBlank() }
            val ownerName = ownerFromMeta
                ?: batch.defaultAccountId?.let { id -> accounts.firstOrNull { it.id == id }?.name }
            val ownerIsFromMeta = ownerFromMeta != null

            val linkedAccount: AccountEntity? = when (action) {
                is OwnNameResolutionAction.KeepUncategorized -> null
                is OwnNameResolutionAction.LinkExistingAccount -> {
                    accounts.firstOrNull { it.id == action.accountId && !it.isArchived }
                        ?: abortAction("Selected account was not found or is archived.")
                }
                is OwnNameResolutionAction.CreateAndLinkAccount -> {
                    val cleanName = action.accountName.trim().ifEmpty {
                        abortAction("Account name cannot be empty.")
                    }
                    val existingByName = accounts.firstOrNull {
                        it.name.trim().equals(cleanName, ignoreCase = true)
                    }
                    existingByName ?: createAccountAtomic(
                        name = cleanName,
                        type = action.accountType,
                        nowEpochMillis = now
                    ).also { accounts = accountDao.getAllAccounts() }
                }
            }

            if (linkedAccount != null && !linkedAccount.type.isLiquidCash) {
                abortAction("Internal transfers require a liquid account (Bank, Mobile Money, or Cash).")
            }

            var updatedCount = 0
            val updatedRows = rows.map { row ->
                val cp = CsvDictionaries.extractCounterpartyInfo(row.note)
                val matchesOwn = cp != null && CsvDictionaries.evaluateOwnNameMatch(
                    ownerName = ownerName,
                    counterpartyName = cp.counterpartyName,
                    ownerNameIsFromMetadata = ownerIsFromMeta
                ) != com.argental.finance.domain.csv.OwnNameMatchQuality.NONE
                val rowInstKey = CsvDictionaries.normalizeText(
                    cp?.institutionName?.takeIf { it.isNotBlank() } ?: "Other Bank / Unspecified"
                )
                if (!matchesOwn || rowInstKey != institutionKey) return@map row

                updatedCount++
                when (action) {
                    is OwnNameResolutionAction.KeepUncategorized -> {
                        row.copy(
                            rawReconciliationDirection = TAG_OWN_NAME_EXTERNAL,
                            isWarningAcknowledged = false
                        )
                    }
                    is OwnNameResolutionAction.LinkExistingAccount,
                    is OwnNameResolutionAction.CreateAndLinkAccount -> {
                        val targetAcc = linkedAccount!!
                        val primaryId = batch.defaultAccountId ?: row.resolvedSourceAccountId
                        if (primaryId == targetAcc.id) {
                            abortAction("Cannot mark transfers as internal to the same account ('${targetAcc.name}').")
                        }
                        val isOutgoing = cp!!.direction == TransferDirectionHint.OUTGOING
                        row.copy(
                            flowType = FlowType.INTERNAL_TRANSFER,
                            resolvedSourceAccountId = if (isOutgoing) primaryId else targetAcc.id,
                            resolvedDestinationAccountId = if (isOutgoing) targetAcc.id else primaryId,
                            resolvedCategoryId = null,
                            rawReconciliationDirection = null,
                            isWarningAcknowledged = false
                        )
                    }
                }
            }

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedRows,
                accounts = accounts,
                categories = categories,
                existingTransactions = existingTxs,
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
            updatedCount
        }
    }

    suspend fun assignCategoryToCounterpartyGroup(
        stagingBatchId: String,
        normalizedCounterpartyKey: String,
        flowType: FlowType,
        categoryId: String
    ): CsvActionResult<Int> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            val accounts = accountDao.getAllAccounts()
            val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
            val existingTxs = transactionDao.getAllTransactions()
            val targetCat = categories.firstOrNull { it.id == categoryId && !it.isArchived }
                ?: abortAction("Selected category not found or is archived.")
            if (targetCat.flowType != flowType) {
                abortAction("Category '${targetCat.name}' is for ${targetCat.flowType.displayName}, not ${flowType.displayName}.")
            }

            var updated = 0
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val patched = rows.map { row ->
                if (!row.isIncludedForCommit || row.isAlreadyImported || row.flowType != flowType) {
                    return@map row
                }
                val groupKey = CsvDictionaries.extractDisplayGroupKey(row.note)?.first
                if (groupKey == normalizedCounterpartyKey) {
                    updated++
                    row.copy(resolvedCategoryId = targetCat.id)
                } else {
                    row
                }
            }

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = patched,
                accounts = accounts,
                categories = categories,
                existingTransactions = existingTxs,
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
            updated
        }
    }

    // ---------------------------------------------------------------------
    // Format Configuration, Saved Profiles & Row Actions
    // ---------------------------------------------------------------------

    suspend fun updateGenericBatchConfiguration(
        stagingBatchId: String,
        update: GenericBatchConfigUpdate
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) {
                abortAction("Format configuration is only applicable to generic CSV batches.")
            }
            val rawCsv = batch.rawCsvContent?.takeIf { it.isNotBlank() }
                ?: abortAction("Original CSV text is no longer attached to this staging batch.")

            val accounts = accountDao.getAllAccounts()
            val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
            val existingTxs = transactionDao.getAllTransactions()

            val inspection = when (
                val res = GenericCsvCodec.inspectCsv(
                    csvText = rawCsv,
                    delimiterOption = update.delimiterOption,
                    headerRowIndexOverride = update.headerRowIndexOverride
                )
            ) {
                is GenericCsvInspectionResult.Success -> res.inspection
                is GenericCsvInspectionResult.Failure -> abortAction(res.message)
            }

            val sanitizedMappings = sanitizeMappedColumns(
                mappings = update.columnMappings,
                headers = inspection.headers,
                sampleRows = inspection.sampleBodyRows
            )

            val parseResult = GenericCsvCodec.parseWithMappings(
                csvText = rawCsv,
                delimiterOption = update.delimiterOption,
                columnMappings = sanitizedMappings,
                headerRowIndexOverride = update.headerRowIndexOverride
            )
            val parsed = when (parseResult) {
                is GenericCsvParseResult.Success -> parseResult
                is GenericCsvParseResult.Failure -> abortAction(parseResult.message)
            }

            val existingMode = run {
                val curRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
                val sw = curRows.filter {
                    it.rawReconciliationDirection == TAG_SWEEP_EXCLUDED ||
                        it.rawReconciliationDirection == TAG_SWEEP_TRACKED
                }
                if (sw.isNotEmpty() && sw.all { !it.isIncludedForCommit }) {
                    SweepHandlingMode.EXCLUDE_SWEEPS
                } else {
                    SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT
                }
            }

            val (rebuiltRows, updatedBatch) = buildGenericStagingBatchAndRows(
                stagingBatchId = stagingBatchId,
                fileName = batch.fileName,
                sourceUriString = batch.sourceUriString,
                rawCsvText = rawCsv,
                parseResult = parsed,
                inspection = inspection,
                columnMappings = sanitizedMappings,
                delimiterOption = update.delimiterOption,
                dateFormatOption = update.dateFormatOption,
                numberFormatOption = update.numberFormatOption,
                convention = update.debitCreditConvention,
                defaultAccountId = update.defaultAccountId,
                matchedProfile = null,
                sweepHandlingMode = existingMode,
                accounts = accounts,
                categories = categories,
                existingTransactions = existingTxs,
                nowEpochMillis = now,
                createdAtOverride = batch.createdAtEpochMillis
            )

            val revalidated = revalidateRowsInternal(
                batch = updatedBatch,
                rows = rebuiltRows,
                accounts = accountDao.getAllAccounts(),
                categories = categories,
                existingTransactions = existingTxs,
                nowEpochMillis = now
            )

            csvImportStagingDao.deleteRowsForBatch(stagingBatchId)
            csvImportStagingDao.insertRows(revalidated)
            csvImportStagingDao.updateBatch(updatedBatch)
        }
    }

    suspend fun saveMappingProfileForBatch(
        stagingBatchId: String,
        profileName: String
    ): CsvActionResult<CsvMappingProfileEntity> {
        return executeActionAtomic {
            val cleanName = profileName.trim()
            if (cleanName.isEmpty()) abortAction("Profile name cannot be blank.")
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) {
                abortAction("Mapping profiles are only used for generic CSV formats.")
            }
            val now = timeProvider.currentTimeMillis()
            val profile = CsvMappingProfileEntity(
                id = UUID.randomUUID().toString(),
                name = cleanName,
                headerFingerprint = batch.headerFingerprint,
                headerPreview = batch.serializedHeaders,
                delimiterOption = batch.delimiterOption,
                dateFormatOption = batch.dateFormatOption,
                numberFormatOption = batch.numberFormatOption,
                debitCreditConvention = batch.debitCreditConvention,
                defaultAccountId = batch.defaultAccountId,
                serializedColumnMappings = batch.serializedColumnMappings,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                lastUsedAtEpochMillis = now
            )
            csvMappingProfileDao.insertProfile(profile)
            profile
        }
    }

    suspend fun applyMappingProfileToBatch(
        stagingBatchId: String,
        profileId: String
    ): CsvActionResult<Unit> {
        val profile = csvMappingProfileDao.getProfileById(profileId)
            ?: return CsvActionResult.Failure("Saved mapping profile not found.")
        val mappings = GenericCsvCodec.deserializeColumnMappings(profile.serializedColumnMappings)
        return updateGenericBatchConfiguration(
            stagingBatchId = stagingBatchId,
            update = GenericBatchConfigUpdate(
                delimiterOption = profile.delimiterOption,
                dateFormatOption = profile.dateFormatOption,
                numberFormatOption = profile.numberFormatOption,
                debitCreditConvention = profile.debitCreditConvention,
                defaultAccountId = profile.defaultAccountId,
                columnMappings = mappings
            )
        )
    }

    suspend fun deleteMappingProfile(profileId: String): CsvActionResult<Unit> {
        return executeActionAtomic {
            csvMappingProfileDao.deleteProfileById(profileId)
        }
    }

    suspend fun revalidateStagingBatch(stagingBatchId: String): CsvActionResult<Unit> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            val accounts = accountDao.getAllAccounts()
            val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
            val existingTxs = transactionDao.getAllTransactions()
            val currentRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = currentRows,
                accounts = accounts,
                categories = categories,
                existingTransactions = existingTxs,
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
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            val currentRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val targetRow = currentRows.firstOrNull { it.id == rowId }
                ?: abortAction("Staging row not found.")
            if (targetRow.isAlreadyImported) {
                abortAction("Already-imported rows cannot be modified.")
            }

            val cleanedDestId = when (patch.flowType) {
                FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT -> patch.destinationAccountId
                else -> null
            }
            val cleanedCatId = when (patch.flowType) {
                FlowType.INCOME, FlowType.EXPENSE -> patch.categoryId
                else -> null
            }

            val preservedTag = when {
                targetRow.rawReconciliationDirection == TAG_NATIVE_EXTERNAL_COUNTERPART &&
                    (patch.flowType == FlowType.INTERNAL_TRANSFER || patch.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) &&
                    cleanedDestId != null -> TAG_NATIVE_COUNTERPART_CONFIRMED
                else -> null
            }

            val updatedRow = targetRow.copy(
                flowType = patch.flowType,
                amountMinorUnits = patch.amountMinorUnits,
                occurredDateEpochDay = patch.occurredDateEpochDay,
                resolvedSourceAccountId = patch.sourceAccountId,
                resolvedDestinationAccountId = cleanedDestId,
                resolvedCategoryId = cleanedCatId,
                note = patch.note.trim(),
                rawReconciliationDirection = preservedTag,
                isWarningAcknowledged = false
            )

            val updatedList = currentRows.map { if (it.id == rowId) updatedRow else it }
            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedList,
                accounts = accountDao.getAllAccounts(),
                categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first()),
                existingTransactions = transactionDao.getAllTransactions(),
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
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            val row = csvImportStagingDao.getRowById(rowId)
                ?: abortAction("Staging row not found.")
            if (row.validationState != ImportRowValidationState.WARNING) {
                abortAction("Only Warning rows can be acknowledged.")
            }
            csvImportStagingDao.updateRow(row.copy(isWarningAcknowledged = acknowledged))
            csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
        }
    }

    suspend fun acknowledgeAllEligibleWarnings(stagingBatchId: String): CsvActionResult<Int> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            val rows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            var count = 0
            val updated = rows.map { row ->
                if (!row.isAlreadyImported &&
                    row.isIncludedForCommit &&
                    row.validationState == ImportRowValidationState.WARNING &&
                    !row.isWarningAcknowledged
                ) {
                    count++
                    row.copy(isWarningAcknowledged = true)
                } else {
                    row
                }
            }
            if (count > 0) {
                csvImportStagingDao.updateRows(updated)
                csvImportStagingDao.updateBatch(batch.copy(updatedAtEpochMillis = now))
            }
            count
        }
    }

    suspend fun setRowIncludedForCommit(
        stagingBatchId: String,
        rowId: String,
        included: Boolean
    ): CsvActionResult<Unit> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            val currentRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)
            val target = currentRows.firstOrNull { it.id == rowId }
                ?: abortAction("Staging row not found.")
            if (target.isAlreadyImported) {
                abortAction("Already-imported rows cannot be included for commit.")
            }
            val clearedTag = if (included && target.rawReconciliationDirection == TAG_NATIVE_RECON_AUDIT_EXCLUDED) {
                null
            } else {
                target.rawReconciliationDirection
            }
            val updatedList = currentRows.map {
                if (it.id == rowId) it.copy(isIncludedForCommit = included, rawReconciliationDirection = clearedTag) else it
            }
            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = updatedList,
                accounts = accountDao.getAllAccounts(),
                categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first()),
                existingTransactions = transactionDao.getAllTransactions(),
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
            csvImportStagingDao.updateBatchStatus(
                stagingBatchId = stagingBatchId,
                status = ImportStagingBatchStatus.DISCARDED,
                committedBatchId = null,
                updatedAtEpochMillis = timeProvider.currentTimeMillis()
            )
        }
    }

    // ---------------------------------------------------------------------
    // Commit & Safe Undo (Atomic Ledger Invariants)
    // ---------------------------------------------------------------------

    suspend fun commitStagingBatch(
        stagingBatchId: String,
        applyReconstructedOpeningBalance: Boolean = false,
        confirmStatementHistoryComplete: Boolean = false
    ): CsvActionResult<ImportBatchEntity> {
        return executeActionAtomic {
            val now = timeProvider.currentTimeMillis()
            val batch = csvImportStagingDao.getBatchById(stagingBatchId)
                ?: abortAction("Staging batch not found.")
            if (batch.status != ImportStagingBatchStatus.STAGING) {
                abortAction("This staging batch has already been ${batch.status.displayName.lowercase()}.")
            }

            val accounts = accountDao.getAllAccounts()
            val categories = ensureDefaultImportCategories(categoryDao.observeAllCategories().first())
            val currentRows = csvImportStagingDao.getRowsForBatch(stagingBatchId)

            val revalidated = revalidateRowsInternal(
                batch = batch,
                rows = currentRows,
                accounts = accounts,
                categories = categories,
                existingTransactions = transactionDao.getAllTransactions(),
                nowEpochMillis = now
            )
            csvImportStagingDao.updateRows(revalidated)

            val includedNewRows = revalidated.filter { it.isIncludedForCommit && !it.isAlreadyImported }
            val skippedAlreadyImportedCount = revalidated.count { it.isAlreadyImported }

            val unresolvedErrors = includedNewRows.filter {
                it.validationState == ImportRowValidationState.ERROR
            }
            if (unresolvedErrors.isNotEmpty()) {
                abortAction("Cannot commit: ${unresolvedErrors.size} row(s) have errors. Fix or exclude them first.")
            }

            val unacknowledgedWarnings = includedNewRows.filter {
                it.validationState == ImportRowValidationState.WARNING && !it.isWarningAcknowledged
            }
            if (unacknowledgedWarnings.isNotEmpty()) {
                abortAction(
                    "Cannot commit: ${unacknowledgedWarnings.size} Warning row(s) require explicit review and acknowledgement."
                )
            }

            if (includedNewRows.isEmpty()) {
                val detail = if (skippedAlreadyImportedCount > 0) {
                    "All $skippedAlreadyImportedCount row(s) are already in your ledger (no new transactions to commit)."
                } else {
                    "No rows are selected to commit."
                }
                abortAction(detail)
            }

            val nativeParsedMeta = if (batch.sourceFormat == ImportSourceFormat.NATIVE_V1) {
                batch.rawCsvContent?.let { NativeCsvCodec.parseNativeCsv(it) as? NativeCsvParseResult.Success }
            } else {
                null
            }
            val isIndividualNativeExport = nativeParsedMeta?.exportScope == NativeExportScope.INDIVIDUAL_ACCOUNT

            // Apply reconstructed opening balance ONLY to the statement-owning account when eligible & verified
            if (batch.sourceFormat == ImportSourceFormat.GENERIC_CSV && applyReconstructedOpeningBalance) {
                val owningAccountId = batch.defaultAccountId
                    ?: abortAction("Select the statement-owning account before applying an opening balance.")
                val owningAccount = accountDao.getAccountById(owningAccountId)
                    ?: abortAction("Statement-owning account not found.")
                if (!isAccountEligibleForStatementOpeningBalance(owningAccountId)) {
                    abortAction(
                        "Statement opening balance can only be applied to a newly created account with no existing transactions or balance."
                    )
                }
                val reconstruction = computeStatementBalanceReconstruction(
                    batch = batch,
                    rows = revalidated,
                    accounts = accounts,
                    isHistoryConfirmedCompleteByUser = confirmStatementHistoryComplete
                ) ?: abortAction("Statement balance reconstruction is unavailable for this batch.")

                if (!reconstruction.isVerifiedForOpeningBalanceApplication ||
                    reconstruction.effectiveOpeningBalanceMinorUnits == null
                ) {
                    abortAction(reconstruction.summaryMessage)
                }
                val verifiedOpening = reconstruction.effectiveOpeningBalanceMinorUnits
                if (verifiedOpening < 0L) {
                    abortAction("Derived opening balance cannot be negative.")
                }
                accountDao.updateAccount(
                    owningAccount.copy(
                        openingBalanceMinorUnits = verifiedOpening,
                        currentBalanceMinorUnits = verifiedOpening,
                        updatedAtEpochMillis = now
                    )
                )
            }

            val committedIdsSet = includedNewRows.map { it.resolvedTransactionId }.toSet()
            val clearedSingleIndividualLinks = hashSetOf<String>()
            for (row in includedNewRows) {
                val linkId = row.transferLinkId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val dbSiblings = transactionDao.getTransactionsByLinkedGroupId(linkId)
                val hasDbCounterpart = dbSiblings.any { it.id !in committedIdsSet }
                val hasBatchCounterpart = includedNewRows.any {
                    it.id != row.id && it.transferLinkId?.trim() == linkId
                }
                if (!hasDbCounterpart && !hasBatchCounterpart) {
                    if (isIndividualNativeExport) {
                        clearedSingleIndividualLinks += row.id
                    } else {
                        abortAction("Cannot commit row ${row.rowIndex}: linkedGroupId '$linkId' is missing its counterpart.")
                    }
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

                val safeOrigin = if (row.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT) {
                    TransactionOrigin.STANDARD
                } else {
                    row.origin
                }
                val effectiveLinkId = if (row.id in clearedSingleIndividualLinks) {
                    null
                } else {
                    row.transferLinkId?.trim()?.takeIf { it.isNotEmpty() }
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
                    linkedGroupId = effectiveLinkId,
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
                    is AccountingResult.Failure -> abortAction("Row ${row.rowIndex}: ${planResult.error.message}")
                    is AccountingResult.Success -> planResult.value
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

    private suspend fun evaluateBatchUndoEligibilityInternal(batchId: String): ImportBatchUndoEvaluation {
        val batch = importBatchDao.getBatchById(batchId)
            ?: return ImportBatchUndoEvaluation(null, false, emptyList(), "Import batch not found.")

        if (batch.status != ImportBatchStatus.COMMITTED) {
            return ImportBatchUndoEvaluation(
                batch = batch,
                isEligible = false,
                blockingRecords = listOf(
                    UndoBlockingRecord(batch.id, "Import Batch", batch.fileName, "This batch was already undone.")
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
                    UndoBlockingRecord(batch.id, "Import Batch", batch.fileName, "No tracked import items exist.")
                ),
                summaryMessage = "Cannot undo batch: no tracked transaction items found."
            )
        }

        val blockingRecords = mutableListOf<UndoBlockingRecord>()
        val batchTxIds = batchItems.map { it.transactionId }.toSet()
        val allTransactions = transactionDao.getAllTransactions()
        val allTransactionsById = allTransactions.associateBy { it.id }
        val allAccountsById = accountDao.getAllAccounts().associateBy { it.id }

        val untaggedInBatch = allTransactions.filter { it.importBatchId == batch.id && it.id !in batchTxIds }
        for (extraTx in untaggedInBatch) {
            blockingRecords.add(
                UndoBlockingRecord(
                    extraTx.id,
                    "External Batch Reference",
                    extraTx.note.ifBlank { extraTx.flowType.displayName },
                    "Transaction is associated with this batch but missing from the batch audit snapshot."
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
                        item.transactionId,
                        "Deleted Transaction",
                        "${item.snapshotFlowType.displayName}: ${item.snapshotNote.ifBlank { "No note" }}",
                        "Transaction was manually deleted after import."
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
                    UndoBlockingRecord(tx.id, "Edited Transaction", tx.note.ifBlank { tx.flowType.displayName }, detail)
                )
            }

            if (tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        tx.id,
                        "Reconciliation Transaction",
                        tx.note.ifBlank { "Reconciliation Adjustment" },
                        "Reconciliation adjustments are immutable audit records."
                    )
                )
            }

            val adjRec = reconciliationDao.getReconciliationByAdjustmentTransactionId(tx.id)
            if (adjRec != null) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        adjRec.id,
                        "Reconciliation Record",
                        "Reconciliation on ${LocalDate.ofEpochDay(adjRec.effectiveDateEpochDay)}",
                        "Transaction is referenced by reconciliation record ${adjRec.id}."
                    )
                )
            }

            val entries = ledgerEntryDao.getEntriesForTransaction(tx.id)
            val reversal = LedgerPostingPlanner.computeReversalDeltas(entries, allAccountsById)
            when (reversal) {
                is AccountingResult.Failure -> blockingRecords.add(
                    UndoBlockingRecord(tx.id, "Ledger Entry Error", tx.note.ifBlank { tx.flowType.displayName }, reversal.error.message)
                )
                is AccountingResult.Success -> {
                    for ((accId, delta) in reversal.value) {
                        touchedAccountIds.add(accId)
                        val prev = cumulativeReversalDeltaByAccount[accId] ?: 0L
                        cumulativeReversalDeltaByAccount[accId] = try {
                            java.lang.Math.addExact(prev, delta)
                        } catch (_: ArithmeticException) {
                            blockingRecords.add(
                                UndoBlockingRecord(accId, "Account Overflow", allAccountsById[accId]?.name ?: accId, "Reversal overflowed.")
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
                blockingRecords.add(UndoBlockingRecord(accountId, "Missing Account", accountId, "Account missing."))
                continue
            }
            if (account.isArchived) {
                blockingRecords.add(UndoBlockingRecord(account.id, "Archived Account", account.name, "Account was archived after import."))
            }

            val latestRec = reconciliationDao.getLatestActiveReconciliationForAccount(accountId)
            if (latestRec != null && latestRec.reconciledAtEpochMillis >= batch.committedAtEpochMillis) {
                blockingRecords.add(
                    UndoBlockingRecord(
                        latestRec.id,
                        "Reconciliation Lock",
                        "${account.name} reconciled on ${LocalDate.ofEpochDay(latestRec.effectiveDateEpochDay)}",
                        "Account was reconciled on or after this import batch was committed."
                    )
                )
            }

            val delta = cumulativeReversalDeltaByAccount[accountId] ?: 0L
            val resultingBalance = try {
                java.lang.Math.addExact(account.currentBalanceMinorUnits, delta)
            } catch (_: ArithmeticException) {
                blockingRecords.add(UndoBlockingRecord(account.id, "Balance Overflow", account.name, "Balance overflow."))
                continue
            }

            if (account.type.isAsset && resultingBalance < 0L) {
                blockingRecords.add(
                    UndoBlockingRecord(account.id, "Negative Asset Balance", account.name, "Undoing would leave asset account below zero.")
                )
            }
        }

        val summary = if (blockingRecords.isEmpty()) {
            "Safe to undo: all ${batchItems.size} imported transaction(s) can be cleanly reversed."
        } else {
            "Undo blocked (${blockingRecords.size} safeguard issue(s) found)."
        }

        return ImportBatchUndoEvaluation(batch, blockingRecords.isEmpty(), blockingRecords, summary)
    }

    // ---------------------------------------------------------------------
    // Internal Staging Construction & Clean Validation
    // ---------------------------------------------------------------------

    private suspend fun buildPendingGenericAnalysis(
        fileName: String,
        sourceUriString: String?,
        rawCsvText: String,
        delimiterOption: CsvDelimiterOption,
        headerRowIndexOverride: Int?,
        useMatchedProfile: Boolean
    ): CsvPreStagingResult {
        val inspectionResult = GenericCsvCodec.inspectCsv(
            csvText = rawCsvText,
            delimiterOption = delimiterOption,
            headerRowIndexOverride = headerRowIndexOverride
        )
        if (inspectionResult is GenericCsvInspectionResult.Failure) {
            return CsvPreStagingResult.Failure(inspectionResult.message)
        }
        val inspection = (inspectionResult as GenericCsvInspectionResult.Success).inspection
        val accounts = accountDao.getAllAccounts()
        val profiles = csvMappingProfileDao.observeAllProfiles().first()

        val matchedProfile = profiles
            .filter { it.headerFingerprint == inspection.headerFingerprint }
            .maxByOrNull { it.lastUsedAtEpochMillis }

        val recommendedAccount = recommendAccountFromMetadata(
            accounts = accounts,
            metadata = inspection.statementMetadata,
            fileName = fileName,
            verifiedFormat = inspection.verifiedFormat
        ) ?: matchedProfile?.defaultAccountId?.takeIf { id -> accounts.any { it.id == id && !it.isArchived } }

        val verifiedSweepCount = if (inspection.verifiedFormat != null) {
            val mappings = if (useMatchedProfile && matchedProfile != null) {
                sanitizeMappedColumns(
                    GenericCsvCodec.deserializeColumnMappings(matchedProfile.serializedColumnMappings),
                    inspection.headers,
                    inspection.sampleBodyRows
                )
            } else {
                inspection.autoDetection.columnMappings
            }
            val parsed = GenericCsvCodec.parseWithMappings(
                csvText = rawCsvText,
                delimiterOption = if (useMatchedProfile && matchedProfile != null) matchedProfile.delimiterOption else delimiterOption,
                columnMappings = mappings,
                headerRowIndexOverride = headerRowIndexOverride
            )
            if (parsed is GenericCsvParseResult.Success) {
                parsed.rows.count { row ->
                    !CsvDictionaries.isVerifiedProviderOutgoingExpense(row.rawDescription, parsed.headers) &&
                        CsvDictionaries.classifySweepOrTransferNarration(
                            description = row.rawDescription,
                            channel = row.rawChannel,
                            rawHeaders = parsed.headers
                        ).kind == SweepClassificationKind.VERIFIED_PROVIDER_SWEEP
                }
            } else 0
        } else 0

        return CsvPreStagingResult.NeedsGenericConfirmation(
            PendingGenericCsvImport(
                fileName = fileName,
                sourceUriString = sourceUriString,
                rawCsvText = rawCsvText,
                delimiterOption = delimiterOption,
                headerRowIndexOverride = headerRowIndexOverride,
                inspection = inspection,
                matchedProfile = matchedProfile,
                isUsingMatchedProfile = useMatchedProfile && matchedProfile != null,
                recommendedAccountId = recommendedAccount,
                suggestedDateFormatOption = matchedProfile?.dateFormatOption ?: inspection.dateDetection.resolvedFormat,
                detectedSweepCount = verifiedSweepCount,
                verifiedSweepAccountLabel = inspection.verifiedFormat?.defaultSweepAccountName
            )
        )
    }

    private suspend fun resolveOrCreatePrimaryAccount(
        selectedAccountId: String?,
        createAccountName: String?,
        createAccountType: AccountType,
        existingAccounts: List<AccountEntity>,
        nowEpochMillis: Long
    ): AccountEntity? {
        if (!selectedAccountId.isNullOrBlank()) {
            return existingAccounts.firstOrNull { it.id == selectedAccountId }
        }
        val cleanNewName = createAccountName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val dup = existingAccounts.firstOrNull { it.name.trim().equals(cleanNewName, ignoreCase = true) }
        if (dup != null) return dup
        return createAccountAtomic(name = cleanNewName, type = createAccountType, nowEpochMillis = nowEpochMillis)
    }

    private suspend fun createAccountAtomic(
        name: String,
        type: AccountType,
        nowEpochMillis: Long
    ): AccountEntity {
        val currency = primaryCurrencyStore.primaryCurrency.value
        val account = AccountEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            type = type,
            currencyCode = currency.code,
            openingBalanceMinorUnits = 0L,
            currentBalanceMinorUnits = 0L,
            lastReconciledAtEpochMillis = null,
            lastReconciledBalanceMinorUnits = null,
            isArchived = false,
            createdAtEpochMillis = nowEpochMillis,
            updatedAtEpochMillis = nowEpochMillis
        )
        accountDao.insertAccount(account)
        return account
    }

    private suspend fun ensureSweepAccount(
        desiredName: String,
        primaryAccountId: String?,
        accounts: List<AccountEntity>,
        nowEpochMillis: Long
    ): AccountEntity {
        val match = accounts.firstOrNull {
            !it.isArchived &&
                it.type.isLiquidCash &&
                it.id != primaryAccountId &&
                CsvDictionaries.institutionNamesMatch(it.name, desiredName)
        }
        if (match != null) return match
        val exactAny = accounts.firstOrNull { it.name.trim().equals(desiredName, ignoreCase = true) }
        if (exactAny != null) return exactAny
        return createAccountAtomic(
            name = desiredName,
            type = AccountType.MOBILE_MONEY,
            nowEpochMillis = nowEpochMillis
        )
    }

    private suspend fun ensureDefaultImportCategories(
        existing: List<CategoryEntity>
    ): List<CategoryEntity> {
        val toInsert = mutableListOf<CategoryEntity>()
        val hasUncatExpense = existing.any {
            !it.isArchived && it.flowType == FlowType.EXPENSE &&
                CsvDictionaries.normalizeText(it.name) == "uncategorized"
        }
        if (!hasUncatExpense && existing.none { it.id == UNCATEGORIZED_EXPENSE_ID }) {
            toInsert += CategoryEntity(
                id = UNCATEGORIZED_EXPENSE_ID,
                name = "Uncategorized",
                parentCategoryId = null,
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.DISCRETIONARY,
                isSystem = false,
                isArchived = false,
                sortOrder = 990
            )
        }

        val hasUncatIncome = existing.any {
            !it.isArchived && it.flowType == FlowType.INCOME &&
                CsvDictionaries.normalizeText(it.name) == "uncategorized"
        }
        if (!hasUncatIncome && existing.none { it.id == UNCATEGORIZED_INCOME_ID }) {
            toInsert += CategoryEntity(
                id = UNCATEGORIZED_INCOME_ID,
                name = "Uncategorized",
                parentCategoryId = null,
                flowType = FlowType.INCOME,
                economicClassification = null,
                isSystem = false,
                isArchived = false,
                sortOrder = 995
            )
        }

        val hasBankFees = CsvDictionaries.resolveCategoryIdForIntent(
            intent = CategoryIntent.BANK_FEES_LEVIES,
            activeCategories = existing
        ) != null
        if (!hasBankFees && existing.none { it.id == BANK_FEES_EXPENSE_ID }) {
            val housingParent = existing.firstOrNull {
                it.id == "cat-parent-housing" && !it.isArchived && it.flowType == FlowType.EXPENSE
            }
            toInsert += CategoryEntity(
                id = BANK_FEES_EXPENSE_ID,
                name = "Bank Fees & Levies",
                parentCategoryId = housingParent?.id,
                flowType = FlowType.EXPENSE,
                economicClassification = EconomicClassification.FIXED_COMMITTED,
                isSystem = false,
                isArchived = false,
                sortOrder = 980
            )
        }

        if (toInsert.isNotEmpty()) {
            categoryDao.insertCategories(toInsert)
            return categoryDao.observeAllCategories().first()
        }
        return existing
    }

    private suspend fun buildGenericStagingBatchAndRows(
        stagingBatchId: String,
        fileName: String,
        sourceUriString: String?,
        rawCsvText: String,
        parseResult: GenericCsvParseResult.Success,
        inspection: GenericCsvInspectionSuccess,
        columnMappings: Map<CsvTargetField, Int>,
        delimiterOption: CsvDelimiterOption,
        dateFormatOption: CsvDateFormatOption,
        numberFormatOption: CsvNumberFormatOption,
        convention: CsvDebitCreditConvention,
        defaultAccountId: String?,
        matchedProfile: CsvMappingProfileEntity?,
        sweepHandlingMode: SweepHandlingMode,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        existingTransactions: List<TransactionEntity>,
        nowEpochMillis: Long,
        createdAtOverride: Long? = null
    ): Pair<List<CsvImportStagingRowEntity>, CsvImportStagingBatchEntity> {
        var workingAccounts = accounts
        val resolvedDateFormat = if (dateFormatOption == CsvDateFormatOption.AUTO) {
            inspection.dateDetection.resolvedFormat
        } else {
            dateFormatOption
        }
        val dateIsAmbiguous = if (dateFormatOption == CsvDateFormatOption.AUTO) {
            inspection.dateDetection.isAmbiguous
        } else {
            false
        }
        val resolvedNumFormat = if (numberFormatOption == CsvNumberFormatOption.AUTO) {
            inspection.detectedNumberFormat
        } else {
            numberFormatOption
        }

        val verifiedFormat = parseResult.verifiedFormat ?: inspection.verifiedFormat
        val hasVerifiedSweeps = verifiedFormat != null && parseResult.rows.any { row ->
            !CsvDictionaries.isVerifiedProviderOutgoingExpense(row.rawDescription, parseResult.headers) &&
                CsvDictionaries.classifySweepOrTransferNarration(
                    description = row.rawDescription,
                    channel = row.rawChannel,
                    rawHeaders = parseResult.headers
                ).kind == SweepClassificationKind.VERIFIED_PROVIDER_SWEEP
        }

        val sweepAccount: AccountEntity? = if (hasVerifiedSweeps && sweepHandlingMode == SweepHandlingMode.TRACK_IN_SAVINGS_ACCOUNT) {
            ensureSweepAccount(
                desiredName = verifiedFormat?.defaultSweepAccountName ?: "OWealth",
                primaryAccountId = defaultAccountId,
                accounts = workingAccounts,
                nowEpochMillis = nowEpochMillis
            ).also { workingAccounts = accountDao.getAllAccounts() }
        } else {
            null
        }

        val learnedCategoryMap = buildLearnedCounterpartyCategoryMap(
            transactions = existingTransactions,
            categories = categories
        )

        val headersSerialized = CsvRfc4180Writer.encodeRow(parseResult.headers, delimiter = ',')
        val batch = CsvImportStagingBatchEntity(
            id = stagingBatchId,
            fileName = fileName,
            sourceUriString = sourceUriString,
            sourceFormat = ImportSourceFormat.GENERIC_CSV,
            schemaVersion = null,
            detectedDelimiter = parseResult.resolvedDelimiter.toString(),
            serializedHeaders = headersSerialized,
            status = ImportStagingBatchStatus.STAGING,
            committedBatchId = null,
            createdAtEpochMillis = createdAtOverride ?: nowEpochMillis,
            updatedAtEpochMillis = nowEpochMillis,
            rawCsvContent = rawCsvText,
            headerFingerprint = parseResult.headerFingerprint,
            matchedProfileId = matchedProfile?.id,
            matchedProfileName = matchedProfile?.name,
            delimiterOption = delimiterOption,
            dateFormatOption = dateFormatOption,
            resolvedDateFormatName = resolvedDateFormat.displayName,
            isDateFormatAmbiguous = dateIsAmbiguous,
            numberFormatOption = numberFormatOption,
            resolvedNumberFormatName = resolvedNumFormat.displayName,
            debitCreditConvention = convention,
            defaultAccountId = defaultAccountId,
            serializedColumnMappings = GenericCsvCodec.serializeColumnMappings(columnMappings),
            serializedColumnConfidences = GenericCsvCodec.serializeConfidenceScores(inspection.autoDetection.confidenceScores)
        )

        val fallbackCurrency = primaryCurrencyStore.primaryCurrency.value
        val rows = parseResult.rows.map { r ->
            buildInitialGenericStagingRow(
                stagingBatchId = stagingBatchId,
                rawRow = r,
                rawHeaders = parseResult.headers,
                ownerNameFromMetadata = parseResult.statementMetadata.accountName,
                dateFormat = resolvedDateFormat,
                numberFormat = resolvedNumFormat,
                convention = convention,
                defaultAccountId = defaultAccountId,
                sweepHandlingMode = sweepHandlingMode,
                sweepAccountId = sweepAccount?.id,
                fallbackCurrency = fallbackCurrency,
                accounts = workingAccounts,
                categories = categories,
                learnedCategoryMap = learnedCategoryMap
            )
        }
        return rows to batch
    }

    private fun buildInitialGenericStagingRow(
        stagingBatchId: String,
        rawRow: GenericCsvParsedRow,
        rawHeaders: List<String>,
        ownerNameFromMetadata: String?,
        dateFormat: CsvDateFormatOption,
        numberFormat: CsvNumberFormatOption,
        convention: CsvDebitCreditConvention,
        defaultAccountId: String?,
        sweepHandlingMode: SweepHandlingMode,
        sweepAccountId: String?,
        fallbackCurrency: SupportedCurrency,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        learnedCategoryMap: Map<Pair<String, FlowType>, String>
    ): CsvImportStagingRowEntity {
        val accountsById = accounts.associateBy { it.id }
        val activeAccounts = accounts.filter { !it.isArchived }
        val categoriesById = categories.associateBy { it.id }

        val rawSrcClean = rawRow.rawSourceAccount.trim().let { rawAcc ->
            if (CsvDictionaries.isChannelLikeValue(rawAcc)) "" else rawAcc
        }
        val rawDestClean = rawRow.rawDestinationAccount.trim().let { rawAcc ->
            if (CsvDictionaries.isChannelLikeValue(rawAcc)) "" else rawAcc
        }

        val explicitSource = if (rawSrcClean.isNotEmpty()) {
            resolveAccountId(rawSrcClean, rawSrcClean, accounts, accountsById)
        } else {
            null
        }
        val resolvedSource = when {
            explicitSource != null -> explicitSource
            rawSrcClean.isEmpty() -> defaultAccountId
            else -> null
        }

        val sourceCurrency = resolvedSource?.let { accountsById[it]?.currencyCode }
            ?.let { SupportedCurrency.fromCodeOrDefault(it) }
            ?: CsvDictionaries.parseCurrencyToken(rawRow.rawCurrency)
            ?: fallbackCurrency

        val parsedEpochDay = GenericCsvCodec.parseRegionalDate(rawRow.rawDate, dateFormat)
        val flowAndAmount = GenericCsvCodec.resolveFlowAndAmount(
            convention = convention,
            rawAmount = rawRow.rawAmount,
            rawDebit = rawRow.rawDebit,
            rawCredit = rawRow.rawCredit,
            rawFlowType = rawRow.rawFlowType,
            numberFormat = numberFormat,
            currency = sourceCurrency
        )

        var resolvedFlowType = flowAndAmount.flowType
        val parsedAmount = flowAndAmount.positiveAmountMinorUnits
        var resolvedDest = if (rawDestClean.isNotBlank()) {
            resolveAccountId(rawDestClean, rawDestClean, accounts, accountsById)
        } else {
            null
        }

        val isProviderOutgoingExpense = CsvDictionaries.isVerifiedProviderOutgoingExpense(
            description = rawRow.rawDescription,
            rawHeaders = rawHeaders
        )
        if (isProviderOutgoingExpense && parsedAmount != null && parsedAmount > 0L) {
            resolvedFlowType = FlowType.EXPENSE
            resolvedDest = null
        }

        var isIncluded = true
        var rowTag: String? = null
        val sweepCls = if (isProviderOutgoingExpense) {
            com.argental.finance.domain.csv.SweepNarrationClassification(SweepClassificationKind.NONE)
        } else {
            CsvDictionaries.classifySweepOrTransferNarration(
                description = rawRow.rawDescription,
                channel = rawRow.rawChannel,
                rawHeaders = rawHeaders
            )
        }

        if (sweepCls.kind == SweepClassificationKind.VERIFIED_PROVIDER_SWEEP) {
            if (sweepHandlingMode == SweepHandlingMode.EXCLUDE_SWEEPS) {
                isIncluded = false
                rowTag = TAG_SWEEP_EXCLUDED
            } else if (sweepAccountId != null && resolvedSource != null && resolvedSource != sweepAccountId) {
                rowTag = TAG_SWEEP_TRACKED
                resolvedFlowType = FlowType.INTERNAL_TRANSFER
                resolvedDest = if (sweepCls.isSweepOutOfPrimaryWallet) sweepAccountId else resolvedSource
                val adjustedSrc = if (sweepCls.isSweepOutOfPrimaryWallet) resolvedSource else sweepAccountId
                return CsvImportStagingRowEntity(
                    id = UUID.randomUUID().toString(),
                    stagingBatchId = stagingBatchId,
                    rowIndex = rawRow.dataRowIndex,
                    rawCsvRow = rawRow.rawCsvRow,
                    rawSchemaVersion = null,
                    rawTransactionId = null,
                    rawFlowType = rawRow.rawFlowType.ifBlank { null },
                    rawAmountMinorUnits = rawRow.rawAmount.ifBlank { rawRow.rawDebit.ifBlank { rawRow.rawCredit } }.ifBlank { null },
                    rawCurrencyCode = rawRow.rawCurrency.ifBlank { null },
                    rawOccurredDate = rawRow.rawDate,
                    rawSourceAccountId = null,
                    rawSourceAccountName = rawSrcClean.ifBlank { null },
                    rawDestinationAccountId = null,
                    rawDestinationAccountName = rawDestClean.ifBlank { sweepCls.defaultSweepAccountName },
                    rawCategoryId = null,
                    rawCategoryName = rawRow.rawCategory.ifBlank { null },
                    rawSubcategoryId = null,
                    rawSubcategoryName = rawRow.rawSubcategory.ifBlank { null },
                    rawNote = rawRow.rawDescription,
                    rawOrigin = TransactionOrigin.STANDARD.name,
                    rawTransferLinkId = null,
                    rawRecurringScheduleId = null,
                    rawReconciliationDirection = TAG_SWEEP_TRACKED,
                    rawCreatedAtEpochMillis = null,
                    rawUpdatedAtEpochMillis = null,
                    resolvedTransactionId = UUID.randomUUID().toString(),
                    flowType = FlowType.INTERNAL_TRANSFER,
                    amountMinorUnits = parsedAmount,
                    occurredDateEpochDay = parsedEpochDay,
                    resolvedSourceAccountId = adjustedSrc,
                    resolvedDestinationAccountId = resolvedDest,
                    resolvedCategoryId = null,
                    note = rawRow.rawDescription.trim(),
                    origin = TransactionOrigin.STANDARD,
                    transferLinkId = null,
                    recurringScheduleId = null,
                    validationState = ImportRowValidationState.OK,
                    isAlreadyImported = false,
                    validationMessages = "",
                    isWarningAcknowledged = false,
                    isIncludedForCommit = true,
                    committedTransactionId = null,
                    rawBankReference = rawRow.rawBankReference.ifBlank { null },
                    resolvedBankReference = rawRow.rawBankReference.trim().ifBlank { null },
                    duplicateMatchTier = null,
                    duplicateEvidenceSummary = null
                )
            }
        }

        // Own-name rule: auto-link ONLY when unambiguous; ambiguous matches stay unlinked & require user confirmation
        var finalSourceAccountId = resolvedSource
        if (!isProviderOutgoingExpense &&
            sweepCls.kind != SweepClassificationKind.VERIFIED_PROVIDER_SWEEP &&
            (resolvedFlowType == FlowType.EXPENSE || resolvedFlowType == FlowType.INCOME)
        ) {
            val cp = CsvDictionaries.extractCounterpartyInfo(rawRow.rawDescription)
            val ownerIsFromMeta = !ownerNameFromMetadata.isNullOrBlank()
            val ownerName = ownerNameFromMetadata ?: resolvedSource?.let { accountsById[it]?.name }
            if (cp != null) {
                val matchQuality = CsvDictionaries.evaluateOwnNameMatch(
                    ownerName = ownerName,
                    counterpartyName = cp.counterpartyName,
                    ownerNameIsFromMetadata = ownerIsFromMeta
                )
                val matchResult = CsvDictionaries.evaluateOwnAccountMatch(
                    institutionName = cp.institutionName,
                    counterpartyName = cp.counterpartyName,
                    ownNameQuality = matchQuality,
                    excludedAccountId = resolvedSource,
                    activeAccounts = activeAccounts
                )
                if (matchResult is OwnAccountMatchResult.Unambiguous && resolvedSource != null) {
                    resolvedFlowType = FlowType.INTERNAL_TRANSFER
                    if (cp.direction == TransferDirectionHint.OUTGOING) {
                        finalSourceAccountId = resolvedSource
                        resolvedDest = matchResult.account.id
                    } else {
                        finalSourceAccountId = matchResult.account.id
                        resolvedDest = resolvedSource
                    }
                }
            }
        }

        val resolvedCategory = when (resolvedFlowType) {
            FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT -> null
            FlowType.EXPENSE, FlowType.INCOME -> resolveAutoCategoryForRow(
                rawCategory = rawRow.rawCategory,
                rawSubcategory = rawRow.rawSubcategory,
                description = rawRow.rawDescription,
                flowType = resolvedFlowType,
                categories = categories,
                categoriesById = categoriesById,
                learnedCategoryMap = learnedCategoryMap
            )
            else -> null
        }

        val cleanBankRef = rawRow.rawBankReference.trim().ifBlank { null }

        return CsvImportStagingRowEntity(
            id = UUID.randomUUID().toString(),
            stagingBatchId = stagingBatchId,
            rowIndex = rawRow.dataRowIndex,
            rawCsvRow = rawRow.rawCsvRow,
            rawSchemaVersion = null,
            rawTransactionId = null,
            rawFlowType = rawRow.rawFlowType.ifBlank { null },
            rawAmountMinorUnits = rawRow.rawAmount.ifBlank { rawRow.rawDebit.ifBlank { rawRow.rawCredit } }.ifBlank { null },
            rawCurrencyCode = rawRow.rawCurrency.ifBlank { null },
            rawOccurredDate = rawRow.rawDate,
            rawSourceAccountId = null,
            rawSourceAccountName = rawSrcClean.ifBlank { null },
            rawDestinationAccountId = null,
            rawDestinationAccountName = rawDestClean.ifBlank { null },
            rawCategoryId = null,
            rawCategoryName = rawRow.rawCategory.ifBlank { null },
            rawSubcategoryId = null,
            rawSubcategoryName = rawRow.rawSubcategory.ifBlank { null },
            rawNote = rawRow.rawDescription,
            rawOrigin = TransactionOrigin.STANDARD.name,
            rawTransferLinkId = null,
            rawRecurringScheduleId = null,
            rawReconciliationDirection = rowTag,
            rawCreatedAtEpochMillis = null,
            rawUpdatedAtEpochMillis = null,
            resolvedTransactionId = UUID.randomUUID().toString(),
            flowType = resolvedFlowType,
            amountMinorUnits = parsedAmount,
            occurredDateEpochDay = parsedEpochDay,
            resolvedSourceAccountId = finalSourceAccountId,
            resolvedDestinationAccountId = resolvedDest,
            resolvedCategoryId = resolvedCategory,
            note = rawRow.rawDescription.trim(),
            origin = TransactionOrigin.STANDARD,
            transferLinkId = null,
            recurringScheduleId = null,
            validationState = ImportRowValidationState.OK,
            isAlreadyImported = false,
            validationMessages = "",
            isWarningAcknowledged = false,
            isIncludedForCommit = isIncluded,
            committedTransactionId = null,
            rawBankReference = rawRow.rawBankReference.ifBlank { null },
            resolvedBankReference = cleanBankRef,
            duplicateMatchTier = null,
            duplicateEvidenceSummary = null
        )
    }

    private fun resolveAutoCategoryForRow(
        rawCategory: String,
        rawSubcategory: String,
        description: String,
        flowType: FlowType,
        categories: List<CategoryEntity>,
        categoriesById: Map<String, CategoryEntity>,
        learnedCategoryMap: Map<Pair<String, FlowType>, String>
    ): String? {
        if (rawCategory.isNotBlank() || rawSubcategory.isNotBlank()) {
            resolveCategoryId("", rawCategory, "", rawSubcategory, flowType, categories, categoriesById)
                ?.let { return it }
        }

        val groupKey = CsvDictionaries.extractDisplayGroupKey(description)?.first
        if (groupKey != null) {
            learnedCategoryMap[groupKey to flowType]?.let { catId ->
                val cat = categoriesById[catId]
                if (cat != null && !cat.isArchived && cat.flowType == flowType) {
                    return cat.id
                }
            }
        }

        CsvDictionaries.matchNarrationCategoryIntent(description, flowType)?.let { intent ->
            CsvDictionaries.resolveCategoryIdForIntent(intent, categories)?.let { return it }
        }

        val uncatPreferredId = if (flowType == FlowType.INCOME) UNCATEGORIZED_INCOME_ID else UNCATEGORIZED_EXPENSE_ID
        categoriesById[uncatPreferredId]?.takeIf { !it.isArchived }?.let { return it.id }
        return categories.firstOrNull {
            !it.isArchived && it.flowType == flowType &&
                CsvDictionaries.normalizeText(it.name) == "uncategorized"
        }?.id
    }

    private fun buildLearnedCounterpartyCategoryMap(
        transactions: List<TransactionEntity>,
        categories: List<CategoryEntity>
    ): Map<Pair<String, FlowType>, String> {
        val activeCatsById = categories.filter { !it.isArchived }.associateBy { it.id }
        val uncatIds = activeCatsById.values
            .filter { CsvDictionaries.normalizeText(it.name) == "uncategorized" }
            .map { it.id }
            .toSet()

        val counts = linkedMapOf<Pair<String, FlowType>, MutableMap<String, Int>>()
        for (tx in transactions) {
            if (tx.flowType != FlowType.EXPENSE && tx.flowType != FlowType.INCOME) continue
            val catId = tx.categoryId ?: continue
            if (catId in uncatIds || catId !in activeCatsById) continue
            val groupKey = CsvDictionaries.extractDisplayGroupKey(tx.note)?.first ?: continue
            val catMap = counts.getOrPut(groupKey to tx.flowType) { linkedMapOf() }
            catMap[catId] = (catMap[catId] ?: 0) + 1
        }
        return counts.mapValues { (_, catCounts) ->
            catCounts.maxByOrNull { it.value }!!.key
        }
    }

    private fun buildInitialNativeStagingRow(
        stagingBatchId: String,
        raw: NativeCsvParsedRow,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): CsvImportStagingRowEntity {
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }

        val parsedFlow = parseEnumIgnoreCase<FlowType>(raw.flowType)
        val parsedAmount = raw.amountMinorUnits.trim().toLongOrNull()
        val parsedEpochDay = parseIsoDateEpochDay(raw.occurredDate)
        val parsedOrigin = parseEnumIgnoreCase<TransactionOrigin>(raw.origin) ?: TransactionOrigin.STANDARD
        val resolvedTxId = raw.transactionId.trim().ifEmpty { UUID.randomUUID().toString() }

        val resolvedSrc = resolveAccountId(raw.sourceAccountId, raw.sourceAccountName, accounts, accountsById)
        val resolvedDst = if (parsedFlow == FlowType.INTERNAL_TRANSFER || parsedFlow == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
            resolveAccountId(raw.destinationAccountId, raw.destinationAccountName, accounts, accountsById)
        } else null
        val resolvedCat = if (parsedFlow == FlowType.INCOME || parsedFlow == FlowType.EXPENSE) {
            resolveCategoryId(
                rawCategoryId = raw.categoryId,
                rawCategoryName = raw.categoryName,
                rawSubcategoryId = raw.subcategoryId,
                rawSubcategoryName = raw.subcategoryName,
                expectedFlowType = parsedFlow,
                categories = categories,
                categoriesById = categoriesById
            )
        } else null

        val isReconAudit = parsedFlow == FlowType.RECONCILIATION_ADJUSTMENT ||
            parsedOrigin == TransactionOrigin.RECONCILIATION_ADJUSTMENT

        val rowTag = when {
            isReconAudit -> TAG_NATIVE_RECON_AUDIT_EXCLUDED
            raw.counterpartScope == NativeCounterpartScope.OUTSIDE_EXPORT -> TAG_NATIVE_EXTERNAL_COUNTERPART
            else -> raw.reconciliationAccountDirection.trim().ifEmpty { null }
        }

        val cleanExtRef = raw.externalReference.trim().ifEmpty { null }

        return CsvImportStagingRowEntity(
            id = UUID.randomUUID().toString(),
            stagingBatchId = stagingBatchId,
            rowIndex = raw.dataRowIndex,
            rawCsvRow = raw.rawCsvRow,
            rawSchemaVersion = raw.schemaVersion,
            rawTransactionId = raw.transactionId.trim().ifEmpty { null },
            rawFlowType = raw.flowType.trim(),
            rawAmountMinorUnits = raw.amountMinorUnits.trim(),
            rawCurrencyCode = raw.currencyCode.trim(),
            rawOccurredDate = raw.occurredDate.trim(),
            rawSourceAccountId = raw.sourceAccountId.trim(),
            rawSourceAccountName = raw.sourceAccountName.trim(),
            rawDestinationAccountId = raw.destinationAccountId.trim().ifEmpty { null },
            rawDestinationAccountName = raw.destinationAccountName.trim().ifEmpty { null },
            rawCategoryId = raw.categoryId.trim().ifEmpty { null },
            rawCategoryName = raw.categoryName.trim().ifEmpty { null },
            rawSubcategoryId = raw.subcategoryId.trim().ifEmpty { null },
            rawSubcategoryName = raw.subcategoryName.trim().ifEmpty { null },
            rawNote = raw.note,
            rawOrigin = raw.origin.trim(),
            rawTransferLinkId = raw.transferLinkId.trim().ifEmpty { null },
            rawRecurringScheduleId = raw.recurringScheduleId.trim().ifEmpty { null },
            rawReconciliationDirection = rowTag,
            rawCreatedAtEpochMillis = raw.createdAtEpochMillis.trim().toLongOrNull(),
            rawUpdatedAtEpochMillis = raw.updatedAtEpochMillis.trim().toLongOrNull(),
            resolvedTransactionId = resolvedTxId,
            flowType = parsedFlow,
            amountMinorUnits = parsedAmount,
            occurredDateEpochDay = parsedEpochDay,
            resolvedSourceAccountId = resolvedSrc,
            resolvedDestinationAccountId = resolvedDst,
            resolvedCategoryId = resolvedCat,
            note = raw.note.trim(),
            origin = parsedOrigin,
            transferLinkId = raw.transferLinkId.trim().ifEmpty { null },
            recurringScheduleId = raw.recurringScheduleId.trim().ifEmpty { null },
            validationState = ImportRowValidationState.ERROR,
            isAlreadyImported = false,
            validationMessages = "",
            isWarningAcknowledged = false,
            isIncludedForCommit = !isReconAudit,
            committedTransactionId = null,
            rawBankReference = cleanExtRef,
            resolvedBankReference = cleanExtRef
        )
    }

    private fun revalidateRowsInternal(
        batch: CsvImportStagingBatchEntity,
        rows: List<CsvImportStagingRowEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        existingTransactions: List<TransactionEntity>,
        nowEpochMillis: Long
    ): List<CsvImportStagingRowEntity> {
        val isGeneric = batch.sourceFormat == ImportSourceFormat.GENERIC_CSV
        val todayEpochDay = LedgerPostingPlanner.epochDayFromMillis(nowEpochMillis)
        val accountsById = accounts.associateBy { it.id }
        val activeAccounts = accounts.filter { !it.isArchived }
        val activeAccountsByLowerName = activeAccounts.groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val allAccountsByLowerName = accounts.groupBy { it.name.trim().lowercase(Locale.ROOT) }
        val categoriesById = categories.associateBy { it.id }
        val existingTxById = existingTransactions.associateBy { it.id }

        val inspection = if (isGeneric) getInspectionForBatch(batch) else null
        val headers = inspection?.headers.orEmpty()
        val batchMetadataCurrency = inspection?.statementMetadata?.currencyCode
            ?.let { CsvDictionaries.parseCurrencyToken(it)?.code ?: it }
        val ownerFromMeta = inspection?.statementMetadata?.accountName?.takeIf { it.isNotBlank() }
        val ownerName = ownerFromMeta
            ?: batch.defaultAccountId?.let { id -> accountsById[id]?.name }
        val ownerIsFromMeta = ownerFromMeta != null

        val existingByExternalRef = existingTransactions
            .mapNotNull { tx -> tx.externalReference?.trim()?.takeIf { it.isNotEmpty() }?.let { it to tx } }
            .groupBy({ it.first.lowercase(Locale.ROOT) }, { it.second })

        val csvBankRefCounts = rows
            .filter { it.isIncludedForCommit }
            .mapNotNull { it.resolvedBankReference?.trim()?.takeIf { r -> r.isNotEmpty() } }
            .groupingBy { it.lowercase(Locale.ROOT) }
            .eachCount()

        val exactKeyCountsInCsv = rows
            .filter { it.isIncludedForCommit && it.resolvedSourceAccountId != null && it.occurredDateEpochDay != null && it.amountMinorUnits != null && it.flowType != null }
            .groupingBy { exactSigKey(it.resolvedSourceAccountId!!, it.occurredDateEpochDay!!, it.amountMinorUnits!!, it.flowType!!, it.note) }
            .eachCount()

        val existingByExactSig = existingTransactions.groupBy {
            exactSigKey(it.sourceAccountId, it.occurredDateEpochDay, it.amountMinorUnits, it.flowType, it.note)
        }

        val exactSigOrdinalTracker = hashMapOf<String, Int>()
        val looseCsvCounts = rows
            .filter { it.isIncludedForCommit && it.resolvedSourceAccountId != null && it.occurredDateEpochDay != null && it.amountMinorUnits != null && it.flowType != null }
            .groupingBy { looseSigKey(it.resolvedSourceAccountId!!, it.occurredDateEpochDay!!, it.amountMinorUnits!!, it.flowType!!) }
            .eachCount()
        val existingByLooseSig = existingTransactions.groupBy {
            looseSigKey(it.sourceAccountId, it.occurredDateEpochDay, it.amountMinorUnits, it.flowType)
        }
        val looseSigOrdinalTracker = hashMapOf<String, Int>()

        val seenTxIdsInBatch = hashSetOf<String>()

        return rows.map { row ->
            if (!row.isIncludedForCommit && row.rawReconciliationDirection == TAG_SWEEP_EXCLUDED) {
                return@map row.copy(
                    validationState = ImportRowValidationState.OK,
                    validationMessages = "",
                    isWarningAcknowledged = false,
                    duplicateMatchTier = null,
                    duplicateEvidenceSummary = null
                )
            }

            val errors = mutableListOf<String>()
            val warnings = mutableListOf<String>()
            var duplicateTier: Int? = null
            var duplicateEvidence: String? = null
            var alreadyImported = false

            if (!isGeneric) {
                val ver = row.rawSchemaVersion?.trim()
                if (ver != NativeCsvCodec.SCHEMA_VERSION_1 && ver != NativeCsvCodec.SCHEMA_VERSION_2) {
                    errors += "Unsupported schemaVersion '${row.rawSchemaVersion.orEmpty()}'."
                }
            }

            if (row.resolvedTransactionId.isBlank()) {
                errors += "Transaction ID could not be assigned."
            } else if (!seenTxIdsInBatch.add(row.resolvedTransactionId)) {
                errors += "Duplicate transactionId '${row.resolvedTransactionId}' appears multiple times in this CSV."
            }

            if (isGeneric && batch.isDateFormatAmbiguous) {
                warnings += "Date format auto-detected (all days <= 12); confirm DD/MM vs MM/DD in Format & Mapping."
            }

            val flowType = row.flowType
            if (flowType == null) errors += "Transaction direction/flow type could not be determined."
            val amountMinorUnits = row.amountMinorUnits
            if (amountMinorUnits == null || amountMinorUnits <= 0L) errors += "Amount is missing, zero, or invalid."
            val occurredDateEpochDay = row.occurredDateEpochDay
            if (occurredDateEpochDay == null) {
                errors += "Date '${row.rawOccurredDate.orEmpty()}' could not be parsed."
            } else if (occurredDateEpochDay > todayEpochDay) {
                errors += "Transaction date cannot be in the future."
            }

            val existingTx = if (!isGeneric) existingTxById[row.resolvedTransactionId] else null
            if (existingTx != null) {
                val diffs = findExistingTransactionConflicts(existingTx, row)
                if (diffs.isEmpty()) {
                    alreadyImported = true
                    duplicateTier = 1
                    duplicateEvidence = "Already in ledger (ID '${existingTx.id}')."
                } else {
                    duplicateTier = 1
                    errors += "Transaction ID '${existingTx.id}' conflicts with existing ledger record."
                }
            }

            if (!alreadyImported &&
                !row.isIncludedForCommit &&
                row.rawReconciliationDirection == TAG_NATIVE_RECON_AUDIT_EXCLUDED
            ) {
                return@map row.copy(
                    validationState = ImportRowValidationState.OK,
                    isAlreadyImported = false,
                    validationMessages = "Reconciliation adjustment audit record excluded (cannot be imported via CSV).",
                    isWarningAcknowledged = false,
                    duplicateMatchTier = null,
                    duplicateEvidenceSummary = null
                )
            }

            if (!alreadyImported &&
                (flowType == FlowType.RECONCILIATION_ADJUSTMENT || row.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT)
            ) {
                errors += "Reconciliation adjustments cannot be imported via CSV."
            }

            val sourceAccount = row.resolvedSourceAccountId?.let { accountsById[it] }
            if (sourceAccount == null) {
                val hint = row.rawSourceAccountName.orEmpty().ifBlank { row.rawSourceAccountId.orEmpty() }
                if (!isGeneric && row.rawReconciliationDirection == TAG_NATIVE_EXTERNAL_COUNTERPART) {
                    errors += "External source account '${hint.ifBlank { "(blank)" }}' is outside this export — resolve counterpart account."
                } else {
                    warnings += "Source account '${hint.ifBlank { "(blank)" }}' is missing — choose an import account."
                }
            } else {
                if (sourceAccount.isArchived) {
                    warnings += "Source account '${sourceAccount.name}' is archived."
                }
                val rowCcy = row.rawCurrencyCode?.trim()?.takeIf { it.isNotEmpty() } ?: batchMetadataCurrency
                if (!rowCcy.isNullOrBlank() && !rowCcy.equals(sourceAccount.currencyCode, ignoreCase = true)) {
                    warnings += "Currency '$rowCcy' differs from '${sourceAccount.name}' (${sourceAccount.currencyCode})."
                }
            }

            val destAccount = row.resolvedDestinationAccountId?.let { accountsById[it] }
            if (flowType == FlowType.INTERNAL_TRANSFER || flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) {
                if (destAccount == null) {
                    val hint = row.rawDestinationAccountName.orEmpty().ifBlank { row.rawDestinationAccountId.orEmpty() }
                    val ambiguityHint = describeAccountMatchIssue(
                        rawId = row.rawDestinationAccountId.orEmpty(),
                        rawName = row.rawDestinationAccountName.orEmpty(),
                        activeByLowerName = activeAccountsByLowerName,
                        allByLowerName = allAccountsByLowerName
                    )
                    if (!isGeneric && row.rawReconciliationDirection == TAG_NATIVE_EXTERNAL_COUNTERPART) {
                        errors += "Transfer involves external account '${hint.ifBlank { "(blank)" }}' outside this export — resolve counterpart account."
                    } else {
                        warnings += "Destination account '${hint.ifBlank { "(blank)" }}' $ambiguityHint."
                    }
                } else {
                    if (destAccount.isArchived) {
                        warnings += "Destination account '${destAccount.name}' is archived."
                    }
                    if (sourceAccount != null && sourceAccount.id == destAccount.id) {
                        errors += "Source and destination accounts cannot be identical ('${sourceAccount.name}')."
                    }
                    if (!isGeneric &&
                        row.rawReconciliationDirection == TAG_NATIVE_EXTERNAL_COUNTERPART &&
                        sourceAccount != null
                    ) {
                        val counterpartName = if (row.rawSourceAccountId != batch.defaultAccountId) {
                            sourceAccount.name
                        } else {
                            destAccount.name
                        }
                        warnings += "Transfer involves counterpart account '$counterpartName' from outside this individual-account export — verify counterpart before importing."
                    }
                }
            }

            // Explicit self/savings-app cue & ambiguous own-name confirmation checks
            if (isGeneric && (flowType == FlowType.EXPENSE || flowType == FlowType.INCOME) &&
                row.rawReconciliationDirection != TAG_OWN_NAME_EXTERNAL &&
                !CsvDictionaries.isVerifiedProviderOutgoingExpense(row.note, headers)
            ) {
                val sweepCls = CsvDictionaries.classifySweepOrTransferNarration(
                    description = row.note,
                    rawHeaders = headers
                )
                if (sweepCls.kind == SweepClassificationKind.POSSIBLE_INTERNAL_TRANSFER && sweepCls.message != null) {
                    warnings += sweepCls.message
                } else {
                    val cp = CsvDictionaries.extractCounterpartyInfo(row.note)
                    val matchQuality = if (cp != null) {
                        CsvDictionaries.evaluateOwnNameMatch(
                            ownerName = ownerName,
                            counterpartyName = cp.counterpartyName,
                            ownerNameIsFromMetadata = ownerIsFromMeta
                        )
                    } else {
                        com.argental.finance.domain.csv.OwnNameMatchQuality.NONE
                    }
                    if (cp != null && matchQuality != com.argental.finance.domain.csv.OwnNameMatchQuality.NONE) {
                        val eval = CsvDictionaries.evaluateOwnAccountMatch(
                            institutionName = cp.institutionName,
                            counterpartyName = cp.counterpartyName,
                            ownNameQuality = matchQuality,
                            excludedAccountId = batch.defaultAccountId ?: row.resolvedSourceAccountId,
                            activeAccounts = activeAccounts
                        )
                        val reasonText = when (eval) {
                            is OwnAccountMatchResult.Ambiguous -> eval.reason
                            else -> "Own-name transfer to ${cp.institutionName ?: "external bank"} requires confirmation — link an account or keep as ${flowType.displayName}."
                        }
                        warnings += reasonText
                    }
                }
            }

            val category = row.resolvedCategoryId?.let { categoriesById[it] }
            if (flowType == FlowType.INCOME || flowType == FlowType.EXPENSE) {
                if (category == null) {
                    warnings += "Category is missing — assign a category or Uncategorized."
                } else {
                    if (category.isArchived) warnings += "Category '${category.name}' is archived."
                    if (category.flowType != flowType) {
                        errors += "Category '${category.name}' does not match ${flowType.displayName}."
                    }
                }
            }

            if (existingTx == null && isGeneric) {
                val bankRef = row.resolvedBankReference?.trim()?.takeIf { it.isNotEmpty() && !GenericCsvCodec.isEmptyAmountPlaceholder(it) }
                if (bankRef != null) {
                    val refKey = bankRef.lowercase(Locale.ROOT)
                    val dbMatches = existingByExternalRef[refKey].orEmpty()
                    if (dbMatches.isNotEmpty()) {
                        duplicateTier = 2
                        duplicateEvidence = "Matches existing bank ref '$bankRef'."
                        warnings += "Possible duplicate (Bank Reference '$bankRef') already in ledger."
                    } else if (row.isIncludedForCommit && (csvBankRefCounts[refKey] ?: 0) > 1) {
                        duplicateTier = 2
                        warnings += "Duplicate Bank Reference '$bankRef' appears multiple times in this CSV."
                    }
                }
            }

            if (!alreadyImported &&
                duplicateTier == null &&
                sourceAccount != null &&
                occurredDateEpochDay != null &&
                amountMinorUnits != null &&
                flowType != null
            ) {
                val exactKey = exactSigKey(sourceAccount.id, occurredDateEpochDay, amountMinorUnits, flowType, row.note)
                val exactOrdinal = if (row.isIncludedForCommit) {
                    exactSigOrdinalTracker.merge(exactKey, 1, Int::plus) ?: 1
                } else 0
                val exactDbMatches = existingByExactSig[exactKey].orEmpty()
                val exactCsvCount = if (row.isIncludedForCommit) exactKeyCountsInCsv[exactKey] ?: 1 else 0

                if (exactDbMatches.isNotEmpty() && exactOrdinal <= exactDbMatches.size) {
                    duplicateTier = 3
                    duplicateEvidence = "Already in ledger (Account + Date + Amount + Note)."
                    warnings += "Possible duplicate matching existing ledger transaction (#$exactOrdinal of $exactCsvCount)."
                } else if (row.isIncludedForCommit && exactCsvCount > 1 && exactDbMatches.isEmpty() && !isGeneric) {
                    duplicateTier = 3
                    warnings += "Repeated identical row in CSV ($exactCsvCount times)."
                } else if (exactDbMatches.isEmpty() && exactCsvCount <= 1) {
                    val looseKey = looseSigKey(sourceAccount.id, occurredDateEpochDay, amountMinorUnits, flowType)
                    val looseOrdinal = if (row.isIncludedForCommit) {
                        looseSigOrdinalTracker.merge(looseKey, 1, Int::plus) ?: 1
                    } else 0
                    val looseDbMatches = existingByLooseSig[looseKey].orEmpty()
                    val looseCsvCount = if (row.isIncludedForCommit) looseCsvCounts[looseKey] ?: 1 else 0
                    if (looseDbMatches.isNotEmpty() && looseOrdinal <= looseDbMatches.size) {
                        duplicateTier = 4
                        warnings += "Possible duplicate (same account, date & amount already in ledger)."
                    } else if (row.isIncludedForCommit && looseCsvCount > 2) {
                        duplicateTier = 4
                        warnings += "Multiple CSV rows ($looseCsvCount) share this account, date & amount."
                    }
                }
            }

            val finalState = when {
                alreadyImported -> ImportRowValidationState.OK
                errors.isNotEmpty() -> ImportRowValidationState.ERROR
                warnings.isNotEmpty() -> ImportRowValidationState.WARNING
                else -> ImportRowValidationState.OK
            }

            val combinedMsg = (errors + warnings).joinToString(separator = "\n")
            val keepAck = finalState == ImportRowValidationState.WARNING &&
                row.isWarningAcknowledged &&
                row.validationMessages == combinedMsg

            row.copy(
                validationState = finalState,
                isAlreadyImported = alreadyImported,
                validationMessages = combinedMsg,
                isWarningAcknowledged = keepAck,
                isIncludedForCommit = if (alreadyImported) false else row.isIncludedForCommit,
                duplicateMatchTier = duplicateTier,
                duplicateEvidenceSummary = duplicateEvidence
            )
        }
    }

    // ---------------------------------------------------------------------
    // Low-level Helpers
    // ---------------------------------------------------------------------

    private fun detectSourceFormat(csvText: String): ImportSourceFormat {
        val delimiter = GenericCsvCodec.detectDelimiter(csvText)
        val firstRecord = com.argental.finance.domain.csv.CsvRfc4180Parser
            .parseAllRecords(csvText, delimiter = delimiter, maxRecords = 2)
            as? com.argental.finance.domain.csv.CsvRawParseResult.Success
        val firstFields = firstRecord?.document?.records?.firstOrNull()?.fields.orEmpty()
        return if (firstFields.contains("schemaVersion") && firstFields.contains("transactionId")) {
            ImportSourceFormat.NATIVE_V1
        } else {
            ImportSourceFormat.GENERIC_CSV
        }
    }

    private fun sanitizeMappedColumns(
        mappings: Map<CsvTargetField, Int>,
        headers: List<String>,
        sampleRows: List<List<String>>
    ): Map<CsvTargetField, Int> {
        var cleaned = mappings
        for (accountField in listOf(CsvTargetField.SOURCE_ACCOUNT, CsvTargetField.DESTINATION_ACCOUNT)) {
            val colIdx = cleaned[accountField] ?: continue
            val headerName = headers.getOrNull(colIdx).orEmpty()
            val samples = sampleRows.take(20).mapNotNull { it.getOrNull(colIdx)?.trim()?.takeIf { v -> v.isNotEmpty() } }
            if (GenericCsvCodec.isLikelyChannelColumn(headerName, samples)) {
                cleaned = cleaned - accountField
            }
        }
        return cleaned
    }

    private fun recommendAccountFromMetadata(
        accounts: List<AccountEntity>,
        metadata: com.argental.finance.domain.csv.StatementMetadataSummary,
        fileName: String,
        verifiedFormat: VerifiedStatementFormat?
    ): String? {
        val active = accounts.filter { !it.isArchived && it.type.isLiquidCash }
        if (active.isEmpty()) return null

        verifiedFormat?.defaultWalletAccountName?.let { providerName ->
            val providerMatches = active.filter { CsvDictionaries.institutionNamesMatch(it.name, providerName) }
            if (providerMatches.size == 1) return providerMatches.first().id
        }

        val candidates = listOfNotNull(metadata.bankOrProvider, metadata.accountName, fileName)
        for (hint in candidates) {
            val matches = active.filter { CsvDictionaries.institutionNamesMatch(it.name, hint) }
            if (matches.size == 1) return matches.first().id
        }
        return if (active.size == 1) active.first().id else null
    }

    private suspend fun loadFilteredTransactions(filter: CsvExportFilter): List<TransactionEntity> {
        return transactionDao.getAllTransactions()
            .asSequence()
            .filter { tx ->
                val matchStart = filter.startEpochDay?.let { tx.occurredDateEpochDay >= it } ?: true
                val matchEnd = filter.endEpochDay?.let { tx.occurredDateEpochDay <= it } ?: true
                val matchAccount = filter.accountId?.let { id ->
                    tx.sourceAccountId == id || tx.destinationAccountId == id
                } ?: true
                val matchFlow = filter.flowType?.let { tx.flowType == it } ?: true
                matchStart && matchEnd && matchAccount && matchFlow
            }
            .sortedWith(compareBy<TransactionEntity> { it.occurredDateEpochDay }.thenBy { it.createdAtEpochMillis })
            .toList()
    }

    private fun exactSigKey(
        accountId: String,
        dateEpochDay: Long,
        amountMinorUnits: Long,
        flowType: FlowType,
        note: String
    ): String = "$accountId|$dateEpochDay|$amountMinorUnits|${flowType.name}|${CsvDictionaries.normalizeText(note)}"

    private fun looseSigKey(
        accountId: String,
        dateEpochDay: Long,
        amountMinorUnits: Long,
        flowType: FlowType
    ): String = "$accountId|$dateEpochDay|$amountMinorUnits|${flowType.name}"

    private fun resolveAccountId(
        rawId: String,
        rawName: String,
        accounts: List<AccountEntity>,
        accountsById: Map<String, AccountEntity>
    ): String? {
        val id = rawId.trim()
        if (id.isNotEmpty()) accountsById[id]?.let { return it.id }
        val lowerName = rawName.trim().lowercase(Locale.ROOT)
        if (lowerName.isEmpty() || CsvDictionaries.isChannelLikeValue(lowerName)) return null
        val activeMatches = accounts.filter { !it.isArchived && it.name.trim().lowercase(Locale.ROOT) == lowerName }
        if (activeMatches.size == 1) return activeMatches.first().id
        val allMatches = accounts.filter { it.name.trim().lowercase(Locale.ROOT) == lowerName }
        return if (allMatches.size == 1) allMatches.first().id else null
    }

    private fun describeAccountMatchIssue(
        rawId: String,
        rawName: String,
        activeByLowerName: Map<String, List<AccountEntity>>,
        allByLowerName: Map<String, List<AccountEntity>>
    ): String {
        val target = rawName.trim().lowercase(Locale.ROOT)
        if (target.isEmpty()) return if (rawId.isBlank()) "is missing" else "was not found"
        val count = activeByLowerName[target]?.size ?: allByLowerName[target]?.size ?: 0
        return if (count > 1) "matches multiple accounts ambiguously" else "was not found"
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
        if (rawSubcategoryId.isNotBlank()) {
            categoriesById[rawSubcategoryId.trim()]?.let { return it.id }
        }
        val lowerSub = rawSubcategoryName.trim().lowercase(Locale.ROOT)
        if (lowerSub.isNotEmpty()) {
            val activeSub = categories.filter {
                !it.isArchived && it.parentCategoryId != null && it.flowType == expectedFlowType &&
                    it.name.trim().lowercase(Locale.ROOT) == lowerSub
            }
            if (activeSub.size == 1) return activeSub.first().id
        }
        if (rawCategoryId.isNotBlank()) {
            categoriesById[rawCategoryId.trim()]?.let { return it.id }
        }
        val lowerCat = rawCategoryName.trim().lowercase(Locale.ROOT)
        if (lowerCat.isEmpty()) return null
        val activeCat = categories.filter {
            !it.isArchived && it.flowType == expectedFlowType &&
                it.name.trim().lowercase(Locale.ROOT) == lowerCat
        }
        return if (activeCat.size == 1) activeCat.first().id else null
    }

    private fun findExistingTransactionConflicts(existing: TransactionEntity, row: CsvImportStagingRowEntity): List<String> {
        val diffs = mutableListOf<String>()
        if (existing.flowType != row.flowType) diffs += "flowType"
        if (existing.amountMinorUnits != row.amountMinorUnits) diffs += "amount"
        if (existing.occurredDateEpochDay != row.occurredDateEpochDay) diffs += "occurredDate"
        if (existing.sourceAccountId != row.resolvedSourceAccountId) diffs += "sourceAccount"
        if (existing.destinationAccountId != row.resolvedDestinationAccountId) diffs += "destinationAccount"
        if (existing.categoryId != row.resolvedCategoryId) diffs += "category"
        if (existing.note.trim() != row.note.trim()) diffs += "note"
        return diffs
    }

    private fun findSnapshotDrift(tx: TransactionEntity, item: ImportBatchItemEntity): List<String> {
        val diffs = mutableListOf<String>()
        if (tx.flowType != item.snapshotFlowType) diffs += "flowType"
        if (tx.amountMinorUnits != item.snapshotAmountMinorUnits) diffs += "amount"
        if (tx.sourceAccountId != item.snapshotSourceAccountId) diffs += "sourceAccount"
        if (tx.destinationAccountId != item.snapshotDestinationAccountId) diffs += "destinationAccount"
        if (tx.categoryId != item.snapshotCategoryId) diffs += "category"
        if (tx.occurredDateEpochDay != item.snapshotOccurredDateEpochDay) diffs += "date"
        if (tx.note.trim() != item.snapshotNote.trim()) diffs += "note"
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

    private suspend inline fun <T> executeActionAtomic(crossinline block: suspend () -> T): CsvActionResult<T> {
        return try {
            CsvActionResult.Success(transactionRunner.runInTransaction { block() })
        } catch (e: CsvAbortException) {
            CsvActionResult.Failure(e.message ?: "CSV operation failed.")
        }
    }

    private fun abortAction(message: String): Nothing = throw CsvAbortException(message)

    private class CsvAbortException(message: String) : RuntimeException(message)
}
