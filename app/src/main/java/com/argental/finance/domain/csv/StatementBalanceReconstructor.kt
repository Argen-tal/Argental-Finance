package com.argental.finance.domain.csv

import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ImportRowValidationState
import com.argental.finance.domain.model.ImportSourceFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

enum class StatementReconstructionStatus {
    NO_OWNING_ACCOUNT,
    VERIFIED_MATCHED,
    DERIVED_OPENING_VERIFIED,
    NEEDS_COMPLETENESS_CONFIRMATION,
    DISCREPANCY,
    CANNOT_RECONSTRUCT
}

data class StatementBalanceReconstructionReport(
    val status: StatementReconstructionStatus,
    val owningAccountId: String?,
    val owningAccountName: String?,
    val currency: SupportedCurrency,
    val statementClosingDateEpochDay: Long?,
    val periodStartEpochDay: Long?,
    val periodEndEpochDay: Long?,
    val explicitOpeningBalanceMinorUnits: Long?,
    val explicitClosingBalanceMinorUnits: Long?,
    val derivedOpeningBalanceMinorUnits: Long?,
    val reconstructedClosingBalanceMinorUnits: Long?,
    val netMovementMinorUnits: Long,
    val discrepancyMinorUnits: Long?,
    val runningBalanceCheckedCount: Int,
    val runningBalanceMismatchCount: Int,
    val firstMismatchRowIndex: Int?,
    val firstMismatchDetail: String?,
    val hasCompletenessBlockers: Boolean,
    val completenessBlockerReason: String?,
    val isVerifiedForOpeningBalanceApplication: Boolean,
    val effectiveOpeningBalanceMinorUnits: Long?,
    val summaryMessage: String
) {
    val closingDateLabel: String?
        get() = statementClosingDateEpochDay?.let {
            LocalDate.ofEpochDay(it).format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
        }
}

object StatementBalanceReconstructor {

    private val PERIOD_SPLIT_REGEX = Regex("""\s+(?:-|–|—|to)\s+""", RegexOption.IGNORE_CASE)

