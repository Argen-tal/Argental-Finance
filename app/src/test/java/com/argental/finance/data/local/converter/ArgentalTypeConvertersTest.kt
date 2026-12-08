package com.argental.finance.data.local.converter

import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerAccountKind
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.TransactionOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArgentalTypeConvertersTest {

    private val converters = ArgentalTypeConverters()

    @Test
    fun `round trips all enum types cleanly`() {
        AccountType.entries.forEach {
            assertEquals(it, converters.toAccountType(converters.fromAccountType(it)))
        }
        FlowType.entries.forEach {
            assertEquals(it, converters.toFlowType(converters.fromFlowType(it)))
        }
        EconomicClassification.entries.forEach {
            assertEquals(
                it,
                converters.toEconomicClassification(converters.fromEconomicClassification(it))
            )
        }
        LedgerDirection.entries.forEach {
            assertEquals(it, converters.toLedgerDirection(converters.fromLedgerDirection(it)))
        }
        LedgerAccountKind.entries.forEach {
            assertEquals(
                it,
                converters.toLedgerAccountKind(converters.fromLedgerAccountKind(it))
            )
        }
        TransactionOrigin.entries.forEach {
            assertEquals(it, converters.toTransactionOrigin(converters.fromTransactionOrigin(it)))
        }
        RecurrenceFrequency.entries.forEach {
            assertEquals(
                it,
                converters.toRecurrenceFrequency(converters.fromRecurrenceFrequency(it))
            )
        }
        ReconciliationReason.entries.forEach {
            assertEquals(
                it,
                converters.toReconciliationReason(converters.fromReconciliationReason(it))
            )
        }
        ReconciliationStatus.entries.forEach {
            assertEquals(
                it,
                converters.toReconciliationStatus(converters.fromReconciliationStatus(it))
            )
        }
    }

    @Test
    fun `nullable EconomicClassification converts null safely`() {
        assertNull(converters.fromEconomicClassification(null))
        assertNull(converters.toEconomicClassification(null))
    }
}
