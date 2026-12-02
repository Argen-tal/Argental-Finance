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
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly")
}
