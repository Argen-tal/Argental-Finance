package com.argental.finance.data.local.converter

import androidx.room.TypeConverter
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportBatchStatus
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import com.argental.finance.domain.model.ImportStagingBatchStatus
import com.argental.finance.domain.model.LedgerAccountKind
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
import com.argental.finance.domain.model.TransactionOrigin

class ArgentalTypeConverters {

    @TypeConverter
    fun fromAccountType(value: AccountType): String = value.name

    @TypeConverter
    fun toAccountType(value: String): AccountType = AccountType.valueOf(value)

    @TypeConverter
    fun fromFlowType(value: FlowType): String = value.name

    @TypeConverter
    fun toFlowType(value: String): FlowType = FlowType.valueOf(value)

    @TypeConverter
    fun fromEconomicClassification(value: EconomicClassification?): String? = value?.name

    @TypeConverter
    fun toEconomicClassification(value: String?): EconomicClassification? =
        value?.let { EconomicClassification.valueOf(it) }

    @TypeConverter
    fun fromLedgerDirection(value: LedgerDirection): String = value.name

    @TypeConverter
    fun toLedgerDirection(value: String): LedgerDirection = LedgerDirection.valueOf(value)

    @TypeConverter
    fun fromLedgerAccountKind(value: LedgerAccountKind): String = value.name

    @TypeConverter
    fun toLedgerAccountKind(value: String): LedgerAccountKind = LedgerAccountKind.valueOf(value)

    @TypeConverter
    fun fromTransactionOrigin(value: TransactionOrigin): String = value.name

    @TypeConverter
    fun toTransactionOrigin(value: String): TransactionOrigin = TransactionOrigin.valueOf(value)

    @TypeConverter
    fun fromRecurrenceFrequency(value: RecurrenceFrequency): String = value.name

    @TypeConverter
    fun toRecurrenceFrequency(value: String): RecurrenceFrequency =
        RecurrenceFrequency.valueOf(value)

    @TypeConverter
    fun fromRecurringScheduleStatus(value: RecurringScheduleStatus): String = value.name

    @TypeConverter
    fun toRecurringScheduleStatus(value: String): RecurringScheduleStatus =
        RecurringScheduleStatus.valueOf(value)

    @TypeConverter
    fun fromReconciliationReason(value: ReconciliationReason): String = value.name

    @TypeConverter
    fun toReconciliationReason(value: String): ReconciliationReason =
        ReconciliationReason.valueOf(value)

    @TypeConverter
    fun fromReconciliationStatus(value: ReconciliationStatus): String = value.name

    @TypeConverter
    fun toReconciliationStatus(value: String): ReconciliationStatus =
        ReconciliationStatus.valueOf(value)

    @TypeConverter
    fun fromImportSourceFormat(value: ImportSourceFormat): String = value.name

    @TypeConverter
    fun toImportSourceFormat(value: String): ImportSourceFormat =
        ImportSourceFormat.valueOf(value)

    @TypeConverter
    fun fromImportStagingBatchStatus(value: ImportStagingBatchStatus): String = value.name

    @TypeConverter
    fun toImportStagingBatchStatus(value: String): ImportStagingBatchStatus =
        ImportStagingBatchStatus.valueOf(value)

    @TypeConverter
    fun fromImportRowValidationState(value: ImportRowValidationState): String = value.name

    @TypeConverter
    fun toImportRowValidationState(value: String): ImportRowValidationState =
        ImportRowValidationState.valueOf(value)

    @TypeConverter
    fun fromImportBatchStatus(value: ImportBatchStatus): String = value.name

    @TypeConverter
    fun toImportBatchStatus(value: String): ImportBatchStatus =
        ImportBatchStatus.valueOf(value)

    @TypeConverter
    fun fromCsvDelimiterOption(value: CsvDelimiterOption): String = value.name

    @TypeConverter
    fun toCsvDelimiterOption(value: String): CsvDelimiterOption =
        CsvDelimiterOption.valueOf(value)

    @TypeConverter
    fun fromCsvDateFormatOption(value: CsvDateFormatOption): String = value.name

    @TypeConverter
    fun toCsvDateFormatOption(value: String): CsvDateFormatOption =
        CsvDateFormatOption.valueOf(value)

    @TypeConverter
    fun fromCsvNumberFormatOption(value: CsvNumberFormatOption): String = value.name

    @TypeConverter
    fun toCsvNumberFormatOption(value: String): CsvNumberFormatOption =
        CsvNumberFormatOption.valueOf(value)

    @TypeConverter
    fun fromCsvDebitCreditConvention(value: CsvDebitCreditConvention): String = value.name

    @TypeConverter
    fun toCsvDebitCreditConvention(value: String): CsvDebitCreditConvention =
        CsvDebitCreditConvention.valueOf(value)
}
