package com.argental.finance.domain.csv

import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import java.time.LocalDate

data class NativeCsvParsedRow(
    val dataRowIndex: Int,
    val rawCsvRow: String,
    val columnCountMismatch: Boolean,
    val schemaVersion: String,
    val transactionId: String,
    val flowType: String,
    val occurredDate: String,
    val amountMinorUnits: String,
    val currencyCode: String,
    val sourceAccountId: String,
    val sourceAccountName: String,
    val sourceAccountType: String,
    val destinationAccountId: String,
    val destinationAccountName: String,
    val destinationAccountType: String,
    val categoryId: String,
    val categoryName: String,
    val subcategoryId: String,
    val subcategoryName: String,
    val economicClassification: String,
    val note: String,
    val origin: String,
    val transferLinkId: String,
    val recurringScheduleId: String,
    val reconciliationAccountDirection: String,
    val createdAtEpochMillis: String,
    val updatedAtEpochMillis: String
)

sealed interface NativeCsvParseResult {
    data class Success(
        val headers: List<String>,
        val rows: List<NativeCsvParsedRow>
    ) : NativeCsvParseResult

    data class Failure(val message: String) : NativeCsvParseResult
}

object NativeCsvCodec {

    const val SCHEMA_VERSION_1 = "1"

    val HEADERS: List<String> = listOf(
        "schemaVersion",
        "transactionId",
        "flowType",
        "occurredDate",
        "amountMinorUnits",
        "currencyCode",
        "sourceAccountId",
        "sourceAccountName",
        "sourceAccountType",
        "destinationAccountId",
        "destinationAccountName",
        "destinationAccountType",
        "categoryId",
        "categoryName",
        "subcategoryId",
        "subcategoryName",
        "economicClassification",
        "note",
        "origin",
        "transferLinkId",
        "recurringScheduleId",
        "reconciliationAccountDirection",
        "createdAtEpochMillis",
        "updatedAtEpochMillis"
    )

    private val REQUIRED_NATIVE_COLUMNS = setOf(
        "schemaversion",
        "transactionid",
        "flowtype",
        "occurreddate",
        "amountminorunits",
        "sourceaccountid",
        "sourceaccountname",
        "note"
    )

    fun exportTransactions(
        transactions: List<TransactionEntity>,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): String {
        val sorted = transactions.sortedWith(
            compareBy<TransactionEntity> { it.occurredDateEpochDay }
                .thenBy { it.createdAtEpochMillis }
                .thenBy { it.id }
        )

        val rows = sorted.map { tx ->
            val sourceAccount = accountsById[tx.sourceAccountId]
            val destinationAccount = tx.destinationAccountId?.let { accountsById[it] }
            val category = tx.categoryId?.let { categoriesById[it] }
            val parentCategory = category?.parentCategoryId?.let { categoriesById[it] }

            val exportParentId: String
            val exportParentName: String
            val exportSubId: String
            val exportSubName: String
            when {
                category != null && parentCategory != null && parentCategory.id != category.id -> {
                    exportParentId = parentCategory.id
                    exportParentName = parentCategory.name
                    exportSubId = category.id
                    exportSubName = category.name
                }
                category != null -> {
                    exportParentId = category.id
                    exportParentName = category.name
                    exportSubId = ""
                    exportSubName = ""
                }
                else -> {
                    exportParentId = ""
                    exportParentName = ""
                    exportSubId = ""
                    exportSubName = ""
                }
            }

            listOf(
                SCHEMA_VERSION_1,
                tx.id,
                tx.flowType.name,
                LocalDate.ofEpochDay(tx.occurredDateEpochDay).toString(),
                tx.amountMinorUnits.toString(),
                sourceAccount?.currencyCode.orEmpty(),
                tx.sourceAccountId,
                sourceAccount?.name.orEmpty(),
                sourceAccount?.type?.name.orEmpty(),
                tx.destinationAccountId.orEmpty(),
                destinationAccount?.name.orEmpty(),
                destinationAccount?.type?.name.orEmpty(),
                exportParentId,
                exportParentName,
                exportSubId,
                exportSubName,
                category?.economicClassification?.name.orEmpty(),
                tx.note,
                tx.origin.name,
                tx.linkedGroupId.orEmpty(),
                tx.recurringScheduleId.orEmpty(),
                tx.reconciliationAccountDirection?.name.orEmpty(),
                tx.createdAtEpochMillis.toString(),
                tx.updatedAtEpochMillis.toString()
            )
        }

        return CsvRfc4180Writer.write(headers = HEADERS, rows = rows)
    }

