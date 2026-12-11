package com.argental.finance.domain.csv

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.domain.model.CsvDateFormatOption
import com.argental.finance.domain.model.CsvDebitCreditConvention
import com.argental.finance.domain.model.CsvDelimiterOption
import com.argental.finance.domain.model.CsvNumberFormatOption
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.FlowType
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.abs

enum class SecondaryColumnRole(val displayName: String) {
    VALUE_DATE("Value Date"),
    RUNNING_BALANCE("Bal After"),
    CHANNEL("Channel")
}

enum class HeaderDetectionConfidence(val label: String) {
    HIGH("High Confidence"),
    MEDIUM("Needs Review"),
    LOW("Uncertain — Confirm Header")
}

data class HeaderCandidateInfo(
    val recordIndex: Int,
    val rowNumber: Int,
    val headers: List<String>,
    val score: Int,
    val matchedRoleCount: Int,
    val previewLine: String
)

data class StatementMetadataSummary(
    val bankOrProvider: String? = null,
    val accountName: String? = null,
    val maskedAccountNumber: String? = null,
    val accountType: String? = null,
    val currencyCode: String? = null,
    val statementPeriod: String? = null,
    val openingBalanceRaw: String? = null,
    val closingBalanceRaw: String? = null,
    val totalDebitsRaw: String? = null,
    val totalCreditsRaw: String? = null,
    val extraFacts: List<Pair<String, String>> = emptyList(),
    val periodStartRaw: String? = null,
    val periodEndRaw: String? = null
) {
    fun isEmpty(): Boolean =
        bankOrProvider == null &&
            accountName == null &&
            maskedAccountNumber == null &&
            accountType == null &&
            currencyCode == null &&
            statementPeriod == null &&
            openingBalanceRaw == null &&
            closingBalanceRaw == null &&
            totalDebitsRaw == null &&
            totalCreditsRaw == null &&
            extraFacts.isEmpty()

    fun displayEntries(): List<Pair<String, String>> {
        val entries = mutableListOf<Pair<String, String>>()
        bankOrProvider?.let { entries += "Institution" to it }
        accountName?.let { entries += "Account Name" to it }
        maskedAccountNumber?.let { entries += "Account No." to it }
        accountType?.let { entries += "Account Type" to it }
        currencyCode?.let { entries += "Currency" to it }
        statementPeriod?.let { entries += "Period" to it }
        openingBalanceRaw?.let { entries += "Opening Balance" to it }
        closingBalanceRaw?.let { entries += "Closing Balance" to it }
        totalDebitsRaw?.let { entries += "Total Debits" to it }
        totalCreditsRaw?.let { entries += "Total Credits" to it }
        entries += extraFacts
        return entries
    }
}

data class ColumnAutoDetectionResult(
    val columnMappings: Map<CsvTargetField, Int>,
    val confidenceScores: Map<CsvTargetField, Int>,
    val suggestedConvention: CsvDebitCreditConvention,
    val secondaryColumns: Map<SecondaryColumnRole, Int> = emptyMap()
)

data class ResolvedDateDetection(
    val resolvedFormat: CsvDateFormatOption,
    val isAmbiguous: Boolean
)

data class ResolvedGenericAmountAndFlow(
    val flowType: FlowType?,
    val positiveAmountMinorUnits: Long?,
    val errorMessage: String? = null
)

data class GenericCsvParsedRow(
    val dataRowIndex: Int,
    val rawCsvRow: String,
    val columnCountMismatch: Boolean,
    val rawDate: String,
    val rawAmount: String,
    val rawDebit: String,
    val rawCredit: String,
    val rawFlowType: String,
    val rawDescription: String,
    val rawSourceAccount: String,
    val rawDestinationAccount: String,
    val rawCategory: String,
    val rawSubcategory: String,
    val rawBankReference: String,
    val rawCurrency: String,
    val rawValueDate: String = "",
    val rawRunningBalance: String = "",
    val rawChannel: String = ""
)

data class GenericCsvInspectionSuccess(
    val headers: List<String>,
    val headerFingerprint: String,
    val verifiedFormat: VerifiedStatementFormat?,
    val resolvedDelimiter: Char,
    val selectedHeaderRecordIndex: Int,
    val selectedHeaderRowNumber: Int,
    val headerDetectionConfidence: HeaderDetectionConfidence,
    val requiresHeaderConfirmation: Boolean,
    val headerConfirmationReason: String?,
    val candidateHeaders: List<HeaderCandidateInfo>,
    val allNonBlankRowCandidates: List<HeaderCandidateInfo>,
    val statementMetadata: StatementMetadataSummary,
    val skippedLeadingRowCount: Int,
    val skippedTrailingSummaryRowCount: Int,
    val dataRowCount: Int,
    val sampleBodyRows: List<List<String>>,
    val autoDetection: ColumnAutoDetectionResult,
    val dateDetection: ResolvedDateDetection,
    val detectedNumberFormat: CsvNumberFormatOption
)

sealed interface GenericCsvInspectionResult {
    data class Success(val inspection: GenericCsvInspectionSuccess) : GenericCsvInspectionResult
    data class Failure(val message: String) : GenericCsvInspectionResult
}

sealed interface GenericCsvParseResult {
    data class Success(
        val headers: List<String>,
        val headerFingerprint: String,
        val verifiedFormat: VerifiedStatementFormat?,
        val resolvedDelimiter: Char,
        val rows: List<GenericCsvParsedRow>,
        val resolvedHeaderRecordIndex: Int = 0,
        val resolvedHeaderRowNumber: Int = 1,
        val secondaryColumns: Map<SecondaryColumnRole, Int> = emptyMap(),
        val statementMetadata: StatementMetadataSummary = StatementMetadataSummary(),
        val skippedLeadingRowCount: Int = 0,
        val skippedTrailingSummaryRowCount: Int = 0
    ) : GenericCsvParseResult

    data class Failure(val message: String) : GenericCsvParseResult
}

object GenericCsvCodec {

    private val CANDIDATE_DELIMITERS = listOf(',', ';', '\t', '|')

