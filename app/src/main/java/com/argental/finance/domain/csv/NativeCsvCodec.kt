package com.argental.finance.domain.csv

import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import java.time.LocalDate

enum class NativeExportScope(val displayName: String) {
    ALL_ACCOUNTS("All Accounts"),
    INDIVIDUAL_ACCOUNT("Individual Account")
}

enum class NativeCsvRecordType {
    ACCOUNT,
    CATEGORY,
    TRANSACTION
}

enum class NativeCounterpartScope {
    NONE,
    IN_EXPORT,
    OUTSIDE_EXPORT
}

data class NativeCsvAccountRecord(
    val accountId: String,
    val name: String,
    val type: AccountType?,
    val currencyCode: String,
    val openingBalanceMinorUnits: Long,
    val isArchived: Boolean
)

data class NativeCsvCategoryRecord(
    val categoryId: String,
    val name: String,
    val parentCategoryId: String?,
    val parentCategoryName: String?,
    val flowType: FlowType?,
    val economicClassification: EconomicClassification?,
    val isArchived: Boolean,
    val isSystem: Boolean
)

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
    val updatedAtEpochMillis: String,
    val exportScope: NativeExportScope = NativeExportScope.ALL_ACCOUNTS,
    val exportedAccountId: String = "",
    val counterpartScope: NativeCounterpartScope = NativeCounterpartScope.NONE,
    val externalReference: String = ""
)

sealed interface NativeCsvParseResult {
    data class Success(
        val headers: List<String>,
        val rows: List<NativeCsvParsedRow>,
        val schemaVersion: String = NativeCsvCodec.SCHEMA_VERSION_1,
        val exportScope: NativeExportScope = NativeExportScope.ALL_ACCOUNTS,
        val exportedAccountId: String? = null,
        val accountRecords: List<NativeCsvAccountRecord> = emptyList(),
        val categoryRecords: List<NativeCsvCategoryRecord> = emptyList()
    ) : NativeCsvParseResult

    data class Failure(val message: String) : NativeCsvParseResult
}

object NativeCsvCodec {

    const val SCHEMA_VERSION_1 = "1"
    const val SCHEMA_VERSION_2 = "2"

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

    val HEADERS_V2: List<String> = listOf(
        "schemaVersion",
        "recordType",
        "exportScope",
        "exportedAccountId",
        "transactionId",
        "flowType",
        "occurredDate",
        "amountMinorUnits",
        "currencyCode",
        "sourceAccountId",
        "sourceAccountName",
        "sourceAccountType",
        "sourceAccountOpeningBalanceMinorUnits",
        "sourceAccountArchived",
        "destinationAccountId",
        "destinationAccountName",
        "destinationAccountType",
        "counterpartScope",
        "categoryId",
        "categoryName",
        "subcategoryId",
        "subcategoryName",
        "economicClassification",
        "categoryArchived",
        "categorySystem",
        "note",
        "origin",
        "linkedGroupId",
        "recurringScheduleId",
        "reconciliationAccountDirection",
        "externalReference",
        "createdAtEpochMillis",
        "updatedAtEpochMillis"
    )

    private val REQUIRED_NATIVE_V1_COLUMNS = setOf(
        "schemaversion",
        "transactionid",
        "flowtype",
        "occurreddate",
        "amountminorunits",
        "sourceaccountid",
        "sourceaccountname",
        "note"
    )

    private val REQUIRED_NATIVE_V2_COLUMNS = setOf(
        "schemaversion",
        "recordtype",
        "exportscope",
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
        return exportAllAccounts(
            accounts = accountsById.values.toList(),
            categories = categoriesById.values.toList(),
            transactions = transactions
        )
    }

    fun exportAllAccounts(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>
    ): String {
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }

        val sortedAccounts = accounts.sortedWith(
            compareBy<AccountEntity> { it.isArchived }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        )
        val sortedCategories = categories.sortedWith(
            compareBy<CategoryEntity> { it.parentCategoryId != null }
                .thenBy { it.sortOrder }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        )
        val sortedTransactions = transactions.sortedWith(
            compareBy<TransactionEntity> { it.occurredDateEpochDay }
                .thenBy { it.createdAtEpochMillis }
                .thenBy { it.id }
        )

