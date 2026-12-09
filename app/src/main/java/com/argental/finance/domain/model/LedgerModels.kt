package com.argental.finance.domain.model

enum class LedgerDirection {
    DEBIT,
    CREDIT
}

enum class LedgerAccountKind {
    ASSET_OR_LIABILITY_ACCOUNT,
    CATEGORY,
    RECONCILIATION_SYSTEM
}

enum class TransactionOrigin {
    STANDARD,
    RECONCILIATION_ADJUSTMENT,
    RECURRING_CONFIRMED
}

enum class RecurrenceFrequency(val displayName: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly")
}

enum class RecurringScheduleStatus(val displayName: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    INACTIVE("Inactive")
}

enum class ReconciliationReason(
    val displayName: String,
    val requiresAdjustment: Boolean = false
) {
    BALANCE_MATCHED("Balances Matched"),
    MISSING_INCOME("Missing Income"),
    MISSING_EXPENSE_OR_FEE("Missing Expense or Bank Fee"),
    MISSING_TRANSFER("Missing Account Transfer"),
    MISSING_DEBT_PRINCIPAL("Missing Debt Principal Payment"),
    INCORRECT_PREVIOUS_ENTRY("Incorrect Previous Entry"),
    OTHER_KNOWN_TRANSACTION("Other Known Transaction"),
    UNIDENTIFIED_DIFFERENCE("Unidentified Difference", requiresAdjustment = true)
}

enum class ReconciliationStatus(val displayName: String) {
    MATCHED("Matched"),
    ADJUSTMENT_POSTED("Adjustment Posted"),
    REVERSED("Reversed")
}
