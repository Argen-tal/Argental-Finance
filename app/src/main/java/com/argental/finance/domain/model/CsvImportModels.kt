package com.argental.finance.domain.model

enum class ImportSourceFormat(val displayName: String) {
    NATIVE_V1("Silver Finances CSV (v1)"),
    GENERIC_CSV("Generic External CSV")
}

enum class ImportStagingBatchStatus(val displayName: String) {
    STAGING("In Review"),
    COMMITTED("Committed"),
    DISCARDED("Discarded")
}

enum class ImportRowValidationState(val displayName: String) {
    OK("OK"),
    WARNING("Warning"),
    ERROR("Error")
}

enum class ImportBatchStatus(val displayName: String) {
    COMMITTED("Committed"),
    UNDONE("Undone")
}

enum class CsvTargetField(
    val displayName: String,
    val isOptional: Boolean = true
) {
    DATE(displayName = "Date", isOptional = false),
    AMOUNT(displayName = "Amount (Single Column)"),
    DEBIT(displayName = "Debit / Outflow"),
    CREDIT(displayName = "Credit / Inflow"),
    FLOW_TYPE(displayName = "Type / Direction"),
    DESCRIPTION(displayName = "Description / Note"),
    SOURCE_ACCOUNT(displayName = "Source / Primary Account"),
    DESTINATION_ACCOUNT(displayName = "Destination Account"),
    CATEGORY(displayName = "Category"),
    SUBCATEGORY(displayName = "Subcategory"),
    BANK_REFERENCE(displayName = "Bank Reference / ID"),
    CURRENCY(displayName = "Currency")
}

enum class CsvDelimiterOption(
    val displayName: String,
    val delimiterChar: Char?
) {
    AUTO("Auto-detect", null),
    COMMA("Comma (,)", ','),
    SEMICOLON("Semicolon (;)", ';'),
    TAB("Tab (\\t)", '\t'),
    PIPE("Pipe (|)", '|');

    companion object {
        fun fromChar(ch: Char): CsvDelimiterOption {
            return when (ch) {
                ';' -> SEMICOLON
                '\t' -> TAB
                '|' -> PIPE
                else -> COMMA
            }
        }
    }
}

enum class CsvDateFormatOption(
    val displayName: String,
    val example: String
) {
    AUTO("Auto-detect", "Infers format & flags DMY/MDY ambiguity"),
    ISO_YYYY_MM_DD("YYYY-MM-DD (ISO)", "2026-03-15"),
    DMY_SLASH("DD/MM/YYYY", "15/03/2026"),
    MDY_SLASH("MM/DD/YYYY", "03/15/2026"),
    DMY_DASH("DD-MM-YYYY", "15-03-2026"),
    MDY_DASH("MM-DD-YYYY", "03-15-2026"),
    DMY_DOT("DD.MM.YYYY", "15.03.2026"),
    YMD_SLASH("YYYY/MM/DD", "2026/03/15"),
    DD_MMM_YYYY("DD MMM YYYY", "15 Mar 2026"),
    MMM_DD_YYYY("MMM DD, YYYY", "Mar 15, 2026")
}

enum class CsvNumberFormatOption(
    val displayName: String,
    val example: String
) {
    AUTO("Auto-detect", "1,234.56 or 1.234,56"),
    DOT_DECIMAL("Dot Decimal (1,234.56)", "1,234.56"),
    COMMA_DECIMAL("Comma Decimal (1.234,56)", "1.234,56")
}

enum class CsvDebitCreditConvention(val displayName: String) {
    NEGATIVE_EXPENSE_POSITIVE_INCOME("Negative = Expense, Positive = Income"),
    POSITIVE_EXPENSE_NEGATIVE_INCOME("Positive = Expense, Negative = Income"),
    SEPARATE_DEBIT_CREDIT_COLUMNS("Separate Debit & Credit Columns"),
    EXPLICIT_TYPE_COLUMN("Use Type / Direction Column")
}

data class CsvExportFilter(
    val startEpochDay: Long? = null,
    val endEpochDay: Long? = null,
    val accountId: String? = null,
    val flowType: FlowType? = null
)
