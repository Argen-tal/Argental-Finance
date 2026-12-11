package com.argental.finance.domain.csv

import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvDictionariesTest {

    private val opayHeaders = listOf(
        "Trans. Date",
        "Value Date",
        "Description",
        "Debit(₦)",
        "Credit(₦)",
        "Balance After(₦)",
        "Channel",
        "Transaction Reference"
    )

    @Test
    fun headerDictionaryBuildsWithoutConflicts() {
        assertTrue(CsvDictionaries.totalHeaderEntryCount() > 500)
        assertEquals(CsvColumnRole.DATE, CsvDictionaries.lookupHeaderRole("Trans. Date"))
        assertEquals(CsvColumnRole.DEBIT, CsvDictionaries.lookupHeaderRole("Debit(₦)"))
        assertEquals(CsvColumnRole.CREDIT, CsvDictionaries.lookupHeaderRole("Credit(₦)"))
        assertEquals(CsvColumnRole.DESCRIPTION, CsvDictionaries.lookupHeaderRole("Description"))
    }

    @Test
    fun detectsVerifiedOpayStatementAndSweepRules() {
        assertEquals(
            VerifiedStatementFormat.OPAY_WALLET_NGN_V1,
            CsvDictionaries.detectVerifiedStatementFormat(opayHeaders)
        )

        val autoSave = CsvDictionaries.classifySweepOrTransferNarration(
            description = "Auto-save to OWealth Balance",
            channel = "Auto-save to OWealth",
            rawHeaders = opayHeaders
        )
        assertEquals(SweepClassificationKind.VERIFIED_PROVIDER_SWEEP, autoSave.kind)
        assertTrue(autoSave.isSweepOutOfPrimaryWallet)
        assertEquals("OWealth", autoSave.defaultSweepAccountName)

        val withdrawal = CsvDictionaries.classifySweepOrTransferNarration(
            description = "Withdrawal and Payment",
            channel = "OWealth",
            rawHeaders = opayHeaders
        )
        assertEquals(SweepClassificationKind.VERIFIED_PROVIDER_SWEEP, withdrawal.kind)
        assertFalse(withdrawal.isSweepOutOfPrimaryWallet)
        assertEquals("OWealth", withdrawal.defaultSweepAccountName)
    }

    @Test
    fun thirdPartySavingsNotMarkedAsInternalSweep() {
        val piggVest = CsvDictionaries.classifySweepOrTransferNarration(
            description = "Transfer to PiggyVest Wallet",
            channel = "Bank Transfer",
            rawHeaders = opayHeaders
        )
        assertEquals(SweepClassificationKind.NONE, piggVest.kind)
    }

    @Test
    fun matchesOwnNameRegardlessOfWordOrder() {
        assertTrue(
            CsvDictionaries.isOwnNameMatch(
                ownerName = "ARAMIDE AYOMIDE AKINTOLA",
                counterpartyName = "AKINTOLA ARAMIDE AYOMIDE"
            )
        )
        assertFalse(
            CsvDictionaries.isOwnNameMatch(
                ownerName = "ARAMIDE AYOMIDE AKINTOLA",
                counterpartyName = "DAVID KEHINDE AKINTOLA"
            )
        )
    }

    @Test
    fun extractsCounterpartyBankAndMatchesExistingAccountsOnlyWhenPresent() {
        val info = CsvDictionaries.extractCounterpartyInfo(
            "Transfer to ARAMIDE AYOMIDE AKINTOLA | SmartCash Payment Service Bank | 8021610700"
        )
        assertNotNull(info)
        assertEquals(TransferDirectionHint.OUTGOING, info?.direction)
        assertEquals("ARAMIDE AYOMIDE AKINTOLA", info?.counterpartyName)
        assertEquals("SmartCash Payment Service Bank", info?.institutionName)

        val opay = AccountEntity(
            id = "acc-opay",
            name = "OPay",
            type = AccountType.MOBILE_MONEY,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 0L,
            currentBalanceMinorUnits = 0L,
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L
        )
        val gtb = AccountEntity(
            id = "acc-gtb",
            name = "GTBank",
            type = AccountType.BANK,
            currencyCode = "NGN",
            openingBalanceMinorUnits = 0L,
            currentBalanceMinorUnits = 0L,
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L
        )

        assertNull(
            CsvDictionaries.findMatchingExistingAccount(
                activeAccounts = listOf(opay, gtb),
                excludedAccountId = opay.id,
                institutionName = info?.institutionName,
                counterpartyName = info?.counterpartyName
            )
        )

        val gtbInfo = CsvDictionaries.extractCounterpartyInfo(
            "Transfer to AKINTOLA ARAMIDE AYOMIDE | Guaranty Trust Bank | 0123456789"
        )
        val matchedGtb = CsvDictionaries.findMatchingExistingAccount(
            activeAccounts = listOf(opay, gtb),
            excludedAccountId = opay.id,
            institutionName = gtbInfo?.institutionName,
            counterpartyName = gtbInfo?.counterpartyName
        )
        assertEquals(gtb.id, matchedGtb?.id)
    }

    @Test
    fun categorizesStampDutyAndAirtimeCleanly() {
        val stampDuty = CsvDictionaries.matchNarrationCategoryIntent(
            description = "Electronic Money Transfer Levy (Stamp Duty)",
            flowType = FlowType.EXPENSE
        )
        assertEquals(CategoryIntent.BANK_FEES_LEVIES, stampDuty)

        val airtime = CsvDictionaries.matchNarrationCategoryIntent(
            description = "MTN Airtime VTU 08021610700",
            flowType = FlowType.EXPENSE
        )
        assertEquals(CategoryIntent.INTERNET_DATA_AIRTIME, airtime)
    }
}
