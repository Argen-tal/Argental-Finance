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

data class CsvExportFilter(
    val startEpochDay: Long? = null,
    val endEpochDay: Long? = null,
    val accountId: String? = null,
    val flowType: FlowType? = null
)