    fun reconstruct(
        batch: CsvImportStagingBatchEntity,
        rows: List<CsvImportStagingRowEntity>,
        owningAccount: AccountEntity?,
        metadata: StatementMetadataSummary,
        headers: List<String>,
        columnMappings: Map<CsvTargetField, Int>,
        isHistoryConfirmedCompleteByUser: Boolean,
        fallbackCurrency: SupportedCurrency
    ): StatementBalanceReconstructionReport? {
        if (batch.sourceFormat != ImportSourceFormat.GENERIC_CSV) return null

        if (owningAccount == null) {
            return StatementBalanceReconstructionReport(
                status = StatementReconstructionStatus.NO_OWNING_ACCOUNT,
                owningAccountId = null,
                owningAccountName = null,
                currency = fallbackCurrency,
                statementClosingDateEpochDay = null,
                periodStartEpochDay = null,
                periodEndEpochDay = null,
                explicitOpeningBalanceMinorUnits = null,
                explicitClosingBalanceMinorUnits = null,
                derivedOpeningBalanceMinorUnits = null,
                reconstructedClosingBalanceMinorUnits = null,
                netMovementMinorUnits = 0L,
                discrepancyMinorUnits = null,
                runningBalanceCheckedCount = 0,
                runningBalanceMismatchCount = 0,
                firstMismatchRowIndex = null,
                firstMismatchDetail = null,
                hasCompletenessBlockers = true,
                completenessBlockerReason = "Select the owning account for this statement first.",
                isVerifiedForOpeningBalanceApplication = false,
                effectiveOpeningBalanceMinorUnits = null,
                summaryMessage = "Select the statement-owning account to reconstruct and verify balances."
            )
        }

        val currency = SupportedCurrency.fromCodeOrDefault(owningAccount.currencyCode)
        val delimiter = batch.detectedDelimiter.firstOrNull() ?: ','
        val dateFormat = resolveDateFormat(batch)
        val numberFormat = resolveNumberFormat(batch)
        val secondaryColumns = GenericCsvCodec.detectSecondaryColumns(
            headers = headers,
            excludedColumns = columnMappings.values.toSet()
        )

        val explicitOpening = metadata.openingBalanceRaw?.let {
            GenericCsvCodec.parseRegionalAmount(it, numberFormat, currency)
        }
        val explicitClosing = metadata.closingBalanceRaw?.let {
            GenericCsvCodec.parseRegionalAmount(it, numberFormat, currency)
        }
        val explicitTotalDebits = metadata.totalDebitsRaw?.let {
            GenericCsvCodec.parseRegionalAmount(it, numberFormat, currency)
        }?.let(::abs)
        val explicitTotalCredits = metadata.totalCreditsRaw?.let {
            GenericCsvCodec.parseRegionalAmount(it, numberFormat, currency)
        }?.let(::abs)

        val (periodStartEpochDay, periodEndEpochDay) = parsePeriodBounds(metadata, dateFormat)

        val errorRowCount = rows.count {
            it.isIncludedForCommit && !it.isAlreadyImported && it.validationState == ImportRowValidationState.ERROR
        }
        val excludedRowCount = rows.count { !it.isAlreadyImported && !it.isIncludedForCommit }
        val incompleteRowCount = rows.count {
            it.isIncludedForCommit &&
                (it.occurredDateEpochDay == null || it.amountMinorUnits == null || it.flowType == null)
        }
        val outOfPeriodRowCount = if (periodStartEpochDay != null && periodEndEpochDay != null) {
            rows.count { row ->
                row.isIncludedForCommit &&
                    row.occurredDateEpochDay != null &&
                    (row.occurredDateEpochDay < periodStartEpochDay || row.occurredDateEpochDay > periodEndEpochDay)
            }
        } else {
            0
        }

        val includedValidRows = rows.filter {
            it.isIncludedForCommit &&
                it.occurredDateEpochDay != null &&
                it.amountMinorUnits != null &&
                it.flowType != null
        }

        val orderedRows = orderChronologically(
            rows = includedValidRows,
            owningAccountId = owningAccount.id,
            owningAccountType = owningAccount.type,
            delimiter = delimiter,
            secondaryColumns = secondaryColumns,
            numberFormat = numberFormat,
            currency = currency
        )

        var netMovement = 0L
        var totalDebitsObserved = 0L
        var totalCreditsObserved = 0L

        for (item in orderedRows) {
            val delta = item.signedDelta
            netMovement = safeAdd(netMovement, delta)
            if (owningAccount.type.isAsset) {
                if (delta < 0L) totalDebitsObserved = safeAdd(totalDebitsObserved, abs(delta))
                else if (delta > 0L) totalCreditsObserved = safeAdd(totalCreditsObserved, delta)
            } else {
                if (delta > 0L) totalDebitsObserved = safeAdd(totalDebitsObserved, delta)
                else if (delta < 0L) totalCreditsObserved = safeAdd(totalCreditsObserved, abs(delta))
            }
        }

        val statementClosingDate = orderedRows.maxOfOrNull { it.row.occurredDateEpochDay!! } ?: periodEndEpochDay

        // Running balance ("Balance After") verification
        var checkedCount = 0
        var mismatchCount = 0
        var firstMismatchRowIndex: Int? = null
        var firstMismatchDetail: String? = null
        var runningClosingFromAnchors: Long? = null

        val firstAnchorIdx = orderedRows.indexOfFirst { it.balanceAfterMinorUnits != null }
        if (firstAnchorIdx >= 0) {
            val prefixDeltaThroughAnchor = orderedRows
                .take(firstAnchorIdx + 1)
                .fold(0L) { acc, item -> safeAdd(acc, item.signedDelta) }
            val startSeed = explicitOpening
                ?: safeSubtract(orderedRows[firstAnchorIdx].balanceAfterMinorUnits!!, prefixDeltaThroughAnchor)

            var running = startSeed
            for (item in orderedRows) {
                running = safeAdd(running, item.signedDelta)
                val stmtBal = item.balanceAfterMinorUnits
                if (stmtBal != null) {
                    checkedCount++
                    if (running != stmtBal) {
                        mismatchCount++
                        if (firstMismatchRowIndex == null) {
                            firstMismatchRowIndex = item.row.rowIndex
                            val expectedStr = MoneyFormatter.format(Money(running), currency)
                            val actualStr = MoneyFormatter.format(Money(stmtBal), currency)
                            firstMismatchDetail = "Row ${item.row.rowIndex}: calculated $expectedStr vs statement Bal After $actualStr."
                        }
                    }
                }
            }
            runningClosingFromAnchors = running
        }

        val totalsMismatchReasons = mutableListOf<String>()
        if (explicitTotalDebits != null && explicitTotalDebits != totalDebitsObserved) {
            totalsMismatchReasons += "Statement total debits (${MoneyFormatter.format(Money(explicitTotalDebits), currency)}) differ from imported outflows (${MoneyFormatter.format(Money(totalDebitsObserved), currency)})."
        }
        if (explicitTotalCredits != null && explicitTotalCredits != totalCreditsObserved) {
            totalsMismatchReasons += "Statement total credits (${MoneyFormatter.format(Money(explicitTotalCredits), currency)}) differ from imported inflows (${MoneyFormatter.format(Money(totalCreditsObserved), currency)})."
        }

        val blockerMessages = mutableListOf<String>()
        if (errorRowCount > 0) blockerMessages += "$errorRowCount row(s) have unresolved errors"
        if (incompleteRowCount > 0) blockerMessages += "$incompleteRowCount row(s) are missing date, flow, or amount"
        if (excludedRowCount > 0) blockerMessages += "$excludedRowCount statement row(s) are excluded"
        if (outOfPeriodRowCount > 0) blockerMessages += "$outOfPeriodRowCount row(s) fall outside the statement period"
        blockerMessages += totalsMismatchReasons

        val hasBlockers = blockerMessages.isNotEmpty()
        val blockerReason = blockerMessages.joinToString("; ").ifBlank { null }

        // Case 1: Both explicit Opening & Closing balances are present
        if (explicitOpening != null && explicitClosing != null) {
            val reconstructedClosing = safeAdd(explicitOpening, netMovement)
            val discrepancy = safeSubtract(reconstructedClosing, explicitClosing)
            val allReconciled = discrepancy == 0L && mismatchCount == 0 && !hasBlockers
            val status = if (allReconciled) {
                StatementReconstructionStatus.VERIFIED_MATCHED
            } else {
                StatementReconstructionStatus.DISCREPANCY
            }
            val message = when {
                allReconciled ->
                    "Verified: opening balance + imported transactions reconcile to the statement closing balance (${MoneyFormatter.format(Money(explicitClosing), currency)})."
                discrepancy != 0L ->
                    "Closing balance discrepancy of ${MoneyFormatter.format(Money(discrepancy), currency, showPlusSign = true)} between calculated (${MoneyFormatter.format(Money(reconstructedClosing), currency)}) and statement (${MoneyFormatter.format(Money(explicitClosing), currency)})."
                mismatchCount > 0 ->
                    firstMismatchDetail ?: "$mismatchCount running balance mismatch(es) detected."
                else ->
                    "Cannot verify full reconciliation: ${blockerReason.orEmpty()}."
            }
            return StatementBalanceReconstructionReport(
                status = status,
                owningAccountId = owningAccount.id,
                owningAccountName = owningAccount.name,
                currency = currency,
                statementClosingDateEpochDay = statementClosingDate,
                periodStartEpochDay = periodStartEpochDay,
                periodEndEpochDay = periodEndEpochDay,
                explicitOpeningBalanceMinorUnits = explicitOpening,
                explicitClosingBalanceMinorUnits = explicitClosing,
                derivedOpeningBalanceMinorUnits = null,
                reconstructedClosingBalanceMinorUnits = reconstructedClosing,
                netMovementMinorUnits = netMovement,
                discrepancyMinorUnits = discrepancy,
                runningBalanceCheckedCount = checkedCount,
                runningBalanceMismatchCount = mismatchCount,
                firstMismatchRowIndex = firstMismatchRowIndex,
                firstMismatchDetail = firstMismatchDetail,
                hasCompletenessBlockers = hasBlockers,
                completenessBlockerReason = blockerReason,
                isVerifiedForOpeningBalanceApplication = allReconciled && explicitOpening >= 0L,
                effectiveOpeningBalanceMinorUnits = if (allReconciled && explicitOpening >= 0L) explicitOpening else null,
                summaryMessage = message
            )
        }

        // Case 2: Only explicit Closing Balance is present (derive Opening Balance only when history is complete)
        if (explicitClosing != null) {
            val derivedOpening = safeSubtract(explicitClosing, netMovement)
            val anchorEndDiscrepancy = runningClosingFromAnchors?.let { safeSubtract(it, explicitClosing) }
            val hasAnchorEndMismatch = anchorEndDiscrepancy != null && anchorEndDiscrepancy != 0L
            val anchorEndReason = if (hasAnchorEndMismatch && runningClosingFromAnchors != null) {
                "Running Balance After ends at ${MoneyFormatter.format(Money(runningClosingFromAnchors), currency)} instead of statement closing ${MoneyFormatter.format(Money(explicitClosing), currency)}"
            } else {
                null
            }
            if (hasBlockers || mismatchCount > 0 || hasAnchorEndMismatch) {
                val combinedReason = firstMismatchDetail ?: anchorEndReason ?: blockerReason
                return StatementBalanceReconstructionReport(
                    status = StatementReconstructionStatus.DISCREPANCY,
                    owningAccountId = owningAccount.id,
                    owningAccountName = owningAccount.name,
                    currency = currency,
                    statementClosingDateEpochDay = statementClosingDate,
                    periodStartEpochDay = periodStartEpochDay,
                    periodEndEpochDay = periodEndEpochDay,
                    explicitOpeningBalanceMinorUnits = null,
                    explicitClosingBalanceMinorUnits = explicitClosing,
                    derivedOpeningBalanceMinorUnits = derivedOpening,
                    reconstructedClosingBalanceMinorUnits = runningClosingFromAnchors ?: explicitClosing,
                    netMovementMinorUnits = netMovement,
                    discrepancyMinorUnits = anchorEndDiscrepancy,
                    runningBalanceCheckedCount = checkedCount,
                    runningBalanceMismatchCount = mismatchCount,
                    firstMismatchRowIndex = firstMismatchRowIndex,
                    firstMismatchDetail = firstMismatchDetail,
                    hasCompletenessBlockers = true,
                    completenessBlockerReason = combinedReason,
                    isVerifiedForOpeningBalanceApplication = false,
                    effectiveOpeningBalanceMinorUnits = null,
                    summaryMessage = "Cannot derive opening balance reliably: $combinedReason."
                )
            }

            val status = if (isHistoryConfirmedCompleteByUser) {
                StatementReconstructionStatus.DERIVED_OPENING_VERIFIED
            } else {
                StatementReconstructionStatus.NEEDS_COMPLETENESS_CONFIRMATION
            }
            val message = if (isHistoryConfirmedCompleteByUser) {
                "History confirmed complete. Derived opening balance ${MoneyFormatter.format(Money(derivedOpening), currency)} + net movement equals closing balance ${MoneyFormatter.format(Money(explicitClosing), currency)}."
            } else {
                "Only closing balance (${MoneyFormatter.format(Money(explicitClosing), currency)}) was found. Confirm statement completeness to derive opening balance (${MoneyFormatter.format(Money(derivedOpening), currency)})."
            }
            return StatementBalanceReconstructionReport(
                status = status,
                owningAccountId = owningAccount.id,
                owningAccountName = owningAccount.name,
                currency = currency,
                statementClosingDateEpochDay = statementClosingDate,
                periodStartEpochDay = periodStartEpochDay,
                periodEndEpochDay = periodEndEpochDay,
                explicitOpeningBalanceMinorUnits = null,
                explicitClosingBalanceMinorUnits = explicitClosing,
                derivedOpeningBalanceMinorUnits = derivedOpening,
                reconstructedClosingBalanceMinorUnits = explicitClosing,
                netMovementMinorUnits = netMovement,
                discrepancyMinorUnits = 0L,
                runningBalanceCheckedCount = checkedCount,
                runningBalanceMismatchCount = 0,
                firstMismatchRowIndex = null,
                firstMismatchDetail = null,
                hasCompletenessBlockers = false,
                completenessBlockerReason = null,
                isVerifiedForOpeningBalanceApplication = isHistoryConfirmedCompleteByUser && derivedOpening >= 0L,
                effectiveOpeningBalanceMinorUnits = if (isHistoryConfirmedCompleteByUser && derivedOpening >= 0L) derivedOpening else null,
                summaryMessage = message
            )
        }

        // Case 3: Only explicit Opening Balance is present
        if (explicitOpening != null) {
            val reconstructedClosing = safeAdd(explicitOpening, netMovement)
            val ok = mismatchCount == 0 && !hasBlockers
            return StatementBalanceReconstructionReport(
                status = if (ok) StatementReconstructionStatus.VERIFIED_MATCHED else StatementReconstructionStatus.DISCREPANCY,
                owningAccountId = owningAccount.id,
                owningAccountName = owningAccount.name,
                currency = currency,
                statementClosingDateEpochDay = statementClosingDate,
                periodStartEpochDay = periodStartEpochDay,
                periodEndEpochDay = periodEndEpochDay,
                explicitOpeningBalanceMinorUnits = explicitOpening,
                explicitClosingBalanceMinorUnits = null,
                derivedOpeningBalanceMinorUnits = null,
                reconstructedClosingBalanceMinorUnits = reconstructedClosing,
                netMovementMinorUnits = netMovement,
                discrepancyMinorUnits = null,
                runningBalanceCheckedCount = checkedCount,
                runningBalanceMismatchCount = mismatchCount,
                firstMismatchRowIndex = firstMismatchRowIndex,
                firstMismatchDetail = firstMismatchDetail,
                hasCompletenessBlockers = hasBlockers,
                completenessBlockerReason = blockerReason,
                isVerifiedForOpeningBalanceApplication = ok && explicitOpening >= 0L,
                effectiveOpeningBalanceMinorUnits = if (ok && explicitOpening >= 0L) explicitOpening else null,
                summaryMessage = if (ok) {
                    "Reconstructed closing balance at statement end: ${MoneyFormatter.format(Money(reconstructedClosing), currency)}."
                } else {
                    firstMismatchDetail ?: "Discrepancy detected: ${blockerReason.orEmpty()}."
                }
            )
        }

        // Case 4: Running balance ("Balance After") column exists without explicit header opening/closing
        if (checkedCount > 0) {
            val firstRunningRow = orderedRows.first { it.balanceAfterMinorUnits != null }
            val firstIdx = orderedRows.indexOf(firstRunningRow)
            val prefixDelta = orderedRows.take(firstIdx + 1).fold(0L) { acc, it -> safeAdd(acc, it.signedDelta) }
            val derivedOpening = safeSubtract(firstRunningRow.balanceAfterMinorUnits!!, prefixDelta)
            val reconstructedClosing = safeAdd(derivedOpening, netMovement)

            if (hasBlockers || mismatchCount > 0) {
                return StatementBalanceReconstructionReport(
                    status = StatementReconstructionStatus.DISCREPANCY,
                    owningAccountId = owningAccount.id,
                    owningAccountName = owningAccount.name,
                    currency = currency,
                    statementClosingDateEpochDay = statementClosingDate,
                    periodStartEpochDay = periodStartEpochDay,
                    periodEndEpochDay = periodEndEpochDay,
                    explicitOpeningBalanceMinorUnits = null,
                    explicitClosingBalanceMinorUnits = null,
                    derivedOpeningBalanceMinorUnits = derivedOpening,
                    reconstructedClosingBalanceMinorUnits = reconstructedClosing,
                    netMovementMinorUnits = netMovement,
                    discrepancyMinorUnits = null,
                    runningBalanceCheckedCount = checkedCount,
                    runningBalanceMismatchCount = mismatchCount,
                    firstMismatchRowIndex = firstMismatchRowIndex,
                    firstMismatchDetail = firstMismatchDetail,
                    hasCompletenessBlockers = true,
                    completenessBlockerReason = firstMismatchDetail ?: blockerReason,
                    isVerifiedForOpeningBalanceApplication = false,
                    effectiveOpeningBalanceMinorUnits = null,
                    summaryMessage = "Running balance check flagged an issue: ${firstMismatchDetail ?: blockerReason}."
                )
            }

            val status = if (isHistoryConfirmedCompleteByUser) {
                StatementReconstructionStatus.DERIVED_OPENING_VERIFIED
            } else {
                StatementReconstructionStatus.NEEDS_COMPLETENESS_CONFIRMATION
            }
            return StatementBalanceReconstructionReport(
                status = status,
                owningAccountId = owningAccount.id,
                owningAccountName = owningAccount.name,
                currency = currency,
                statementClosingDateEpochDay = statementClosingDate,
                periodStartEpochDay = periodStartEpochDay,
                periodEndEpochDay = periodEndEpochDay,
                explicitOpeningBalanceMinorUnits = null,
                explicitClosingBalanceMinorUnits = null,
                derivedOpeningBalanceMinorUnits = derivedOpening,
                reconstructedClosingBalanceMinorUnits = reconstructedClosing,
                netMovementMinorUnits = netMovement,
                discrepancyMinorUnits = 0L,
                runningBalanceCheckedCount = checkedCount,
                runningBalanceMismatchCount = 0,
                firstMismatchRowIndex = null,
                firstMismatchDetail = null,
                hasCompletenessBlockers = false,
                completenessBlockerReason = null,
                isVerifiedForOpeningBalanceApplication = isHistoryConfirmedCompleteByUser && derivedOpening >= 0L,
                effectiveOpeningBalanceMinorUnits = if (isHistoryConfirmedCompleteByUser && derivedOpening >= 0L) derivedOpening else null,
                summaryMessage = if (isHistoryConfirmedCompleteByUser) {
                    "All $checkedCount running balance checkpoints verified. Derived opening: ${MoneyFormatter.format(Money(derivedOpening), currency)}, closing: ${MoneyFormatter.format(Money(reconstructedClosing), currency)}."
                } else {
                    "All $checkedCount running balance checkpoints align (opening ${MoneyFormatter.format(Money(derivedOpening), currency)} → closing ${MoneyFormatter.format(Money(reconstructedClosing), currency)}). Confirm completeness if you want to apply the derived opening balance."
                }
            )
        }

        // Case 5: No opening, closing, or running balance available
        return StatementBalanceReconstructionReport(
            status = StatementReconstructionStatus.CANNOT_RECONSTRUCT,
            owningAccountId = owningAccount.id,
            owningAccountName = owningAccount.name,
            currency = currency,
            statementClosingDateEpochDay = statementClosingDate,
            periodStartEpochDay = periodStartEpochDay,
            periodEndEpochDay = periodEndEpochDay,
            explicitOpeningBalanceMinorUnits = null,
            explicitClosingBalanceMinorUnits = null,
            derivedOpeningBalanceMinorUnits = null,
            reconstructedClosingBalanceMinorUnits = null,
            netMovementMinorUnits = netMovement,
            discrepancyMinorUnits = null,
            runningBalanceCheckedCount = 0,
            runningBalanceMismatchCount = 0,
            firstMismatchRowIndex = null,
            firstMismatchDetail = null,
            hasCompletenessBlockers = hasBlockers,
            completenessBlockerReason = blockerReason,
            isVerifiedForOpeningBalanceApplication = false,
            effectiveOpeningBalanceMinorUnits = null,
            summaryMessage = "This CSV does not contain an opening, closing, or running balance to verify against. Transactions will still post cleanly via the accounting engine."
        )
    }

