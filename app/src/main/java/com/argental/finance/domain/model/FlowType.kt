package com.argental.finance.domain.model

enum class FlowType(
    val displayName: String,
    val affectsIncomeTotals: Boolean,
    val affectsConsumptionTotals: Boolean
) {
    INCOME(
        displayName = "Income",
        affectsIncomeTotals = true,
        affectsConsumptionTotals = false
    ),
    EXPENSE(
        displayName = "Expense",
        affectsIncomeTotals = false,
        affectsConsumptionTotals = true
    ),
    INTERNAL_TRANSFER(
        displayName = "Internal Transfer",
        affectsIncomeTotals = false,
        affectsConsumptionTotals = false
    ),
    DEBT_PRINCIPAL_REPAYMENT(
        displayName = "Debt Principal Repayment",
        affectsIncomeTotals = false,
        affectsConsumptionTotals = false
    ),
    RECONCILIATION_ADJUSTMENT(
        displayName = "Reconciliation Adjustment",
        affectsIncomeTotals = false,
        affectsConsumptionTotals = false
    )
}
