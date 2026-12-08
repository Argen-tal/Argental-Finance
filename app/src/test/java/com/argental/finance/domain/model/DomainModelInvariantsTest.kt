package com.argental.finance.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainModelInvariantsTest {

    @Test
    fun `liquid cash includes only cash bank and mobile money`() {
        assertTrue(AccountType.CASH.isLiquidCash)
        assertTrue(AccountType.BANK.isLiquidCash)
        assertTrue(AccountType.MOBILE_MONEY.isLiquidCash)

        assertFalse(AccountType.CREDIT.isLiquidCash)
        assertFalse(AccountType.DEBT_LIABILITY.isLiquidCash)
    }

    @Test
    fun `account types classify assets and liabilities consistently`() {
        assertTrue(AccountType.CASH.isAsset)
        assertTrue(AccountType.BANK.isAsset)
        assertTrue(AccountType.MOBILE_MONEY.isAsset)

        assertTrue(AccountType.CREDIT.isLiability)
        assertTrue(AccountType.DEBT_LIABILITY.isLiability)
        assertFalse(AccountType.CREDIT.isAsset)
        assertFalse(AccountType.DEBT_LIABILITY.isAsset)
    }

    @Test
    fun `transfers debt principal and reconciliation adjustments never inflate income or consumption`() {
        assertTrue(FlowType.INCOME.affectsIncomeTotals)
        assertFalse(FlowType.INCOME.affectsConsumptionTotals)

        assertFalse(FlowType.EXPENSE.affectsIncomeTotals)
        assertTrue(FlowType.EXPENSE.affectsConsumptionTotals)

        assertFalse(FlowType.INTERNAL_TRANSFER.affectsIncomeTotals)
        assertFalse(FlowType.INTERNAL_TRANSFER.affectsConsumptionTotals)

        assertFalse(FlowType.DEBT_PRINCIPAL_REPAYMENT.affectsIncomeTotals)
        assertFalse(FlowType.DEBT_PRINCIPAL_REPAYMENT.affectsConsumptionTotals)

        assertFalse(FlowType.RECONCILIATION_ADJUSTMENT.affectsIncomeTotals)
        assertFalse(FlowType.RECONCILIATION_ADJUSTMENT.affectsConsumptionTotals)
    }

    @Test
    fun `only unidentified difference authorizes a reconciliation adjustment`() {
        ReconciliationReason.entries.forEach { reason ->
            if (reason == ReconciliationReason.UNIDENTIFIED_DIFFERENCE) {
                assertTrue(reason.requiresAdjustment)
            } else {
                assertFalse(reason.requiresAdjustment)
            }
        }
    }

    @Test
    fun `fixed committed expenses are excluded from variable daily pool spending`() {
        assertFalse(EconomicClassification.FIXED_COMMITTED.isVariableDailyPoolSpend)
        assertTrue(EconomicClassification.VARIABLE_ESSENTIAL.isVariableDailyPoolSpend)
        assertTrue(EconomicClassification.DISCRETIONARY.isVariableDailyPoolSpend)
    }
}