    private data class ChronologicalRowItem(
        val row: CsvImportStagingRowEntity,
        val signedDelta: Long,
        val balanceAfterMinorUnits: Long?
    )

    private fun orderChronologically(
        rows: List<CsvImportStagingRowEntity>,
        owningAccountId: String,
        owningAccountType: AccountType,
        delimiter: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>,
        numberFormat: CsvNumberFormatOption,
        currency: SupportedCurrency
    ): List<ChronologicalRowItem> {
        if (rows.isEmpty()) return emptyList()

        val items = rows.map { row ->
            val rawBal = if (secondaryColumns.containsKey(SecondaryColumnRole.RUNNING_BALANCE)) {
                GenericCsvCodec.extractRunningBalanceFromRawRow(row.rawCsvRow, delimiter, secondaryColumns)
            } else {
                ""
            }
            val parsedBal = if (rawBal.isNotBlank()) {
                GenericCsvCodec.parseRegionalAmount(rawBal, numberFormat, currency)
            } else {
                null
            }
            ChronologicalRowItem(
                row = row,
                signedDelta = signedDeltaForAccount(owningAccountId, owningAccountType, row),
                balanceAfterMinorUnits = parsedBal
            )
        }

        val firstDate = items.first().row.occurredDateEpochDay!!
        val lastDate = items.last().row.occurredDateEpochDay!!
        val reverseChronological = when {
            firstDate > lastDate -> true
            firstDate < lastDate -> false
            else -> {
                val forwardHits = countContinuityHits(items)
                val reverseHits = countContinuityHits(items.asReversed())
                reverseHits > forwardHits
            }
        }

        return items.sortedWith { a, b ->
            val cmpDate = a.row.occurredDateEpochDay!!.compareTo(b.row.occurredDateEpochDay!!)
            if (cmpDate != 0) {
                cmpDate
            } else if (reverseChronological) {
                b.row.rowIndex.compareTo(a.row.rowIndex)
            } else {
                a.row.rowIndex.compareTo(b.row.rowIndex)
            }
        }
    }

