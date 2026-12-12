package com.argental.finance.domain.csv

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import com.argental.finance.domain.model.ImportStagingBatchStatus
import com.argental.finance.domain.model.TransactionOrigin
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
    fun detectsVerifiedOpayStatementAndSweepVsOutgoingExpenseRules() {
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

        // "Withdrawal and Payment" is an outgoing spend via OPay/OWealth, never an internal sweep.
        assertTrue(
            CsvDictionaries.isVerifiedProviderOutgoingExpense(
                description = "Withdrawal and Payment",
                rawHeaders = opayHeaders
            )
        )
        val withdrawal = CsvDictionaries.classifySweepOrTransferNarration(
            description = "Withdrawal and Payment",
            channel = "OWealth",
            rawHeaders = opayHeaders
        )
        assertEquals(SweepClassificationKind.NONE, withdrawal.kind)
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
    fun extractsCounterpartyBankAndFlagsAmbiguousOwnAccountMatches() {
        val info = CsvDictionaries.extractCounterpartyInfo(
            "Transfer to ARAMIDE AYOMIDE AKINTOLA | SmartCash Payment Service Bank | 8021610700"
        )
        assertNotNull(info)
        assertEquals(TransferDirectionHint.OUTGOING, info?.direction)
        assertEquals("ARAMIDE AYOMIDE AKINTOLA", info?.counterpartyName)
        assertEquals("SmartCash Payment Service Bank", info?.institutionName)

        val opay = account("acc-opay", "OPay", AccountType.MOBILE_MONEY)
        val gtb1 = account("acc-gtb-1", "GTBank", AccountType.BANK)
        val gtb2 = account("acc-gtb-2", "GTBank Savings", AccountType.BANK)

        assertNull(
            CsvDictionaries.findMatchingExistingAccount(
                activeAccounts = listOf(opay, gtb1),
                excludedAccountId = opay.id,
                institutionName = info?.institutionName,
                counterpartyName = info?.counterpartyName
            )
        )

        val gtbInfo = CsvDictionaries.extractCounterpartyInfo(
            "Transfer to AKINTOLA ARAMIDE AYOMIDE | Guaranty Trust Bank | 0123456789"
        )
        val singleMatch = CsvDictionaries.findMatchingExistingAccount(
            activeAccounts = listOf(opay, gtb1),
            excludedAccountId = opay.id,
            institutionName = gtbInfo?.institutionName,
            counterpartyName = gtbInfo?.counterpartyName
        )
        assertEquals(gtb1.id, singleMatch?.id)

        val ambiguousEval = CsvDictionaries.evaluateOwnAccountMatch(
            institutionName = gtbInfo?.institutionName,
            counterpartyName = gtbInfo?.counterpartyName,
            ownNameQuality = OwnNameMatchQuality.EXACT_FULL_NAME,
            excludedAccountId = opay.id,
            activeAccounts = listOf(opay, gtb1, gtb2)
        )
        assertTrue(ambiguousEval is OwnAccountMatchResult.Ambiguous)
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

    @Test
    fun exportsAndParsesNativeV2IndividualAndAllAccounts() {
        val opay = account("acc-opay", "OPay", AccountType.MOBILE_MONEY, opening = 100_000L)
        val kuda = account("acc-kuda", "Kuda", AccountType.BANK, opening = 50_000L)
        val food = CategoryEntity(
            id = "cat-food",
            name = "Food",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            isSystem = false,
            isArchived = false,
            sortOrder = 1
        )
        val txs = listOf(
            TransactionEntity(
                id = "tx-1",
                flowType = FlowType.EXPENSE,
                amountMinorUnits = 2_500L,
                sourceAccountId = opay.id,
                destinationAccountId = null,
                categoryId = food.id,
                occurredDateEpochDay = 20_100L,
                note = "Lunch",
                origin = TransactionOrigin.STANDARD,
                linkedGroupId = null,
                recurringScheduleId = null,
                importBatchId = null,
                modifiedAfterImport = false,
                externalReference = null,
                createdAtEpochMillis = 1000L,
                updatedAtEpochMillis = 1000L
            ),
            TransactionEntity(
                id = "tx-2",
                flowType = FlowType.INTERNAL_TRANSFER,
                amountMinorUnits = 10_000L,
                sourceAccountId = opay.id,
                destinationAccountId = kuda.id,
                categoryId = null,
                occurredDateEpochDay = 20_101L,
                note = "Sweep to Kuda",
                origin = TransactionOrigin.STANDARD,
                linkedGroupId = "grp-1",
                recurringScheduleId = null,
                importBatchId = null,
                modifiedAfterImport = false,
                externalReference = null,
                createdAtEpochMillis = 2000L,
                updatedAtEpochMillis = 2000L
            )
        )

        val csv = NativeCsvCodec.exportIndividualAccount(
            targetAccount = opay,
            allAccountsById = mapOf(opay.id to opay, kuda.id to kuda),
            categoriesById = mapOf(food.id to food),
            transactions = txs
        )

        val parsed = NativeCsvCodec.parseNativeCsv(csv)
        assertTrue(parsed is NativeCsvParseResult.Success)
        val success = parsed as NativeCsvParseResult.Success
        assertEquals(NativeCsvCodec.SCHEMA_VERSION_2, success.schemaVersion)
        assertEquals(NativeExportScope.INDIVIDUAL_ACCOUNT, success.exportScope)
        assertEquals(opay.id, success.exportedAccountId)
        assertEquals(1, success.accountRecords.size)
        assertEquals(1, success.categoryRecords.size)
        assertEquals(2, success.rows.size)
        assertEquals(NativeCounterpartScope.OUTSIDE_EXPORT, success.rows[1].counterpartScope)
    }

    @Test
    fun reconstructsAndVerifiesStatementOpeningAndClosingBalances() {
        val opay = account("acc-opay", "OPay", AccountType.MOBILE_MONEY, opening = 0L)
        val headers = listOf("Trans. Date", "Description", "Debit(₦)", "Credit(₦)", "Balance After(₦)")
        val batch = CsvImportStagingBatchEntity(
            id = "batch-1",
            fileName = "opay.csv",
            sourceUriString = null,
            sourceFormat = ImportSourceFormat.GENERIC_CSV,
            schemaVersion = "1",
            detectedDelimiter = ",",
            dateFormatOption = CsvDateFormatOption.ISO_YYYY_MM_DD,
            numberFormatOption = CsvNumberFormatOption.DOT_DECIMAL,
            debitCreditConvention = CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS,
            serializedHeaders = CsvRfc4180Writer.encodeRow(headers, ','),
            serializedColumnMappings = GenericCsvCodec.serializeColumnMappings(
                mapOf(
                    CsvTargetField.DATE to 0,
                    CsvTargetField.DESCRIPTION to 1,
                    CsvTargetField.DEBIT to 2,
                    CsvTargetField.CREDIT to 3
                )
            ),
            serializedColumnConfidences = "",
            headerFingerprint = "fp",
            defaultAccountId = opay.id,
            status = ImportStagingBatchStatus.STAGING,
            committedBatchId = null,
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
            rawCsvContent = null
        )
        val rows = listOf(
            CsvImportStagingRowEntity(
                id = "r1",
                stagingBatchId = batch.id,
                rowIndex = 1,
                rawCsvRow = CsvRfc4180Writer.encodeRow(listOf("2026-01-02", "Salary", "", "500.00", "1500.00"), ','),
                resolvedTransactionId = "t1",
                flowType = FlowType.INCOME,
                occurredDateEpochDay = 20_455L,
                amountMinorUnits = 50_000L,
                resolvedSourceAccountId = opay.id,
                note = "Salary",
                validationState = ImportRowValidationState.OK,
                isIncludedForCommit = true,
                isAlreadyImported = false
            ),
            CsvImportStagingRowEntity(
                id = "r2",
                stagingBatchId = batch.id,
                rowIndex = 2,
                rawCsvRow = CsvRfc4180Writer.encodeRow(listOf("2026-01-03", "Transfer", "200.00", "", "1300.00"), ','),
                resolvedTransactionId = "t2",
                flowType = FlowType.EXPENSE,
                occurredDateEpochDay = 20_456L,
                amountMinorUnits = 20_000L,
                resolvedSourceAccountId = opay.id,
                note = "Transfer",
                validationState = ImportRowValidationState.OK,
                isIncludedForCommit = true,
                isAlreadyImported = false
            )
        )

        val verifiedBoth = StatementBalanceReconstructor.reconstruct(
            batch = batch,
            rows = rows,
            owningAccount = opay,
            metadata = StatementMetadataSummary(
                openingBalanceRaw = "1000.00",
                closingBalanceRaw = "1300.00"
            ),
            headers = headers,
            columnMappings = mapOf(
                CsvTargetField.DATE to 0,
                CsvTargetField.DESCRIPTION to 1,
                CsvTargetField.DEBIT to 2,
                CsvTargetField.CREDIT to 3
            ),
            isHistoryConfirmedCompleteByUser = false,
            fallbackCurrency = SupportedCurrency.NGN
        )
        assertNotNull(verifiedBoth)
        assertEquals(StatementReconstructionStatus.VERIFIED_MATCHED, verifiedBoth?.status)
        assertTrue(verifiedBoth?.isVerifiedForOpeningBalanceApplication == true)
        assertEquals(100_000L, verifiedBoth?.effectiveOpeningBalanceMinorUnits)

        val closingOnlyNeedConfirm = StatementBalanceReconstructor.reconstruct(
            batch = batch,
            rows = rows,
            owningAccount = opay,
            metadata = StatementMetadataSummary(closingBalanceRaw = "1300.00"),
            headers = headers,
            columnMappings = mapOf(
                CsvTargetField.DATE to 0,
                CsvTargetField.DESCRIPTION to 1,
                CsvTargetField.DEBIT to 2,
                CsvTargetField.CREDIT to 3
            ),
            isHistoryConfirmedCompleteByUser = false,
            fallbackCurrency = SupportedCurrency.NGN
        )
        assertEquals(StatementReconstructionStatus.NEEDS_COMPLETENESS_CONFIRMATION, closingOnlyNeedConfirm?.status)
        assertFalse(closingOnlyNeedConfirm?.isVerifiedForOpeningBalanceApplication == true)
        assertEquals(100_000L, closingOnlyNeedConfirm?.derivedOpeningBalanceMinorUnits)

        val closingMismatchAnchor = StatementBalanceReconstructor.reconstruct(
            batch = batch,
            rows = rows,
            owningAccount = opay,
            metadata = StatementMetadataSummary(closingBalanceRaw = "1900.00"),
            headers = headers,
            columnMappings = mapOf(
                CsvTargetField.DATE to 0,
                CsvTargetField.DESCRIPTION to 1,
                CsvTargetField.DEBIT to 2,
                CsvTargetField.CREDIT to 3
            ),
            isHistoryConfirmedCompleteByUser = true,
            fallbackCurrency = SupportedCurrency.NGN
        )
        assertEquals(StatementReconstructionStatus.DISCREPANCY, closingMismatchAnchor?.status)
        assertFalse(closingMismatchAnchor?.isVerifiedForOpeningBalanceApplication == true)
    }

    private fun account(
        id: String,
        name: String,
        type: AccountType,
        opening: Long = 0L
    ): AccountEntity = AccountEntity(
        id = id,
        name = name,
        type = type,
        currencyCode = "NGN",
        openingBalanceMinorUnits = opening,
        currentBalanceMinorUnits = opening,
        createdAtEpochMillis = 0L,
        updatedAtEpochMillis = 0L
    )
}