    fun parseNativeCsv(csvText: String): NativeCsvParseResult {
        val parsed = when (val result = CsvRfc4180Parser.parse(csvText)) {
            is CsvParseResult.Success -> result.document
            is CsvParseResult.Failure -> return NativeCsvParseResult.Failure(result.message)
        }

        val normalizedHeaders = parsed.headers.map { it.trim().lowercase() }
        val headerIndexByName = linkedMapOf<String, Int>()
        normalizedHeaders.forEachIndexed { idx, name ->
            if (name.isNotEmpty() && !headerIndexByName.containsKey(name)) {
                headerIndexByName[name] = idx
            }
        }

        val missingColumns = REQUIRED_NATIVE_COLUMNS.filter { !headerIndexByName.containsKey(it) }
        if (missingColumns.isNotEmpty()) {
            return NativeCsvParseResult.Failure(
                "This file does not match the Silver Finances Native CSV (v1) schema (missing: ${missingColumns.joinToString()}). Generic external CSV mapping is scheduled for Stage 13B."
            )
        }

        if (parsed.records.isEmpty()) {
            return NativeCsvParseResult.Failure("CSV file contains headers but no transaction rows.")
        }

        fun field(fields: List<String>, columnName: String): String {
            val idx = headerIndexByName[columnName.lowercase()] ?: return ""
            return fields.getOrNull(idx)?.trim().orEmpty()
        }

        fun unTrimmedField(fields: List<String>, columnName: String): String {
            val idx = headerIndexByName[columnName.lowercase()] ?: return ""
            return fields.getOrNull(idx).orEmpty()
        }

        val parsedRows = parsed.records.mapIndexed { idx, record ->
            val fields = record.fields
            NativeCsvParsedRow(
                dataRowIndex = idx + 1,
                rawCsvRow = record.rawRowText,
                columnCountMismatch = fields.size != parsed.headers.size,
                schemaVersion = field(fields, "schemaVersion"),
                transactionId = field(fields, "transactionId"),
                flowType = field(fields, "flowType"),
                occurredDate = field(fields, "occurredDate"),
                amountMinorUnits = field(fields, "amountMinorUnits"),
                currencyCode = field(fields, "currencyCode"),
                sourceAccountId = field(fields, "sourceAccountId"),
                sourceAccountName = field(fields, "sourceAccountName"),
                sourceAccountType = field(fields, "sourceAccountType"),
                destinationAccountId = field(fields, "destinationAccountId"),
                destinationAccountName = field(fields, "destinationAccountName"),
                destinationAccountType = field(fields, "destinationAccountType"),
                categoryId = field(fields, "categoryId"),
                categoryName = field(fields, "categoryName"),
                subcategoryId = field(fields, "subcategoryId"),
                subcategoryName = field(fields, "subcategoryName"),
                economicClassification = field(fields, "economicClassification"),
                note = unTrimmedField(fields, "note").trim(),
                origin = field(fields, "origin"),
                transferLinkId = field(fields, "transferLinkId"),
                recurringScheduleId = field(fields, "recurringScheduleId"),
                reconciliationAccountDirection = field(fields, "reconciliationAccountDirection"),
                createdAtEpochMillis = field(fields, "createdAtEpochMillis"),
                updatedAtEpochMillis = field(fields, "updatedAtEpochMillis")
            )
        }

        return NativeCsvParseResult.Success(
            headers = parsed.headers.map { it.trim() },
            rows = parsedRows
        )
    }
}