    private fun countContinuityHits(items: List<ChronologicalRowItem>): Int {
        var hits = 0
        for (i in 0 until items.lastIndex) {
            val prevBal = items[i].balanceAfterMinorUnits ?: continue
            val nextBal = items[i + 1].balanceAfterMinorUnits ?: continue
            if (safeAdd(prevBal, items[i + 1].signedDelta) == nextBal) {
                hits++
            }
        }
        return hits
    }

    private fun signedDeltaForAccount(
        accountId: String,
        accountType: AccountType,
        row: CsvImportStagingRowEntity
    ): Long {
        val amount = row.amountMinorUnits ?: return 0L
        val flow = row.flowType ?: return 0L
        val src = row.resolvedSourceAccountId
        val dst = row.resolvedDestinationAccountId

        return if (accountType.isAsset) {
            when (flow) {
                FlowType.INCOME -> if (src == accountId) amount else 0L
                FlowType.EXPENSE -> if (src == accountId) safeNegate(amount) else 0L
                FlowType.INTERNAL_TRANSFER -> when {
                    src == accountId && dst == accountId -> 0L
                    src == accountId -> safeNegate(amount)
                    dst == accountId -> amount
                    else -> 0L
                }
                FlowType.DEBT_PRINCIPAL_REPAYMENT -> if (src == accountId) safeNegate(amount) else 0L
                FlowType.RECONCILIATION_ADJUSTMENT -> 0L
            }
        } else {
            when (flow) {
                FlowType.EXPENSE -> if (src == accountId) amount else 0L
                FlowType.DEBT_PRINCIPAL_REPAYMENT -> if (dst == accountId) safeNegate(amount) else 0L
                else -> 0L
            }
        }
    }

