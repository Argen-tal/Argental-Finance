package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportBatchStatus
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import com.argental.finance.domain.model.ImportStagingBatchStatus
import com.argental.finance.domain.model.TransactionOrigin

@Entity(
    tableName = "csv_import_staging_batches",
    indices = [
        Index(value = ["status"]),
        Index(value = ["updatedAtEpochMillis"]),
        Index(value = ["headerFingerprint"])
    ]
)
data class CsvImportStagingBatchEntity(
    @PrimaryKey
    val id: String,
    val fileName: String,
    val sourceUriString: String? = null,
    val sourceFormat: ImportSourceFormat,
    val schemaVersion: String? = null,
    val detectedDelimiter: String = ",",
    val serializedHeaders: String = "",
    val status: ImportStagingBatchStatus = ImportStagingBatchStatus.STAGING,
    val committedBatchId: String? = null,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val rawCsvContent: String? = null,
    val headerFingerprint: String = "",
    val matchedProfileId: String? = null,
    val matchedProfileName: String? = null,
    val delimiterOption: CsvDelimiterOption = CsvDelimiterOption.AUTO,
    val dateFormatOption: CsvDateFormatOption = CsvDateFormatOption.AUTO,
    val resolvedDateFormatName: String? = null,
    val isDateFormatAmbiguous: Boolean = false,
    val numberFormatOption: CsvNumberFormatOption = CsvNumberFormatOption.AUTO,
    val resolvedNumberFormatName: String? = null,
    val debitCreditConvention: CsvDebitCreditConvention = CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME,
    val defaultAccountId: String? = null,
    val serializedColumnMappings: String = "",
    val serializedColumnConfidences: String = ""
)

@Entity(
    tableName = "csv_import_staging_rows",
    foreignKeys = [
        ForeignKey(
            entity = CsvImportStagingBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["stagingBatchId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["stagingBatchId"]),
        Index(value = ["validationState"]),
        Index(value = ["resolvedTransactionId"]),
        Index(value = ["transferLinkId"])
    ]
)
data class CsvImportStagingRowEntity(
    @PrimaryKey
    val id: String,
    val stagingBatchId: String,
    val rowIndex: Int,
    val rawCsvRow: String,
    val rawSchemaVersion: String? = null,
    val rawTransactionId: String? = null,
    val rawFlowType: String? = null,
    val rawAmountMinorUnits: String? = null,
    val rawCurrencyCode: String? = null,
    val rawOccurredDate: String? = null,
    val rawSourceAccountId: String? = null,
    val rawSourceAccountName: String? = null,
    val rawDestinationAccountId: String? = null,
    val rawDestinationAccountName: String? = null,
    val rawCategoryId: String? = null,
    val rawCategoryName: String? = null,
    val rawSubcategoryId: String? = null,
    val rawSubcategoryName: String? = null,
    val rawNote: String = "",
    val rawOrigin: String? = null,
    val rawTransferLinkId: String? = null,
    val rawRecurringScheduleId: String? = null,
    val rawReconciliationDirection: String? = null,
    val rawCreatedAtEpochMillis: Long? = null,
    val rawUpdatedAtEpochMillis: Long? = null,
    val resolvedTransactionId: String,
    val flowType: FlowType? = null,
    val amountMinorUnits: Long? = null,
    val occurredDateEpochDay: Long? = null,
    val resolvedSourceAccountId: String? = null,
    val resolvedDestinationAccountId: String? = null,
    val resolvedCategoryId: String? = null,
    val note: String = "",
    val origin: TransactionOrigin = TransactionOrigin.STANDARD,
    val transferLinkId: String? = null,
    val recurringScheduleId: String? = null,
    val validationState: ImportRowValidationState = ImportRowValidationState.ERROR,
    val isAlreadyImported: Boolean = false,
    val validationMessages: String = "",
    val isWarningAcknowledged: Boolean = false,
    val isIncludedForCommit: Boolean = true,
    val committedTransactionId: String? = null,
    val rawBankReference: String? = null,
    val resolvedBankReference: String? = null,
    val duplicateMatchTier: Int? = null,
    val duplicateEvidenceSummary: String? = null
)

@Entity(
    tableName = "import_batches",
    indices = [
        Index(value = ["committedAtEpochMillis"]),
        Index(value = ["status"])
    ]
)
data class ImportBatchEntity(
    @PrimaryKey
    val id: String,
    val stagingBatchId: String? = null,
    val fileName: String,
    val sourceFormat: ImportSourceFormat,
    val committedAtEpochMillis: Long,
    val committedRowCount: Int,
    val skippedAlreadyImportedCount: Int = 0,
    val status: ImportBatchStatus = ImportBatchStatus.COMMITTED,
    val undoneAtEpochMillis: Long? = null
)

@Entity(
    tableName = "import_batch_items",
    foreignKeys = [
        ForeignKey(
            entity = ImportBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["batchId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["batchId"]),
        Index(value = ["transactionId"])
    ]
)
data class ImportBatchItemEntity(
    @PrimaryKey
    val id: String,
    val batchId: String,
    val transactionId: String,
    val snapshotFlowType: FlowType,
    val snapshotAmountMinorUnits: Long,
    val snapshotSourceAccountId: String,
    val snapshotDestinationAccountId: String? = null,
    val snapshotCategoryId: String? = null,
    val snapshotOccurredDateEpochDay: Long,
    val snapshotNote: String,
    val snapshotLinkedGroupId: String? = null,
    val committedUpdatedAtEpochMillis: Long,
    val snapshotExternalReference: String? = null
)

@Entity(
    tableName = "csv_mapping_profiles",
    indices = [
        Index(value = ["headerFingerprint"]),
        Index(value = ["lastUsedAtEpochMillis"])
    ]
)
data class CsvMappingProfileEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val headerFingerprint: String,
    val headerPreview: String,
    val delimiterOption: CsvDelimiterOption,
    val dateFormatOption: CsvDateFormatOption,
    val numberFormatOption: CsvNumberFormatOption,
    val debitCreditConvention: CsvDebitCreditConvention,
    val defaultAccountId: String? = null,
    val serializedColumnMappings: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val lastUsedAtEpochMillis: Long
)