    private val SEP_DIRECTIVE_REGEX = Regex(
        """^\s*sep\s*=\s*(.+?)\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_TIME_REGEX = Regex(
        """(?:\s+|T)\d{1,2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:\s*[AaPp][Mm])?(?:Z|[+-]\d{2}:?\d{2})?\s*$"""
    )
    private val SLASH_DATE_REGEX = Regex("""^(\d{1,2})/(\d{1,2})/(\d{2}|\d{4})$""")
    private val DASH_DATE_REGEX = Regex("""^(\d{1,2})-(\d{1,2})-(\d{2}|\d{4})$""")
    private val DOT_DATE_REGEX = Regex("""^(\d{1,2})\.(\d{1,2})\.(\d{2}|\d{4})$""")
    private val YMD_SLASH_REGEX = Regex("""^\d{4}/\d{1,2}/\d{1,2}$""")
    private val COMPACT_YMD_REGEX = Regex("""^\d{8}$""")
    private val DD_MMM_REGEX = Regex("""^\d{1,2}[\s-]+[A-Za-z]{3,9}[\s-]+(?:\d{2}|\d{4})$""")
    private val MMM_DD_REGEX = Regex("""^[A-Za-z]{3,9}\s+\d{1,2},?\s+(?:\d{2}|\d{4})$""")

    private val TRAILING_DR_CR_REGEX = Regex(
        """\s+\b(DR|CR)\b\.?\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val ACCOUNTING_PARENS_REGEX = Regex("""^\((.+)\)$""")
    private val CURRENCY_TOKEN_REGEX = Regex(
        """(?:₦|\$|£|€|₵|¥|₹|\bNGN\b|\bUSD\b|\bGBP\b|\bEUR\b|\bGHS\b|\bKES\b|\bKSH\b|\bZAR\b|\bXOF\b|\bCFA\b|\bJPY\b|\bKWD\b|\bKD\b|\bCAD\b|\bAUD\b|\bINR\b)""",
        RegexOption.IGNORE_CASE
    )

    private val ISO_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ISO_LOCAL_DATE.withResolverStyle(ResolverStyle.STRICT)
    private val COMPACT_YMD_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val YMD_SLASH_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu/M/d", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val DMY_SLASH_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d/M/uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val DMY_SLASH_2Y_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d/M/uu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val MDY_SLASH_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M/d/uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val MDY_SLASH_2Y_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M/d/uu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val DMY_DASH_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d-M-uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val DMY_DASH_2Y_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d-M-uu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val MDY_DASH_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M-d-uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val MDY_DASH_2Y_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M-d-uu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val DMY_DOT_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d.M.uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)
    private val DMY_DOT_2Y_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d.M.uu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

    private fun ciFormatter(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT)

    private val DD_MMM_YYYY_SPACE_FORMATTER = ciFormatter("d MMM uuuu")
    private val DD_MMM_YY_SPACE_FORMATTER = ciFormatter("d MMM uu")
    private val DD_MMMM_YYYY_SPACE_FORMATTER = ciFormatter("d MMMM uuuu")
    private val DD_MMM_YYYY_DASH_FORMATTER = ciFormatter("d-MMM-uuuu")
    private val DD_MMM_YY_DASH_FORMATTER = ciFormatter("d-MMM-uu")
    private val DD_MMMM_YYYY_DASH_FORMATTER = ciFormatter("d-MMMM-uuuu")
    private val MMM_DD_YYYY_COMMA_FORMATTER = ciFormatter("MMM d, uuuu")
    private val MMM_DD_YY_COMMA_FORMATTER = ciFormatter("MMM d, uu")
    private val MMMM_DD_YYYY_COMMA_FORMATTER = ciFormatter("MMMM d, uuuu")
    private val MMM_DD_YYYY_SPACE_FORMATTER = ciFormatter("MMM d uuuu")
    private val MMM_DD_YY_SPACE_FORMATTER = ciFormatter("MMM d uu")
    private val MMMM_DD_YYYY_SPACE_FORMATTER = ciFormatter("MMMM d uuuu")

    fun normalizeHeader(raw: String): String = CsvDictionaries.normalizeHeader(raw)

    fun normalizeDescription(raw: String): String = CsvDictionaries.normalizeText(raw)

    fun isEmptyAmountPlaceholder(raw: String): Boolean = CsvDictionaries.isEmptyPlaceholder(raw)

    fun computeHeaderFingerprint(headers: List<String>): String {
        val canonical = headers.joinToString(separator = "\u001F") { normalizeHeader(it) }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }

    fun serializeColumnMappings(mappings: Map<CsvTargetField, Int>): String =
        mappings.entries
            .sortedBy { it.key.ordinal }
            .joinToString(separator = ";") { "${it.key.name}=${it.value}" }

    fun deserializeColumnMappings(serialized: String): Map<CsvTargetField, Int> {
        if (serialized.isBlank()) return emptyMap()
        val result = linkedMapOf<CsvTargetField, Int>()
        for (pair in serialized.split(';')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val keyName = pair.substring(0, idx).trim()
            val colIdx = pair.substring(idx + 1).trim().toIntOrNull() ?: continue
            val field = enumValues<CsvTargetField>().firstOrNull { it.name == keyName } ?: continue
            if (colIdx >= 0) result[field] = colIdx
        }
        return result
    }

    fun serializeConfidenceScores(scores: Map<CsvTargetField, Int>): String =
        scores.entries
            .sortedBy { it.key.ordinal }
            .joinToString(separator = ";") { "${it.key.name}=${it.value}" }

    fun deserializeConfidenceScores(serialized: String): Map<CsvTargetField, Int> {
        if (serialized.isBlank()) return emptyMap()
        val result = linkedMapOf<CsvTargetField, Int>()
        for (pair in serialized.split(';')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val keyName = pair.substring(0, idx).trim()
            val score = pair.substring(idx + 1).trim().toIntOrNull() ?: continue
            val field = enumValues<CsvTargetField>().firstOrNull { it.name == keyName } ?: continue
            result[field] = score
        }
        return result
    }

    // ---------------------------------------------------------------------
    // Delimiter & Header Inspection
    // ---------------------------------------------------------------------

    fun detectSepDirectiveDelimiter(rawInput: String): Char? {
        val firstLine = rawInput
            .removePrefix("\uFEFF")
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?: return null
        val match = SEP_DIRECTIVE_REGEX.matchEntire(firstLine.trim()) ?: return null
        val token = match.groupValues[1].trim()
        return when {
            token.equals("\\t", ignoreCase = true) || token.equals("tab", ignoreCase = true) -> '\t'
            token.length == 1 && token[0] in CANDIDATE_DELIMITERS -> token[0]
            else -> null
        }
    }

    private fun isSepDirectiveRecord(rec: CsvParsedRecord): Boolean {
        val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
        return nonBlank.size == 1 && SEP_DIRECTIVE_REGEX.matches(nonBlank.first())
    }

    fun detectDelimiter(rawInput: String): Char {
        detectSepDirectiveDelimiter(rawInput)?.let { return it }

        val sampleLines = rawInput
            .removePrefix("\uFEFF")
            .lineSequence()
            .filter { it.isNotBlank() && !SEP_DIRECTIVE_REGEX.matches(it.trim()) }
            .take(40)
            .toList()
        if (sampleLines.isEmpty()) return ','

        var bestDelimiter = ','
        var bestScore = Int.MIN_VALUE

        for (candidate in CANDIDATE_DELIMITERS) {
            val counts = sampleLines.map { countUnquotedOccurrences(it, candidate) }
            val multiColRows = counts.count { it >= 2 }
            val anyColRows = counts.count { it >= 1 }
            if (anyColRows == 0) continue

            val modeCount = counts.filter { it >= 2 }.groupingBy { it }.eachCount().maxByOrNull { it.value }
            val consistentRows = modeCount?.value ?: 0
            val tableBonus = if ((modeCount?.key ?: 0) >= 2 && consistentRows >= 2) {
                consistentRows * 25 + (modeCount?.key ?: 0) * 10
            } else {
                0
            }
            val score = tableBonus + multiColRows * 6 + anyColRows

            if (score > bestScore) {
                bestScore = score
                bestDelimiter = candidate
            }
        }
        return bestDelimiter
    }

    private fun countUnquotedOccurrences(line: String, target: Char): Int {
        var inQuotes = false
        var count = 0
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    i += 2
                    continue
                }
                inQuotes = !inQuotes
            } else if (!inQuotes && ch == target) {
                count++
            }
            i++
        }
        return count
    }

    fun inspectCsv(
        csvText: String,
        delimiterOption: CsvDelimiterOption = CsvDelimiterOption.AUTO,
        headerRowIndexOverride: Int? = null
    ): GenericCsvInspectionResult {
        val resolvedDelimiter = delimiterOption.delimiterChar ?: detectDelimiter(csvText)
        val rawParsed = CsvRfc4180Parser.parseAllRecords(
            rawInput = csvText,
            delimiter = resolvedDelimiter
        ) as? CsvRawParseResult.Success
            ?: return GenericCsvInspectionResult.Failure(
                "Could not parse CSV file using delimiter '$resolvedDelimiter'. Try changing the delimiter."
            )

        val allRecords = rawParsed.document.records
        if (allRecords.isEmpty()) {
            return GenericCsvInspectionResult.Failure("CSV file does not contain any rows.")
        }

        val candidates = buildHeaderCandidates(allRecords)
        val allNonBlankCandidates = buildAllNonBlankRowCandidates(allRecords)
        if (candidates.isEmpty() && allNonBlankCandidates.isEmpty()) {
            return GenericCsvInspectionResult.Failure("CSV file does not contain any readable header or data rows.")
        }

        val chosenIdx = when {
            headerRowIndexOverride != null && headerRowIndexOverride in allRecords.indices ->
                headerRowIndexOverride
            candidates.isNotEmpty() -> candidates.first().recordIndex
            else -> allNonBlankCandidates.first().recordIndex
        }

        val headerRecord = allRecords[chosenIdx]
        val headers = headerRecord.fields.mapIndexed { idx, col ->
            col.trim().ifEmpty { "Column ${idx + 1}" }
        }
        if (headers.all { it.startsWith("Column ") }) {
            return GenericCsvInspectionResult.Failure("Selected header row ${headerRecord.rowNumber} is blank.")
        }

        val leadingRecords = allRecords.take(chosenIdx)
        val afterHeader = allRecords.drop(chosenIdx + 1)
        val partitioned = partitionTransactionBodyAndFooter(
            recordsAfterHeader = afterHeader,
            headerCount = headers.size,
            columnMappings = emptyMap()
        )
        val sampleRows = partitioned.transactionRecords.take(25).map { it.fields }

        val chosenCandidate = candidates.firstOrNull { it.recordIndex == chosenIdx }
        val secondCandidate = candidates.firstOrNull { it.recordIndex != chosenIdx }
        val confidence = when {
            headerRowIndexOverride != null -> HeaderDetectionConfidence.HIGH
            chosenCandidate == null -> HeaderDetectionConfidence.LOW
            chosenCandidate.matchedRoleCount >= 3 && chosenCandidate.score >= 180 -> HeaderDetectionConfidence.HIGH
            chosenCandidate.matchedRoleCount >= 2 -> HeaderDetectionConfidence.MEDIUM
            else -> HeaderDetectionConfidence.LOW
        }
        val closeSecond = headerRowIndexOverride == null &&
            chosenCandidate != null &&
            secondCandidate != null &&
            secondCandidate.matchedRoleCount >= 3 &&
            (chosenCandidate.score - secondCandidate.score) < 35

        val requiresConfirm = confidence != HeaderDetectionConfidence.HIGH ||
            closeSecond ||
            partitioned.transactionRecords.isEmpty()

        val reason = when {
            partitioned.transactionRecords.isEmpty() ->
                "No transaction data rows were found below row ${headerRecord.rowNumber}. Confirm the header row or delimiter."
            confidence == HeaderDetectionConfidence.LOW ->
                "Could not confidently recognize standard bank column headers. Please confirm the header row."
            closeSecond ->
                "Multiple rows looked like possible table headers. Please verify Row ${headerRecord.rowNumber} is correct."
            confidence == HeaderDetectionConfidence.MEDIUM ->
                "Partial header match on Row ${headerRecord.rowNumber}. Verify column mappings before importing."
            else -> null
        }

        val autoDetection = autoDetectMappings(headers = headers, sampleRows = sampleRows)
        val dateSamples = autoDetection.columnMappings[CsvTargetField.DATE]?.let { dateCol ->
            sampleRows.mapNotNull { it.getOrNull(dateCol)?.trim()?.takeIf { s -> s.isNotEmpty() } }
        }.orEmpty()
        val dateDetection = detectDateFormat(dateSamples)

        val numericSamples = buildList {
            for (field in listOf(CsvTargetField.AMOUNT, CsvTargetField.DEBIT, CsvTargetField.CREDIT)) {
                val colIdx = autoDetection.columnMappings[field] ?: continue
                sampleRows.forEach { row ->
                    row.getOrNull(colIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }
        val numberFormat = detectNumberFormat(numericSamples)
        val metadata = extractStatementMetadata(
            leadingRecords = leadingRecords,
            trailingSummaryRecords = partitioned.trailingSummaryRecords,
            balanceCarryRecords = partitioned.balanceCarryRecords
        )
        val verifiedFormat = CsvDictionaries.detectVerifiedStatementFormat(headers)

        return GenericCsvInspectionResult.Success(
            GenericCsvInspectionSuccess(
                headers = headers,
                headerFingerprint = computeHeaderFingerprint(headers),
                verifiedFormat = verifiedFormat,
                resolvedDelimiter = resolvedDelimiter,
                selectedHeaderRecordIndex = chosenIdx,
                selectedHeaderRowNumber = headerRecord.rowNumber,
                headerDetectionConfidence = confidence,
                requiresHeaderConfirmation = requiresConfirm,
                headerConfirmationReason = reason,
                candidateHeaders = candidates.take(8),
                allNonBlankRowCandidates = allNonBlankCandidates,
                statementMetadata = metadata,
                skippedLeadingRowCount = leadingRecords.count { rec ->
                    rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec)
                },
                skippedTrailingSummaryRowCount = partitioned.trailingSummaryRecords.size,
                dataRowCount = partitioned.transactionRecords.size,
                sampleBodyRows = partitioned.transactionRecords.take(5).map { it.fields },
                autoDetection = autoDetection,
                dateDetection = dateDetection,
                detectedNumberFormat = numberFormat
            )
        )
    }

    fun parseWithMappings(
        csvText: String,
        delimiterOption: CsvDelimiterOption,
        columnMappings: Map<CsvTargetField, Int>,
        headerRowIndexOverride: Int? = null
    ): GenericCsvParseResult {
        val resolvedDelimiter = delimiterOption.delimiterChar ?: detectDelimiter(csvText)
        val rawParsed = CsvRfc4180Parser.parseAllRecords(
            rawInput = csvText,
            delimiter = resolvedDelimiter
        ) as? CsvRawParseResult.Success
            ?: return GenericCsvParseResult.Failure("Failed to parse CSV rows with delimiter '$resolvedDelimiter'.")

        val allRecords = rawParsed.document.records
        if (allRecords.isEmpty()) {
            return GenericCsvParseResult.Failure("CSV file does not contain any records.")
        }

        val resolvedIdx = when {
            headerRowIndexOverride != null && headerRowIndexOverride in allRecords.indices ->
                headerRowIndexOverride
            else ->
                buildHeaderCandidates(allRecords).firstOrNull()?.recordIndex
                    ?: allRecords.indexOfFirst { rec ->
                        rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec)
                    }.takeIf { it >= 0 }
                    ?: 0
        }

        val headerRecord = allRecords[resolvedIdx]
        val headers = headerRecord.fields.mapIndexed { idx, raw ->
            raw.trim().ifEmpty { "Column ${idx + 1}" }
        }
        val leadingRecords = allRecords.take(resolvedIdx)
        val afterHeader = allRecords.drop(resolvedIdx + 1)
        val partitioned = partitionTransactionBodyAndFooter(
            recordsAfterHeader = afterHeader,
            headerCount = headers.size,
            columnMappings = columnMappings
        )
        if (partitioned.transactionRecords.isEmpty()) {
            return GenericCsvParseResult.Failure("CSV file contains headers (Row ${headerRecord.rowNumber}) but no transaction rows.")
        }

        val autoSec = autoDetectMappings(
            headers = headers,
            sampleRows = partitioned.transactionRecords.take(20).map { it.fields }
        ).secondaryColumns.filterValues { colIdx -> colIdx !in columnMappings.values }

        val statementMetadata = extractStatementMetadata(
            leadingRecords = leadingRecords,
            trailingSummaryRecords = partitioned.trailingSummaryRecords,
            balanceCarryRecords = partitioned.balanceCarryRecords
        )
        val verifiedFormat = CsvDictionaries.detectVerifiedStatementFormat(headers)

        fun cell(fields: List<String>, target: CsvTargetField): String {
            val colIdx = columnMappings[target] ?: return ""
            return fields.getOrNull(colIdx)?.trim().orEmpty()
        }

        fun secCell(fields: List<String>, role: SecondaryColumnRole): String {
            val colIdx = autoSec[role] ?: return ""
            return fields.getOrNull(colIdx)?.trim().orEmpty()
        }

        val rows = partitioned.transactionRecords.map { rec ->
            val fields = rec.fields
            GenericCsvParsedRow(
                dataRowIndex = rec.rowNumber,
                rawCsvRow = rec.rawRowText,
                columnCountMismatch = fields.size != headers.size,
                rawDate = cell(fields, CsvTargetField.DATE),
                rawAmount = cell(fields, CsvTargetField.AMOUNT),
                rawDebit = cell(fields, CsvTargetField.DEBIT),
                rawCredit = cell(fields, CsvTargetField.CREDIT),
                rawFlowType = cell(fields, CsvTargetField.FLOW_TYPE),
                rawDescription = cell(fields, CsvTargetField.DESCRIPTION),
                rawSourceAccount = cell(fields, CsvTargetField.SOURCE_ACCOUNT),
                rawDestinationAccount = cell(fields, CsvTargetField.DESTINATION_ACCOUNT),
                rawCategory = cell(fields, CsvTargetField.CATEGORY),
                rawSubcategory = cell(fields, CsvTargetField.SUBCATEGORY),
                rawBankReference = cell(fields, CsvTargetField.BANK_REFERENCE),
                rawCurrency = cell(fields, CsvTargetField.CURRENCY),
                rawValueDate = secCell(fields, SecondaryColumnRole.VALUE_DATE),
                rawRunningBalance = secCell(fields, SecondaryColumnRole.RUNNING_BALANCE),
                rawChannel = secCell(fields, SecondaryColumnRole.CHANNEL)
            )
        }

        return GenericCsvParseResult.Success(
            headers = headers,
            headerFingerprint = computeHeaderFingerprint(headers),
            verifiedFormat = verifiedFormat,
            resolvedDelimiter = resolvedDelimiter,
            rows = rows,
            resolvedHeaderRecordIndex = resolvedIdx,
            resolvedHeaderRowNumber = headerRecord.rowNumber,
            secondaryColumns = autoSec,
            statementMetadata = statementMetadata,
            skippedLeadingRowCount = leadingRecords.count { rec ->
                rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec)
            },
            skippedTrailingSummaryRowCount = partitioned.trailingSummaryRecords.size
        )
    }

    // ---------------------------------------------------------------------
    // Column Auto-Detection Powered by CsvDictionaries
    // ---------------------------------------------------------------------

    fun autoDetectMappings(
        headers: List<String>,
        sampleRows: List<List<String>>
    ): ColumnAutoDetectionResult {
        val assignedMappings = linkedMapOf<CsvTargetField, Int>()
        val assignedScores = linkedMapOf<CsvTargetField, Int>()
        val usedColumns = hashSetOf<Int>()
        val secondaryColumns = linkedMapOf<SecondaryColumnRole, Int>()

        val candidates = mutableListOf<Triple<CsvTargetField, Int, Int>>()

        headers.forEachIndexed { colIdx, rawHeader ->
            val role = CsvDictionaries.lookupHeaderRole(rawHeader)
            val ambiguous = CsvDictionaries.lookupAmbiguousRoles(rawHeader)
            val samples = sampleRows
                .take(20)
                .mapNotNull { it.getOrNull(colIdx)?.trim()?.takeIf { s -> s.isNotEmpty() } }

            if (ambiguous.isNotEmpty()) {
                for (candRole in ambiguous) {
                    val target = candRole.targetField ?: continue
                    if ((target == CsvTargetField.SOURCE_ACCOUNT || target == CsvTargetField.DESTINATION_ACCOUNT) &&
                        isLikelyChannelColumn(rawHeader, samples)
                    ) {
                        secondaryColumns.putIfAbsent(SecondaryColumnRole.CHANNEL, colIdx)
                        continue
                    }
                    val score = scoreWithSamples(target, baseScore = 76, samples = samples)
                    if (score >= 50) {
                        candidates += Triple(target, colIdx, score)
                    }
                }
                return@forEachIndexed
            }

            if (role != null) {
                when (role) {
                    CsvColumnRole.IGNORE_VALUE_DATE -> {
                        secondaryColumns.putIfAbsent(SecondaryColumnRole.VALUE_DATE, colIdx)
                    }
                    CsvColumnRole.IGNORE_RUNNING_BALANCE -> {
                        secondaryColumns.putIfAbsent(SecondaryColumnRole.RUNNING_BALANCE, colIdx)
                    }
                    CsvColumnRole.IGNORE_CHANNEL -> {
                        secondaryColumns.putIfAbsent(SecondaryColumnRole.CHANNEL, colIdx)
                    }
                    CsvColumnRole.WEAK_REFERENCE,
                    CsvColumnRole.IGNORE_STATUS_OR_META -> Unit
                    else -> {
                        val target = role.targetField ?: return@forEachIndexed
                        if ((target == CsvTargetField.SOURCE_ACCOUNT || target == CsvTargetField.DESTINATION_ACCOUNT) &&
                            isLikelyChannelColumn(rawHeader, samples)
                        ) {
                            secondaryColumns.putIfAbsent(SecondaryColumnRole.CHANNEL, colIdx)
                            return@forEachIndexed
                        }
                        val score = scoreWithSamples(target, baseScore = 90, samples = samples)
                        if (score >= 50) {
                            candidates += Triple(target, colIdx, score)
                        }
                    }
                }
            }
        }

        for ((field, colIdx, score) in candidates.sortedByDescending { it.third }) {
            if (assignedMappings.containsKey(field) || usedColumns.contains(colIdx)) continue
            assignedMappings[field] = colIdx
            assignedScores[field] = score.coerceIn(0, 99)
            usedColumns += colIdx
        }

        val cleanedSecondary = secondaryColumns.filterValues { it !in usedColumns }

        val hasDebit = (assignedScores[CsvTargetField.DEBIT] ?: 0) >= 55
        val hasCredit = (assignedScores[CsvTargetField.CREDIT] ?: 0) >= 55
        val hasAmount = (assignedScores[CsvTargetField.AMOUNT] ?: 0) >= 55
        val hasFlowType = (assignedScores[CsvTargetField.FLOW_TYPE] ?: 0) >= 55

        val convention = when {
            hasDebit && hasCredit && !hasAmount ->
                CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS
            hasDebit && hasCredit && (assignedScores[CsvTargetField.AMOUNT] ?: 0) < 85 -> {
                assignedMappings.remove(CsvTargetField.AMOUNT)
                assignedScores.remove(CsvTargetField.AMOUNT)
                CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS
            }
            hasFlowType -> {
                val flowIdx = assignedMappings[CsvTargetField.FLOW_TYPE]
                val flowSamples = if (flowIdx != null) {
                    sampleRows.take(20).mapNotNull { it.getOrNull(flowIdx)?.trim() }
                } else {
                    emptyList()
                }
                if (flowSamples.any { CsvDictionaries.parseExplicitFlowType(it) != null }) {
                    CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN
                } else {
                    inferSingleAmountPolarity(assignedMappings[CsvTargetField.AMOUNT], sampleRows)
                }
            }
            else -> inferSingleAmountPolarity(assignedMappings[CsvTargetField.AMOUNT], sampleRows)
        }

        return ColumnAutoDetectionResult(
            columnMappings = assignedMappings,
            confidenceScores = assignedScores,
            suggestedConvention = convention,
            secondaryColumns = cleanedSecondary
        )
    }

    private fun inferSingleAmountPolarity(
        amountColIdx: Int?,
        sampleRows: List<List<String>>
    ): CsvDebitCreditConvention {
        if (amountColIdx == null) return CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME
        val parsed = sampleRows
            .take(25)
            .mapNotNull { row ->
                row.getOrNull(amountColIdx)?.let {
                    parseRegionalAmount(it, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT)
                }
            }
        val negCount = parsed.count { it < 0L }
        val posCount = parsed.count { it > 0L }
        return if (negCount == 0 && posCount > 0) {
            CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME
        } else {
            CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME
        }
    }

    private fun scoreWithSamples(
        target: CsvTargetField,
        baseScore: Int,
        samples: List<String>
    ): Int {
        if (samples.isEmpty()) return baseScore
        var delta = 0
        when (target) {
            CsvTargetField.DATE -> {
                val valid = samples.count { parseRegionalDate(it, CsvDateFormatOption.AUTO) != null }
                delta += if (valid * 2 >= samples.size) 8 else if (valid == 0) -50 else -15
            }
            CsvTargetField.AMOUNT, CsvTargetField.DEBIT, CsvTargetField.CREDIT -> {
                val nonEmpty = samples.filterNot { isEmptyAmountPlaceholder(it) }
                if (nonEmpty.isNotEmpty()) {
                    val valid = nonEmpty.count {
                        parseRegionalAmount(it, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null
                    }
                    delta += if (valid * 2 >= nonEmpty.size) 7 else if (valid == 0) -50 else -15
                }
            }
            CsvTargetField.FLOW_TYPE -> {
                val valid = samples.count { CsvDictionaries.parseExplicitFlowType(it) != null }
                delta += if (valid * 2 >= samples.size) 8 else if (valid == 0) -30 else 0
            }
            CsvTargetField.CURRENCY -> {
                val valid = samples.count { CsvDictionaries.parseCurrencyToken(it) != null }
                delta += if (valid * 2 >= samples.size) 7 else if (valid == 0) -40 else 0
            }
            CsvTargetField.BANK_REFERENCE -> {
                val distinctRatio = samples.distinct().size.toDouble() / samples.size.toDouble()
                if (samples.size >= 4 && distinctRatio < 0.25) delta -= 45
            }
            CsvTargetField.DESCRIPTION -> {
                val avgLen = samples.map { it.length }.average()
                if (avgLen >= 8.0) delta += 5
            }
            else -> Unit
        }
        return (baseScore + delta).coerceIn(0, 99)
    }

    fun isLikelyChannelColumn(headerName: String, sampleValues: List<String>): Boolean {
        val role = CsvDictionaries.lookupHeaderRole(headerName)
        if (role == CsvColumnRole.IGNORE_CHANNEL) return true
        val nonEmpty = sampleValues.map { it.trim() }.filter { it.isNotEmpty() && !isEmptyAmountPlaceholder(it) }
        if (nonEmpty.isEmpty()) return false
        val hits = nonEmpty.count { CsvDictionaries.isChannelLikeValue(it) }
        return hits * 2 >= nonEmpty.size
    }

    fun detectSecondaryColumns(
        headers: List<String>,
        excludedColumns: Set<Int> = emptySet()
    ): Map<SecondaryColumnRole, Int> {
        val result = linkedMapOf<SecondaryColumnRole, Int>()
        headers.forEachIndexed { colIdx, raw ->
            if (colIdx in excludedColumns) return@forEachIndexed
            when (CsvDictionaries.lookupHeaderRole(raw)) {
                CsvColumnRole.IGNORE_VALUE_DATE -> result.putIfAbsent(SecondaryColumnRole.VALUE_DATE, colIdx)
                CsvColumnRole.IGNORE_RUNNING_BALANCE -> result.putIfAbsent(SecondaryColumnRole.RUNNING_BALANCE, colIdx)
                CsvColumnRole.IGNORE_CHANNEL -> result.putIfAbsent(SecondaryColumnRole.CHANNEL, colIdx)
                else -> Unit
            }
        }
        return result
    }

    fun extractChannelFromRawRow(
        rawCsvRow: String,
        delimiter: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>
    ): String {
        val channelIdx = secondaryColumns[SecondaryColumnRole.CHANNEL] ?: return ""
        if (rawCsvRow.isBlank()) return ""
        val fields = CsvRfc4180Parser.parseSingleRecord(rawCsvRow, delimiter).orEmpty()
        return fields.getOrNull(channelIdx)?.trim().orEmpty()
    }

    fun extractRunningBalanceFromRawRow(
        rawCsvRow: String,
        delimiter: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>
    ): String {
        val balIdx = secondaryColumns[SecondaryColumnRole.RUNNING_BALANCE] ?: return ""
        if (rawCsvRow.isBlank()) return ""
        val fields = CsvRfc4180Parser.parseSingleRecord(rawCsvRow, delimiter).orEmpty()
        return fields.getOrNull(balIdx)?.trim().orEmpty()
    }

    fun extractSecondaryDisplaySummary(
        rawCsvRow: String,
        delimiter: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>
    ): String? {
        if (secondaryColumns.isEmpty() || rawCsvRow.isBlank()) return null
        val fields = CsvRfc4180Parser.parseSingleRecord(rawCsvRow, delimiter).orEmpty()
        if (fields.isEmpty()) return null
        val parts = mutableListOf<String>()
        secondaryColumns[SecondaryColumnRole.VALUE_DATE]?.let { idx ->
            fields.getOrNull(idx)?.trim()?.takeIf { it.isNotEmpty() && !isEmptyAmountPlaceholder(it) }
                ?.let { parts += "Value Date: $it" }
        }
        secondaryColumns[SecondaryColumnRole.RUNNING_BALANCE]?.let { idx ->
            fields.getOrNull(idx)?.trim()?.takeIf { it.isNotEmpty() && !isEmptyAmountPlaceholder(it) }
                ?.let { parts += "Bal After: $it" }
        }
        return parts.joinToString(" • ").ifBlank { null }
    }

    // ---------------------------------------------------------------------
    // Header Candidate Scoring & Footer/Summary Partitioning
    // ---------------------------------------------------------------------

    private fun buildHeaderCandidates(records: List<CsvParsedRecord>): List<HeaderCandidateInfo> {
        val searchLimit = minOf(records.size, 60)
        val maxColCount = records.take(searchLimit).maxOfOrNull { it.fields.size } ?: 1
        val candidates = mutableListOf<HeaderCandidateInfo>()

        for (i in 0 until searchLimit) {
            val rec = records[i]
            if (isSepDirectiveRecord(rec)) continue
            val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonBlank.size < 2) continue

            val exactRoles = rec.fields.count { CsvDictionaries.lookupHeaderRole(it) != null }
            val keyRoles = rec.fields.count {
                val role = CsvDictionaries.lookupHeaderRole(it)
                role == CsvColumnRole.DATE ||
                    role == CsvColumnRole.AMOUNT ||
                    role == CsvColumnRole.DEBIT ||
                    role == CsvColumnRole.CREDIT ||
                    role == CsvColumnRole.DESCRIPTION
            }

            if (exactRoles == 0 && nonBlank.size < 3) continue
            val followingRows = records.drop(i + 1).take(5)
            val widthSupport = followingRows.count { it.fields.size == rec.fields.size }
            val looksDataLike = nonBlank.any {
                parseRegionalDate(it, CsvDateFormatOption.AUTO) != null ||
                    parseRegionalAmount(it, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null
            }
            val ratioBonus = if (rec.fields.size >= maxColCount) 25 else 0
            val score = exactRoles * 45 + keyRoles * 30 + widthSupport * 12 + ratioBonus -
                if (looksDataLike && exactRoles == 0) 80 else 0

            val headers = rec.fields.mapIndexed { idx, col -> col.trim().ifEmpty { "Column ${idx + 1}" } }
            candidates += HeaderCandidateInfo(
                recordIndex = i,
                rowNumber = rec.rowNumber,
                headers = headers,
                score = score,
                matchedRoleCount = exactRoles,
                previewLine = nonBlank.take(5).joinToString(" | ")
            )
        }

        return candidates.sortedByDescending { it.score }
    }

    private fun buildAllNonBlankRowCandidates(records: List<CsvParsedRecord>): List<HeaderCandidateInfo> {
        return records.take(30).mapIndexedNotNull { idx, rec ->
            if (isSepDirectiveRecord(rec)) return@mapIndexedNotNull null
            val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonBlank.isEmpty()) return@mapIndexedNotNull null
            val headers = rec.fields.mapIndexed { colIdx, col -> col.trim().ifEmpty { "Column ${colIdx + 1}" } }
            HeaderCandidateInfo(
                recordIndex = idx,
                rowNumber = rec.rowNumber,
                headers = headers,
                score = nonBlank.size,
                matchedRoleCount = 0,
                previewLine = nonBlank.take(5).joinToString(" | ")
            )
        }
    }

    private data class BodyFooterPartition(
        val transactionRecords: List<CsvParsedRecord>,
        val trailingSummaryRecords: List<CsvParsedRecord>,
        val balanceCarryRecords: List<CsvParsedRecord> = emptyList()
    )

    private fun partitionTransactionBodyAndFooter(
        recordsAfterHeader: List<CsvParsedRecord>,
        headerCount: Int,
        columnMappings: Map<CsvTargetField, Int>
    ): BodyFooterPartition {
        val body = mutableListOf<CsvParsedRecord>()
        val trailing = mutableListOf<CsvParsedRecord>()
        val carryBalances = mutableListOf<CsvParsedRecord>()
        val descCol = columnMappings[CsvTargetField.DESCRIPTION]
        val dateCol = columnMappings[CsvTargetField.DATE]
        var seenFooter = false

        for (rec in recordsAfterHeader) {
            if (isSepDirectiveRecord(rec)) continue
            val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonBlank.isEmpty()) continue

            val firstCell = nonBlank.first()
            val descCell = descCol?.let { rec.fields.getOrNull(it)?.trim() }.orEmpty()
            val dateCell = dateCol?.let { rec.fields.getOrNull(it)?.trim() }.orEmpty()
            val hasDateInRow = if (dateCell.isNotEmpty()) {
                parseRegionalDate(dateCell, CsvDateFormatOption.AUTO) != null
            } else {
                parseRegionalDate(firstCell, CsvDateFormatOption.AUTO) != null
            }

            if (seenFooter) {
                trailing += rec
                continue
            }

            if (CsvDictionaries.isBalanceCarryRow(firstCell, descCell)) {
                carryBalances += rec
                continue
            }

            if (!hasDateInRow && CsvDictionaries.isSummaryOrBalanceRow(firstCell, descCell)) {
                seenFooter = true
                trailing += rec
                continue
            }

            if (body.isNotEmpty() && nonBlank.size <= 2 && headerCount >= 4 && !hasDateInRow) {
                seenFooter = true
                trailing += rec
                continue
            }

            body += rec
        }

        return BodyFooterPartition(
            transactionRecords = body,
            trailingSummaryRecords = trailing,
            balanceCarryRecords = carryBalances
        )
    }

    // ---------------------------------------------------------------------
    // Metadata Extraction
    // ---------------------------------------------------------------------

    fun extractStatementMetadata(
        leadingRecords: List<CsvParsedRecord>,
        trailingSummaryRecords: List<CsvParsedRecord> = emptyList(),
        balanceCarryRecords: List<CsvParsedRecord> = emptyList()
    ): StatementMetadataSummary {
        var bankOrProvider: String? = null
        var accountName: String? = null
        var maskedAccountNumber: String? = null
        var accountType: String? = null
        var currencyCode: String? = null
        var statementPeriod: String? = null
        var openingBalanceRaw: String? = null
        var closingBalanceRaw: String? = null
        var totalDebitsRaw: String? = null
        var totalCreditsRaw: String? = null
        var periodStartRaw: String? = null
        var periodEndRaw: String? = null
        val extraFacts = mutableListOf<Pair<String, String>>()

        fun absorbPair(rawKey: String, rawValue: String) {
            val cleanVal = rawValue.trim()
            if (cleanVal.isEmpty()) return
            val key = normalizeHeader(rawKey)
            if (key.isEmpty()) return

            if (CsvDictionaries.lookupHeaderRole(rawKey) == CsvColumnRole.IGNORE_CHANNEL) {
                return
            }

            when {
                key in setOf("bank", "bank name", "institution", "financial institution", "provider", "issuer") ->
                    if (bankOrProvider == null) bankOrProvider = cleanVal
                key in setOf("account name", "acct name", "account holder", "customer name", "holder name", "account title", "client name", "owner") ->
                    if (accountName == null && !CsvDictionaries.isChannelLikeValue(cleanVal)) accountName = cleanVal
                key in setOf("account number", "account no", "acct no", "acct number", "iban", "nuban", "card number") ->
                    if (maskedAccountNumber == null) maskedAccountNumber = maskAccountNumber(cleanVal)
                key in setOf("account type", "acct type", "product", "product name", "account category") ->
                    if (accountType == null) accountType = cleanVal
                key in setOf("currency", "ccy", "account currency", "currency code") ->
                    if (currencyCode == null) currencyCode = CsvDictionaries.parseCurrencyToken(cleanVal)?.code ?: cleanVal
                key in setOf("statement period", "period", "reporting period", "date range", "statement date range") ->
                    if (statementPeriod == null) statementPeriod = cleanVal
                key in setOf("from date", "start date", "period start") ->
                    if (periodStartRaw == null) periodStartRaw = cleanVal
                key in setOf("to date", "end date", "period end") ->
                    if (periodEndRaw == null) periodEndRaw = cleanVal
                key in setOf("opening balance", "beginning balance", "start balance", "open balance") ->
                    if (openingBalanceRaw == null) openingBalanceRaw = cleanVal
                key in setOf("closing balance", "ending balance", "end balance", "close balance", "available balance") ->
                    if (closingBalanceRaw == null) closingBalanceRaw = cleanVal
                key in setOf("total debits", "total debit", "total withdrawal", "total withdrawals", "total outflow") ->
                    if (totalDebitsRaw == null) totalDebitsRaw = cleanVal
                key in setOf("total credits", "total credit", "total deposit", "total deposits", "total inflow") ->
                    if (totalCreditsRaw == null) totalCreditsRaw = cleanVal
                else -> if (extraFacts.size < 4 && cleanVal.length <= 64) {
                    val prettyKey = rawKey.trim().trimEnd(':').trim()
                    if (prettyKey.length in 2..32 && extraFacts.none { it.first.equals(prettyKey, true) }) {
                        extraFacts += prettyKey to cleanVal
                    }
                }
            }
        }

        for (rec in (leadingRecords + trailingSummaryRecords)) {
            if (isSepDirectiveRecord(rec)) continue
            val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonBlank.isEmpty()) continue

            var idx = 0
            while (idx < nonBlank.size) {
                val cell = nonBlank[idx]
                val colonIdx = cell.indexOf(':')
                if (colonIdx in 2 until cell.length - 1 && !cell.startsWith("http", ignoreCase = true)) {
                    val k = cell.substring(0, colonIdx).trim()
                    val v = cell.substring(colonIdx + 1).trim()
                    if (normalizeHeader(k) in CsvDictionaries.METADATA_KEY_PHRASES) {
                        absorbPair(k, v)
                        idx++
                        continue
                    }
                }
                if (idx + 1 < nonBlank.size && normalizeHeader(cell) in CsvDictionaries.METADATA_KEY_PHRASES) {
                    absorbPair(cell, nonBlank[idx + 1])
                    idx += 2
                    continue
                }
                idx++
            }
        }

        for (rec in balanceCarryRecords) {
            val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonBlank.isEmpty()) continue
            val joinedText = nonBlank.joinToString(" ")
            val numericCell = nonBlank.lastOrNull { cell ->
                parseRegionalAmount(cell, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null
            }
            if (numericCell != null) {
                when {
                    CsvDictionaries.isOpeningBalanceCarryRow(nonBlank.first(), joinedText) && openingBalanceRaw == null ->
                        openingBalanceRaw = numericCell
                    CsvDictionaries.isClosingBalanceCarryRow(nonBlank.first(), joinedText) && closingBalanceRaw == null ->
                        closingBalanceRaw = numericCell
                }
            }
        }

        if (statementPeriod == null && periodStartRaw != null && periodEndRaw != null) {
            statementPeriod = "$periodStartRaw - $periodEndRaw"
        }

        return StatementMetadataSummary(
            bankOrProvider = bankOrProvider,
            accountName = accountName,
            maskedAccountNumber = maskedAccountNumber,
            accountType = accountType,
            currencyCode = currencyCode,
            statementPeriod = statementPeriod,
            openingBalanceRaw = openingBalanceRaw,
            closingBalanceRaw = closingBalanceRaw,
            totalDebitsRaw = totalDebitsRaw,
            totalCreditsRaw = totalCreditsRaw,
            extraFacts = extraFacts,
            periodStartRaw = periodStartRaw,
            periodEndRaw = periodEndRaw
        )
    }

    private fun maskAccountNumber(raw: String): String {
        val clean = raw.trim()
        val digits = clean.filter { it.isDigit() }
        if (digits.length <= 4) return clean
        return "****${digits.takeLast(4)}"
    }

    // ---------------------------------------------------------------------
    // Date & Number Parsing
    // ---------------------------------------------------------------------

    fun detectDateFormat(samples: List<String>): ResolvedDateDetection {
        val nonEmpty = samples.map { cleanDateToken(it) }.filter { it.isNotEmpty() }
        if (nonEmpty.isEmpty()) {
            return ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, isAmbiguous = false)
        }

        val slashParts = nonEmpty.mapNotNull { SLASH_DATE_REGEX.matchEntire(it) }
        if (slashParts.isNotEmpty()) {
            val firstGt12 = slashParts.any { it.groupValues[1].toInt() > 12 }
            val secondGt12 = slashParts.any { it.groupValues[2].toInt() > 12 }
            return when {
                firstGt12 && !secondGt12 -> ResolvedDateDetection(CsvDateFormatOption.DMY_SLASH, false)
                secondGt12 && !firstGt12 -> ResolvedDateDetection(CsvDateFormatOption.MDY_SLASH, false)
                else -> ResolvedDateDetection(CsvDateFormatOption.DMY_SLASH, isAmbiguous = true)
            }
        }

        val dashParts = nonEmpty.mapNotNull { DASH_DATE_REGEX.matchEntire(it) }
        if (dashParts.isNotEmpty()) {
            val firstGt12 = dashParts.any { it.groupValues[1].toInt() > 12 }
            val secondGt12 = dashParts.any { it.groupValues[2].toInt() > 12 }
            return when {
                firstGt12 && !secondGt12 -> ResolvedDateDetection(CsvDateFormatOption.DMY_DASH, false)
                secondGt12 && !firstGt12 -> ResolvedDateDetection(CsvDateFormatOption.MDY_DASH, false)
                else -> ResolvedDateDetection(CsvDateFormatOption.DMY_DASH, isAmbiguous = true)
            }
        }

        return when {
            nonEmpty.any { DOT_DATE_REGEX.matches(it) } ->
                ResolvedDateDetection(CsvDateFormatOption.DMY_DOT, false)
            nonEmpty.any { DD_MMM_REGEX.matches(it) } ->
                ResolvedDateDetection(CsvDateFormatOption.DD_MMM_YYYY, false)
            nonEmpty.any { MMM_DD_REGEX.matches(it) } ->
                ResolvedDateDetection(CsvDateFormatOption.MMM_DD_YYYY, false)
            nonEmpty.any { YMD_SLASH_REGEX.matches(it) } ->
                ResolvedDateDetection(CsvDateFormatOption.YMD_SLASH, false)
            nonEmpty.any { COMPACT_YMD_REGEX.matches(it) || tryParseFormatter(it, ISO_FORMATTER) != null } ->
                ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, false)
            else ->
                ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, false)
        }
    }

    fun parseRegionalDate(
        raw: String,
        option: CsvDateFormatOption
    ): Long? {
        val cleaned = cleanDateToken(raw)
        if (cleaned.isEmpty()) return null
        val localDate = when (option) {
            CsvDateFormatOption.AUTO -> parseAnyReasonableDate(cleaned)
            CsvDateFormatOption.ISO_YYYY_MM_DD -> tryParseAnyFormatter(cleaned, ISO_FORMATTER, COMPACT_YMD_FORMATTER)
            CsvDateFormatOption.DMY_SLASH -> tryParseAnyFormatter(cleaned, DMY_SLASH_FORMATTER, DMY_SLASH_2Y_FORMATTER)
            CsvDateFormatOption.MDY_SLASH -> tryParseAnyFormatter(cleaned, MDY_SLASH_FORMATTER, MDY_SLASH_2Y_FORMATTER)
            CsvDateFormatOption.DMY_DASH -> tryParseAnyFormatter(cleaned, DMY_DASH_FORMATTER, DMY_DASH_2Y_FORMATTER)
            CsvDateFormatOption.MDY_DASH -> tryParseAnyFormatter(cleaned, MDY_DASH_FORMATTER, MDY_DASH_2Y_FORMATTER)
            CsvDateFormatOption.DMY_DOT -> tryParseAnyFormatter(cleaned, DMY_DOT_FORMATTER, DMY_DOT_2Y_FORMATTER)
            CsvDateFormatOption.YMD_SLASH -> tryParseFormatter(cleaned, YMD_SLASH_FORMATTER)
            CsvDateFormatOption.DD_MMM_YYYY -> tryParseAnyFormatter(
                cleaned,
                DD_MMM_YYYY_SPACE_FORMATTER,
                DD_MMM_YY_SPACE_FORMATTER,
                DD_MMMM_YYYY_SPACE_FORMATTER,
                DD_MMM_YYYY_DASH_FORMATTER,
                DD_MMM_YY_DASH_FORMATTER,
                DD_MMMM_YYYY_DASH_FORMATTER
            )
            CsvDateFormatOption.MMM_DD_YYYY -> tryParseAnyFormatter(
                cleaned,
                MMM_DD_YYYY_COMMA_FORMATTER,
                MMM_DD_YY_COMMA_FORMATTER,
                MMMM_DD_YYYY_COMMA_FORMATTER,
                MMM_DD_YYYY_SPACE_FORMATTER,
                MMM_DD_YY_SPACE_FORMATTER,
                MMMM_DD_YYYY_SPACE_FORMATTER
            )
        }
        return localDate?.toEpochDay()
    }

    private fun parseAnyReasonableDate(cleaned: String): LocalDate? {
        if (cleaned.isEmpty()) return null
        return tryParseAnyFormatter(
            cleaned,
            ISO_FORMATTER,
            COMPACT_YMD_FORMATTER,
            YMD_SLASH_FORMATTER,
            DMY_SLASH_FORMATTER,
            DMY_SLASH_2Y_FORMATTER,
            MDY_SLASH_FORMATTER,
            MDY_SLASH_2Y_FORMATTER,
            DMY_DASH_FORMATTER,
            DMY_DASH_2Y_FORMATTER,
            MDY_DASH_FORMATTER,
            MDY_DASH_2Y_FORMATTER,
            DMY_DOT_FORMATTER,
            DMY_DOT_2Y_FORMATTER,
            DD_MMM_YYYY_SPACE_FORMATTER,
            DD_MMM_YY_SPACE_FORMATTER,
            DD_MMMM_YYYY_SPACE_FORMATTER,
            DD_MMM_YYYY_DASH_FORMATTER,
            DD_MMM_YY_DASH_FORMATTER,
            DD_MMMM_YYYY_DASH_FORMATTER,
            MMM_DD_YYYY_COMMA_FORMATTER,
            MMM_DD_YY_COMMA_FORMATTER,
            MMMM_DD_YYYY_COMMA_FORMATTER,
            MMM_DD_YYYY_SPACE_FORMATTER,
            MMM_DD_YY_SPACE_FORMATTER,
            MMMM_DD_YYYY_SPACE_FORMATTER
        )
    }

    private fun tryParseAnyFormatter(value: String, vararg formatters: DateTimeFormatter): LocalDate? {
        for (formatter in formatters) {
            tryParseFormatter(value, formatter)?.let { return it }
        }
        return null
    }

    private fun cleanDateToken(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return TRAILING_TIME_REGEX.replace(trimmed, "").trim()
    }

    private fun tryParseFormatter(value: String, formatter: DateTimeFormatter): LocalDate? {
        return try {
            LocalDate.parse(value, formatter)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    fun detectNumberFormat(samples: List<String>): CsvNumberFormatOption {
        var dotDecimalEvidence = 0
        var commaDecimalEvidence = 0

        for (raw in samples) {
            if (isEmptyAmountPlaceholder(raw)) continue
            val cleaned = stripSignAndCurrencyForDetection(raw)
            if (cleaned.isEmpty()) continue
            val lastDot = cleaned.lastIndexOf('.')
            val lastComma = cleaned.lastIndexOf(',')

            when {
                lastDot >= 0 && lastComma >= 0 ->
                    if (lastDot > lastComma) dotDecimalEvidence += 2 else commaDecimalEvidence += 2
                lastComma >= 0 -> {
                    val afterComma = cleaned.substring(lastComma + 1)
                    val commaCount = cleaned.count { it == ',' }
                    if (commaCount == 1 && afterComma.length in 1..2) commaDecimalEvidence++
                    else if (commaCount >= 1 && afterComma.length == 3) dotDecimalEvidence++
                }
                lastDot >= 0 -> {
                    val afterDot = cleaned.substring(lastDot + 1)
                    val dotCount = cleaned.count { it == '.' }
                    if (dotCount == 1 && afterDot.length in 1..2) dotDecimalEvidence++
                    else if (dotCount >= 1 && afterDot.length == 3) commaDecimalEvidence++
                }
            }
        }

        return if (commaDecimalEvidence > dotDecimalEvidence) {
            CsvNumberFormatOption.COMMA_DECIMAL
        } else {
            CsvNumberFormatOption.DOT_DECIMAL
        }
    }

    private fun stripSignAndCurrencyForDetection(raw: String): String {
        var s = raw.trim()
        s = TRAILING_DR_CR_REGEX.replace(s, "").trim()
        ACCOUNTING_PARENS_REGEX.matchEntire(s)?.let { s = it.groupValues[1].trim() }
        s = CURRENCY_TOKEN_REGEX.replace(s, "")
        s = s.replace("\u2212", "-").replace("+", "").replace("-", "")
        return s.replace(" ", "").replace("\u00A0", "").replace("'", "")
    }

    fun parseRegionalAmount(
        raw: String,
        option: CsvNumberFormatOption,
        currency: SupportedCurrency
    ): Long? {
        var s = raw.trim()
        if (s.isEmpty() || isEmptyAmountPlaceholder(s)) return null

        var isNegative = false
        val drCrMatch = TRAILING_DR_CR_REGEX.find(s)
        if (drCrMatch != null) {
            val marker = drCrMatch.groupValues[1].uppercase(Locale.ROOT)
            if (marker == "DR") isNegative = true
            s = s.substring(0, drCrMatch.range.first).trim()
        }

        ACCOUNTING_PARENS_REGEX.matchEntire(s)?.let {
            isNegative = true
            s = it.groupValues[1].trim()
        }

        s = s.replace("\u2212", "-")
        s = CURRENCY_TOKEN_REGEX.replace(s, "").trim()

        if (s.startsWith("-")) {
            isNegative = true
            s = s.substring(1).trim()
        } else if (s.startsWith("+")) {
            s = s.substring(1).trim()
        }

        if (s.endsWith("-")) {
            isNegative = true
            s = s.dropLast(1).trim()
        }

        s = s.replace(" ", "").replace("\u00A0", "").replace("'", "")
        if (s.isEmpty()) return null

        val effectiveOption = if (option == CsvNumberFormatOption.AUTO) {
            detectNumberFormat(listOf(raw))
        } else {
            option
        }

        val decimalSep = if (effectiveOption == CsvNumberFormatOption.COMMA_DECIMAL) ',' else '.'
        val groupSep = if (effectiveOption == CsvNumberFormatOption.COMMA_DECIMAL) '.' else ','

        val decimalCount = s.count { it == decimalSep }
        if (decimalCount > 1) return null

        val decimalIdx = s.indexOf(decimalSep)
        if (decimalIdx >= 0 && s.lastIndexOf(groupSep) > decimalIdx) return null

        val normalized = s.replace(groupSep.toString(), "")
        val parts = normalized.split(decimalSep)
        val majorStr = parts[0]
        val rawMinorStr = if (parts.size == 2) parts[1] else ""

        if (majorStr.isEmpty() && rawMinorStr.isEmpty()) return null
        if (!majorStr.all { it in '0'..'9' }) return null
        if (!rawMinorStr.all { it in '0'..'9' }) return null

        val trimmedMinor = if (rawMinorStr.length > currency.decimalPlaces) {
            val extra = rawMinorStr.substring(currency.decimalPlaces)
            if (extra.any { it != '0' }) return null
            rawMinorStr.substring(0, currency.decimalPlaces)
        } else {
            rawMinorStr
        }

        return try {
            val major = if (majorStr.isEmpty()) 0L else majorStr.toLong()
            val paddedMinor = trimmedMinor.padEnd(currency.decimalPlaces, '0')
            val minor = if (paddedMinor.isEmpty()) 0L else paddedMinor.toLong()
            val unsignedMinor = java.lang.Math.addExact(
                java.lang.Math.multiplyExact(major, currency.minorUnitsPerMajor),
                minor
            )
            if (unsignedMinor == 0L) 0L else if (isNegative) java.lang.Math.negateExact(unsignedMinor) else unsignedMinor
        } catch (_: NumberFormatException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun resolveFlowAndAmount(
        convention: CsvDebitCreditConvention,
        rawAmount: String,
        rawDebit: String,
        rawCredit: String,
        rawFlowType: String,
        numberFormat: CsvNumberFormatOption,
        currency: SupportedCurrency
    ): ResolvedGenericAmountAndFlow {
        val explicitFlow = parseExplicitFlowType(rawFlowType)

        return when (convention) {
            CsvDebitCreditConvention.SEPARATE_DEBIT_CREDIT_COLUMNS -> {
                val debitEmpty = isEmptyAmountPlaceholder(rawDebit)
                val creditEmpty = isEmptyAmountPlaceholder(rawCredit)

                val debitMinor = if (debitEmpty) null else parseRegionalAmount(rawDebit, numberFormat, currency)
                val creditMinor = if (creditEmpty) null else parseRegionalAmount(rawCredit, numberFormat, currency)

                if (!debitEmpty && debitMinor == null) {
                    return ResolvedGenericAmountAndFlow(null, null, "Could not parse Debit amount '$rawDebit'.")
                }
                if (!creditEmpty && creditMinor == null) {
                    return ResolvedGenericAmountAndFlow(null, null, "Could not parse Credit amount '$rawCredit'.")
                }

                val absDebit = debitMinor?.let(::abs) ?: 0L
                val absCredit = creditMinor?.let(::abs) ?: 0L

                when {
                    absDebit > 0L && absCredit > 0L -> ResolvedGenericAmountAndFlow(
                        null,
                        null,
                        "Row has both non-zero Debit ($rawDebit) and Credit ($rawCredit) values."
                    )
                    absDebit > 0L -> ResolvedGenericAmountAndFlow(
                        flowType = when (explicitFlow) {
                            FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT -> explicitFlow
                            else -> FlowType.EXPENSE
                        },
                        positiveAmountMinorUnits = absDebit
                    )
                    absCredit > 0L -> ResolvedGenericAmountAndFlow(
                        flowType = when (explicitFlow) {
                            FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT -> explicitFlow
                            else -> FlowType.INCOME
                        },
                        positiveAmountMinorUnits = absCredit
                    )
                    else -> ResolvedGenericAmountAndFlow(
                        null,
                        null,
                        "Both Debit and Credit amounts are zero or blank."
                    )
                }
            }

            CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME,
            CsvDebitCreditConvention.POSITIVE_EXPENSE_NEGATIVE_INCOME -> {
                val parsed = parseRegionalAmount(rawAmount, numberFormat, currency)
                    ?: return ResolvedGenericAmountAndFlow(
                        explicitFlow,
                        null,
                        "Could not parse amount '${rawAmount.ifBlank { "(blank)" }}'."
                    )
                if (parsed == 0L) {
                    return ResolvedGenericAmountAndFlow(explicitFlow, null, "Amount must be non-zero.")
                }
                val absAmount = abs(parsed)
                val inferredBySign = if (convention == CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME) {
                    if (parsed < 0L) FlowType.EXPENSE else FlowType.INCOME
                } else {
                    if (parsed > 0L) FlowType.EXPENSE else FlowType.INCOME
                }
                val finalFlow = when (explicitFlow) {
                    FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT -> explicitFlow
                    else -> inferredBySign
                }
                ResolvedGenericAmountAndFlow(flowType = finalFlow, positiveAmountMinorUnits = absAmount)
            }

            CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN -> {
                if (explicitFlow == null) {
                    return ResolvedGenericAmountAndFlow(
                        null,
                        null,
                        "Unrecognized or missing transaction type '${rawFlowType.ifBlank { "(blank)" }}'."
                    )
                }
                val parsed = when {
                    !isEmptyAmountPlaceholder(rawAmount) -> parseRegionalAmount(rawAmount, numberFormat, currency)
                    !isEmptyAmountPlaceholder(rawDebit) -> parseRegionalAmount(rawDebit, numberFormat, currency)
                    !isEmptyAmountPlaceholder(rawCredit) -> parseRegionalAmount(rawCredit, numberFormat, currency)
                    else -> null
                }
                if (parsed == null || parsed == 0L) {
                    return ResolvedGenericAmountAndFlow(explicitFlow, null, "Amount is missing, zero, or invalid.")
                }
                ResolvedGenericAmountAndFlow(flowType = explicitFlow, positiveAmountMinorUnits = abs(parsed))
            }
        }
    }

    fun parseExplicitFlowType(raw: String): FlowType? = CsvDictionaries.parseExplicitFlowType(raw)
}