    private fun parsePeriodBounds(
        metadata: StatementMetadataSummary,
        dateFormat: CsvDateFormatOption
    ): Pair<Long?, Long?> {
        val explicitStart = metadata.periodStartRaw?.let { GenericCsvCodec.parseRegionalDate(it, dateFormat) }
        val explicitEnd = metadata.periodEndRaw?.let { GenericCsvCodec.parseRegionalDate(it, dateFormat) }
        if (explicitStart != null && explicitEnd != null) {
            return explicitStart to explicitEnd
        }
        val rawPeriod = metadata.statementPeriod?.trim().orEmpty()
        if (rawPeriod.isNotEmpty()) {
            val parts = rawPeriod.split(PERIOD_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size == 2) {
                val s = GenericCsvCodec.parseRegionalDate(parts[0], dateFormat)
                val e = GenericCsvCodec.parseRegionalDate(parts[1], dateFormat)
                if (s != null && e != null && s <= e) {
                    return s to e
                }
            }
        }
        return explicitStart to explicitEnd
    }

    private fun resolveDateFormat(batch: CsvImportStagingBatchEntity): CsvDateFormatOption {
        if (batch.dateFormatOption != CsvDateFormatOption.AUTO) return batch.dateFormatOption
        val name = batch.resolvedDateFormatName ?: return CsvDateFormatOption.AUTO
        return CsvDateFormatOption.entries.firstOrNull { it.displayName == name } ?: CsvDateFormatOption.AUTO
    }

    private fun resolveNumberFormat(batch: CsvImportStagingBatchEntity): CsvNumberFormatOption {
        if (batch.numberFormatOption != CsvNumberFormatOption.AUTO) return batch.numberFormatOption
        val name = batch.resolvedNumberFormatName ?: return CsvNumberFormatOption.AUTO
        return CsvNumberFormatOption.entries.firstOrNull { it.displayName == name } ?: CsvNumberFormatOption.AUTO
    }

    private fun safeAdd(a: Long, b: Long): Long =
        try { java.lang.Math.addExact(a, b) } catch (_: ArithmeticException) { a }

    private fun safeSubtract(a: Long, b: Long): Long =
        try { java.lang.Math.subtractExact(a, b) } catch (_: ArithmeticException) { a }

    private fun safeNegate(a: Long): Long =
        try { java.lang.Math.negateExact(a) } catch (_: ArithmeticException) { 0L }
}
