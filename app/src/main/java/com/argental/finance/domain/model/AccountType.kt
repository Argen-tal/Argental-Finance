package com.argental.finance.domain.model

enum class AccountType(
    val displayName: String,
    val isLiability: Boolean,
    val isLiquidCash: Boolean
) {
    CASH(
        displayName = "Cash",
        isLiability = false,
        isLiquidCash = true
    ),
    BANK(
        displayName = "Bank",
        isLiability = false,
        isLiquidCash = true
    ),
    MOBILE_MONEY(
        displayName = "Mobile Money",
        isLiability = false,
        isLiquidCash = true
    ),
    CREDIT(
        displayName = "Credit",
        isLiability = true,
        isLiquidCash = false
    ),
    DEBT_LIABILITY(
        displayName = "Debt / Liability",
        isLiability = true,
        isLiquidCash = false
    );

    val isAsset: Boolean
        get() = !isLiability
}
