package com.argental.finance.domain.model

enum class EconomicClassification(
    val displayName: String,
    val isEssential: Boolean,
    val isVariableDailyPoolSpend: Boolean
) {
    FIXED_COMMITTED(
        displayName = "Fixed / Committed",
        isEssential = true,
        isVariableDailyPoolSpend = false
    ),
    VARIABLE_ESSENTIAL(
        displayName = "Variable Essential",
        isEssential = true,
        isVariableDailyPoolSpend = true
    ),
    DISCRETIONARY(
        displayName = "Discretionary",
        isEssential = false,
        isVariableDailyPoolSpend = true
    )
}