        val rows = buildList {
            for (acc in sortedAccounts) {
                add(
                    buildAccountRowV2(
                        account = acc,
                        exportScope = NativeExportScope.ALL_ACCOUNTS,
                        exportedAccountId = ""
                    )
                )
            }
            for (cat in sortedCategories) {
                add(
                    buildCategoryRowV2(
                        category = cat,
                        categoriesById = categoriesById,
                        exportScope = NativeExportScope.ALL_ACCOUNTS,
                        exportedAccountId = ""
                    )
                )
            }
            for (tx in sortedTransactions) {
                val hasCounterpart = !tx.destinationAccountId.isNullOrBlank()
                add(
                    buildTransactionRowV2(
                        tx = tx,
                        accountsById = accountsById,
                        categoriesById = categoriesById,
                        exportScope = NativeExportScope.ALL_ACCOUNTS,
                        exportedAccountId = "",
                        counterpartScope = if (hasCounterpart) {
                            NativeCounterpartScope.IN_EXPORT
                        } else {
                            NativeCounterpartScope.NONE
                        }
                    )
                )
            }
        }

        return CsvRfc4180Writer.write(headers = HEADERS_V2, rows = rows)
    }

    fun exportIndividualAccount(
        targetAccount: AccountEntity,
        allAccountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>,
        transactions: List<TransactionEntity>
    ): String {
        val relevantTransactions = transactions
            .filter {
                it.sourceAccountId == targetAccount.id || it.destinationAccountId == targetAccount.id
            }
            .sortedWith(
                compareBy<TransactionEntity> { it.occurredDateEpochDay }
                    .thenBy { it.createdAtEpochMillis }
                    .thenBy { it.id }
            )

        val referencedCategoryIds = linkedSetOf<String>()
        for (tx in relevantTransactions) {
            val catId = tx.categoryId ?: continue
            val cat = categoriesById[catId] ?: continue
            cat.parentCategoryId?.let { referencedCategoryIds += it }
            referencedCategoryIds += cat.id
        }

        val relevantCategories = referencedCategoryIds
            .mapNotNull { categoriesById[it] }
            .sortedWith(
                compareBy<CategoryEntity> { it.parentCategoryId != null }
                    .thenBy { it.sortOrder }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )

        val rows = buildList {
            add(
                buildAccountRowV2(
                    account = targetAccount,
                    exportScope = NativeExportScope.INDIVIDUAL_ACCOUNT,
                    exportedAccountId = targetAccount.id
                )
            )
            for (cat in relevantCategories) {
                add(
                    buildCategoryRowV2(
                        category = cat,
                        categoriesById = categoriesById,
                        exportScope = NativeExportScope.INDIVIDUAL_ACCOUNT,
                        exportedAccountId = targetAccount.id
                    )
                )
            }
            for (tx in relevantTransactions) {
                val involvesOutsideSource = tx.sourceAccountId != targetAccount.id
                val involvesOutsideDest = !tx.destinationAccountId.isNullOrBlank() &&
                    tx.destinationAccountId != targetAccount.id
                val counterpartScope = when {
                    involvesOutsideSource || involvesOutsideDest -> NativeCounterpartScope.OUTSIDE_EXPORT
                    !tx.destinationAccountId.isNullOrBlank() -> NativeCounterpartScope.IN_EXPORT
                    else -> NativeCounterpartScope.NONE
                }
                add(
                    buildTransactionRowV2(
                        tx = tx,
                        accountsById = allAccountsById,
                        categoriesById = categoriesById,
                        exportScope = NativeExportScope.INDIVIDUAL_ACCOUNT,
                        exportedAccountId = targetAccount.id,
                        counterpartScope = counterpartScope
                    )
                )
            }
        }

        return CsvRfc4180Writer.write(headers = HEADERS_V2, rows = rows)
    }

    private fun buildAccountRowV2(
        account: AccountEntity,
        exportScope: NativeExportScope,
        exportedAccountId: String
    ): List<String> = listOf(
        SCHEMA_VERSION_2,
        NativeCsvRecordType.ACCOUNT.name,
        exportScope.name,
        exportedAccountId,
        "",
        "",
        "",
        "",
        account.currencyCode,
        account.id,
        account.name,
        account.type.name,
        account.openingBalanceMinorUnits.toString(),
        account.isArchived.toString(),
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        "",
        account.createdAtEpochMillis.toString(),
        account.updatedAtEpochMillis.toString()
    )

    private fun buildCategoryRowV2(
        category: CategoryEntity,
        categoriesById: Map<String, CategoryEntity>,
        exportScope: NativeExportScope,
        exportedAccountId: String
    ): List<String> {
        val parent = category.parentCategoryId?.let { categoriesById[it] }
        val parentId = if (parent != null) parent.id else category.id
        val parentName = if (parent != null) parent.name else category.name
        val subId = if (parent != null) category.id else ""
        val subName = if (parent != null) category.name else ""

        return listOf(
            SCHEMA_VERSION_2,
            NativeCsvRecordType.CATEGORY.name,
            exportScope.name,
            exportedAccountId,
            "",
            category.flowType.name,
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            parentId,
            parentName,
            subId,
            subName,
            category.economicClassification?.name.orEmpty(),
            category.isArchived.toString(),
            category.isSystem.toString(),
            "",
            "",
            "",
            "",
            "",
            "",
            "",
            ""
        )
    }

    private fun buildTransactionRowV2(
        tx: TransactionEntity,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>,
        exportScope: NativeExportScope,
        exportedAccountId: String,
        counterpartScope: NativeCounterpartScope
    ): List<String> {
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

        return listOf(
            SCHEMA_VERSION_2,
            NativeCsvRecordType.TRANSACTION.name,
            exportScope.name,
            exportedAccountId,
            tx.id,
            tx.flowType.name,
            LocalDate.ofEpochDay(tx.occurredDateEpochDay).toString(),
            tx.amountMinorUnits.toString(),
            sourceAccount?.currencyCode.orEmpty(),
            tx.sourceAccountId,
            sourceAccount?.name.orEmpty(),
            sourceAccount?.type?.name.orEmpty(),
            sourceAccount?.openingBalanceMinorUnits?.toString().orEmpty(),
            sourceAccount?.isArchived?.toString().orEmpty(),
            tx.destinationAccountId.orEmpty(),
            destinationAccount?.name.orEmpty(),
            destinationAccount?.type?.name.orEmpty(),
            if (counterpartScope == NativeCounterpartScope.NONE) "" else counterpartScope.name,
            exportParentId,
            exportParentName,
            exportSubId,
            exportSubName,
            category?.economicClassification?.name.orEmpty(),
            category?.isArchived?.toString().orEmpty(),
            category?.isSystem?.toString().orEmpty(),
            tx.note,
            tx.origin.name,
            tx.linkedGroupId.orEmpty(),
            tx.recurringScheduleId.orEmpty(),
            tx.reconciliationAccountDirection?.name.orEmpty(),
            tx.externalReference.orEmpty(),
            tx.createdAtEpochMillis.toString(),
            tx.updatedAtEpochMillis.toString()
        )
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

        val isV2 = headerIndexByName.containsKey("recordtype")
        val missingColumns = if (isV2) {
            REQUIRED_NATIVE_V2_COLUMNS.filter { !headerIndexByName.containsKey(it) }
        } else {
            REQUIRED_NATIVE_V1_COLUMNS.filter { !headerIndexByName.containsKey(it) }
        }

        if (missingColumns.isNotEmpty()) {
            return NativeCsvParseResult.Failure(
                "This file does not match the Silver Finances Native CSV schema (missing: ${missingColumns.joinToString()})."
            )
        }

        if (parsed.records.isEmpty()) {
            return NativeCsvParseResult.Failure("CSV file contains headers but no records.")
        }

        fun field(fields: List<String>, columnName: String): String {
            val idx = headerIndexByName[columnName.lowercase()] ?: return ""
            return fields.getOrNull(idx)?.trim().orEmpty()
        }

        fun unTrimmedField(fields: List<String>, columnName: String): String {
            val idx = headerIndexByName[columnName.lowercase()] ?: return ""
            return fields.getOrNull(idx).orEmpty()
        }

        val accountRecords = mutableListOf<NativeCsvAccountRecord>()
        val categoryRecords = mutableListOf<NativeCsvCategoryRecord>()
        val txRows = mutableListOf<NativeCsvParsedRow>()

        var detectedScope = NativeExportScope.ALL_ACCOUNTS
        var detectedExportedAccountId: String? = null
        var detectedSchemaVersion = if (isV2) SCHEMA_VERSION_2 else SCHEMA_VERSION_1

        for (record in parsed.records) {
            val fields = record.fields
            val rowVersion = field(fields, "schemaVersion")
            if (rowVersion.isNotEmpty()) {
                if (rowVersion != SCHEMA_VERSION_1 && rowVersion != SCHEMA_VERSION_2) {
                    return NativeCsvParseResult.Failure(
                        "Unsupported Silver Finances CSV schemaVersion '$rowVersion' at row ${record.rowNumber}."
                    )
                }
                detectedSchemaVersion = rowVersion
            }

            if (isV2) {
                val scopeRaw = field(fields, "exportScope")
                if (scopeRaw.isNotEmpty()) {
                    enumValues<NativeExportScope>()
                        .firstOrNull { it.name.equals(scopeRaw, ignoreCase = true) }
                        ?.let { detectedScope = it }
                }
                val expAccId = field(fields, "exportedAccountId")
                if (expAccId.isNotEmpty() && detectedExportedAccountId == null) {
                    detectedExportedAccountId = expAccId
                }

                val recordTypeRaw = field(fields, "recordType")
                val recordType = enumValues<NativeCsvRecordType>()
                    .firstOrNull { it.name.equals(recordTypeRaw, ignoreCase = true) }
                    ?: if (field(fields, "transactionId").isNotEmpty()) {
                        NativeCsvRecordType.TRANSACTION
                    } else {
                        return NativeCsvParseResult.Failure(
                            "Unknown recordType '$recordTypeRaw' at row ${record.rowNumber}."
                        )
                    }

                when (recordType) {
                    NativeCsvRecordType.ACCOUNT -> {
                        val accId = field(fields, "sourceAccountId")
                        val accName = field(fields, "sourceAccountName")
                        val accType = enumValues<AccountType>().firstOrNull {
                            it.name.equals(field(fields, "sourceAccountType"), ignoreCase = true)
                        }
                        val ccy = field(fields, "currencyCode")
                        val opening = field(fields, "sourceAccountOpeningBalanceMinorUnits").toLongOrNull() ?: 0L
                        val archived = field(fields, "sourceAccountArchived").equals("true", ignoreCase = true)
                        if (accId.isNotEmpty() || accName.isNotEmpty()) {
                            accountRecords += NativeCsvAccountRecord(
                                accountId = accId,
                                name = accName,
                                type = accType,
                                currencyCode = ccy,
                                openingBalanceMinorUnits = opening,
                                isArchived = archived
                            )
                        }
                    }

                    NativeCsvRecordType.CATEGORY -> {
                        val parentId = field(fields, "categoryId")
                        val parentName = field(fields, "categoryName")
                        val subId = field(fields, "subcategoryId")
                        val subName = field(fields, "subcategoryName")
                        val flow = enumValues<FlowType>().firstOrNull {
                            it.name.equals(field(fields, "flowType"), ignoreCase = true)
                        }
                        val classification = enumValues<EconomicClassification>().firstOrNull {
                            it.name.equals(field(fields, "economicClassification"), ignoreCase = true)
                        }
                        val archived = field(fields, "categoryArchived").equals("true", ignoreCase = true)
                        val isSystem = field(fields, "categorySystem").equals("true", ignoreCase = true)

                        if (subId.isNotEmpty() || subName.isNotEmpty()) {
                            categoryRecords += NativeCsvCategoryRecord(
                                categoryId = subId,
                                name = subName,
                                parentCategoryId = parentId.ifEmpty { null },
                                parentCategoryName = parentName.ifEmpty { null },
                                flowType = flow,
                                economicClassification = classification,
                                isArchived = archived,
                                isSystem = isSystem
                            )
                        } else if (parentId.isNotEmpty() || parentName.isNotEmpty()) {
                            categoryRecords += NativeCsvCategoryRecord(
                                categoryId = parentId,
                                name = parentName,
                                parentCategoryId = null,
                                parentCategoryName = null,
                                flowType = flow,
                                economicClassification = classification,
                                isArchived = archived,
                                isSystem = isSystem
                            )
                        }
                    }

                    NativeCsvRecordType.TRANSACTION -> {
                        val counterpartRaw = field(fields, "counterpartScope")
                        val counterpartScope = enumValues<NativeCounterpartScope>()
                            .firstOrNull { it.name.equals(counterpartRaw, ignoreCase = true) }
                            ?: NativeCounterpartScope.NONE
                        val linkValue = field(fields, "linkedGroupId")
                            .ifEmpty { field(fields, "transferLinkId") }

                        txRows += NativeCsvParsedRow(
                            dataRowIndex = record.rowNumber,
                            rawCsvRow = record.rawRowText,
                            columnCountMismatch = fields.size != parsed.headers.size,
                            schemaVersion = rowVersion.ifEmpty { SCHEMA_VERSION_2 },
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
                            transferLinkId = linkValue,
                            recurringScheduleId = field(fields, "recurringScheduleId"),
                            reconciliationAccountDirection = field(fields, "reconciliationAccountDirection"),
                            createdAtEpochMillis = field(fields, "createdAtEpochMillis"),
                            updatedAtEpochMillis = field(fields, "updatedAtEpochMillis"),
                            exportScope = detectedScope,
                            exportedAccountId = expAccId,
                            counterpartScope = counterpartScope,
                            externalReference = field(fields, "externalReference")
                        )
                    }
                }
            } else {
                txRows += NativeCsvParsedRow(
                    dataRowIndex = record.rowNumber,
                    rawCsvRow = record.rawRowText,
                    columnCountMismatch = fields.size != parsed.headers.size,
                    schemaVersion = rowVersion,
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
        }

        if (txRows.isEmpty() && accountRecords.isEmpty()) {
            return NativeCsvParseResult.Failure("CSV file contains headers but no transaction or account rows.")
        }

        return NativeCsvParseResult.Success(
            headers = parsed.headers.map { it.trim() },
            rows = txRows,
            schemaVersion = detectedSchemaVersion,
            exportScope = detectedScope,
            exportedAccountId = detectedExportedAccountId,
            accountRecords = accountRecords,
            categoryRecords = categoryRecords
        )
    }
}
