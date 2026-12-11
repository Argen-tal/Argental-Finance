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
import java.time.temporal.ChronoField
import java.util.Locale

enum class SecondaryColumnRole(val displayName: String) {
    VALUE_DATE("Value Date"),
    RUNNING_BALANCE("Running Balance"),
    CHANNEL("Channel")
}

enum class HeaderDetectionConfidence {
    HIGH,
    AMBIGUOUS_MULTIPLE_TABLES,
    LOW_UNCERTAIN
}

data class HeaderCandidateInfo(
    val recordIndex: Int,
    val rowNumber: Int,
    val headers: List<String>,
    val score: Int,
    val mappedFields: Map<CsvTargetField, Int>,
    val secondaryColumns: Map<SecondaryColumnRole, Int>,
    val previewSummary: String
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
    val extraFacts: List<Pair<String, String>> = emptyList()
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

enum class MeaningReviewHint {
    NONE,
    POSSIBLE_INTERNAL_TRANSFER,
    POSSIBLE_DEBT_REPAYMENT
}

data class RowMeaningAnalysis(
    val hint: MeaningReviewHint,
    val warningMessage: String? = null
)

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
    val errorMessage: String? = null,
    val warningMessage: String? = null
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

    private val EMPTY_PLACEHOLDERS = setOf(
        "-", "--", "---", "—", "n/a", "na", "nil", "none", "null", "."
    )

    private val PRIMARY_DATE_SYNONYMS = listOf(
        "date", "transaction date", "tx date", "trans date", "txn date", "tran date",
        "posting date", "posted date", "post date", "occurred date", "settled date",
        "settlement date", "booking date", "entry date", "effective date",
        "timestamp", "date time", "datetime"
    )

    private val SECONDARY_DATE_SYNONYMS = listOf(
        "value date", "val date", "clearing date"
    )

    private val SYNONYMS: Map<CsvTargetField, List<String>> = mapOf(
        CsvTargetField.DATE to (PRIMARY_DATE_SYNONYMS + SECONDARY_DATE_SYNONYMS),
        CsvTargetField.AMOUNT to listOf(
            "amount", "amt", "transaction amount", "tx amount", "trans amount",
            "txn amount", "tran amount", "net amount", "total", "total amount",
            "amount minor units", "value", "sum"
        ),
        CsvTargetField.DEBIT to listOf(
            "debit", "debits", "debit amount", "debit amt", "debit value",
            "withdrawal", "withdrawals", "withdrawal amount", "money out",
            "outflow", "paid out", "dr", "dr amount", "charge", "charges", "expense"
        ),
        CsvTargetField.CREDIT to listOf(
            "credit", "credits", "credit amount", "credit amt", "credit value",
            "deposit", "deposits", "deposit amount", "money in", "inflow",
            "paid in", "cr", "cr amount", "income", "lodgement", "lodgements"
        ),
        CsvTargetField.FLOW_TYPE to listOf(
            "type", "transaction type", "trans type", "tx type", "txn type",
            "flow type", "dr cr", "cr dr", "debit credit", "direction",
            "polarity", "kind", "entry type"
        ),
        CsvTargetField.DESCRIPTION to listOf(
            "description", "desc", "narration", "narrative", "memo", "note", "notes",
            "details", "transaction details", "trans details", "tx details",
            "particulars", "remarks", "payee", "merchant", "summary", "label",
            "beneficiary", "counterparty"
        ),
        CsvTargetField.SOURCE_ACCOUNT to listOf(
            "account", "account name", "account number", "account no", "acct",
            "acct no", "acct name", "from account", "source account", "wallet",
            "card", "bank account"
        ),
        CsvTargetField.DESTINATION_ACCOUNT to listOf(
            "destination account", "to account", "target account", "dest account",
            "counterparty account", "recipient account", "beneficiary account"
        ),
        CsvTargetField.CATEGORY to listOf(
            "category", "category name", "main category", "expense category", "group"
        ),
        CsvTargetField.SUBCATEGORY to listOf(
            "subcategory", "sub category", "subcategory name"
        ),
        CsvTargetField.BANK_REFERENCE to listOf(
            "transaction reference", "trans reference", "tx reference", "txn reference",
            "bank reference", "reference", "ref", "reference number", "reference no",
            "ref no", "ref number", "transaction ref", "trans ref", "txn ref",
            "session id", "tx id", "transaction id", "txid", "tran id", "txn id",
            "check no", "check number", "cheque no", "stan", "rrn", "fitid",
            "external id", "utr", "doc no", "document no", "receipt no"
        ),
        CsvTargetField.CURRENCY to listOf(
            "currency", "ccy", "curr", "currency code"
        )
    )

    private val SECONDARY_SYNONYMS: Map<SecondaryColumnRole, List<String>> = mapOf(
        SecondaryColumnRole.VALUE_DATE to listOf("value date", "val date", "clearing date"),
        SecondaryColumnRole.RUNNING_BALANCE to listOf(
            "balance after", "running balance", "balance", "closing balance",
            "ledger balance", "available balance", "avail balance", "acct balance",
            "account balance", "book balance", "bal", "current balance"
        ),
        SecondaryColumnRole.CHANNEL to listOf(
            "channel", "payment channel", "transaction channel", "tx channel",
            "trans channel", "medium", "method", "payment method",
            "originating channel", "terminal", "mode"
        )
    )

    private val SUMMARY_ROW_PREFIXES = listOf(
        "total", "totals", "sub total", "subtotal", "grand total", "summary",
        "opening balance", "closing balance", "available balance", "ledger balance",
        "balance b f", "balance c f", "brought forward", "carried forward",
        "total debit", "total debits", "total credit", "total credits",
        "total transaction", "total transactions", "end of statement",
        "statement summary", "disclaimer", "generated on", "page "
    )

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{Nd}]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val PAREN_CURRENCY_REGEX = Regex(
        """[\(\[]\s*(?:NGN|USD|GBP|EUR|GHS|KES|ZAR|XOF|JPY|KWD|KSH|CFA|KD|[₦$£€₵¥])+\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_SYMBOL_REGEX = Regex("""[₦$£€₵¥]""")
    private val TRAILING_CURRENCY_CODE_REGEX = Regex(
        """\s+\b(?:NGN|USD|GBP|EUR|GHS|KES|ZAR|XOF|JPY|KWD|KSH|CFA)\b$""",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_TIME_REGEX = Regex(
        """(?:[T\s]+\d{1,2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:\s*(?:AM|PM))?(?:\s*(?:Z|[+-]\d{2}:?\d{2}))?)$""",
        RegexOption.IGNORE_CASE
    )
    private val OPENING_OR_CARRIED_BALANCE_PREFIXES = listOf(
        "opening balance", "closing balance", "balance b f", "balance c f",
        "brought forward", "carried forward", "balance brought forward",
        "balance carried forward", "open balance", "close balance"
    )
    private val SEP_DIRECTIVE_REGEX = Regex("""^[ ]*sep=(,|;|\t|\\t|\|)[ \r]*$""", RegexOption.IGNORE_CASE)
    private val SLASH_OR_DASH_DATE_REGEX = Regex("""^(\d{1,2})([/-])(\d{1,2})\2(\d{2}|\d{4})$""")
    private val ISO_DATE_PREFIX_REGEX = Regex("""^\d{4}-\d{1,2}-\d{1,2}$""")
    private val COMPACT_YMD_REGEX = Regex("""^\d{8}$""")
    private val YMD_SLASH_REGEX = Regex("""^\d{4}/\d{1,2}/\d{1,2}$""")
    private val DMY_DOT_REGEX = Regex("""^\d{1,2}\.\d{1,2}\.(\d{2}|\d{4})$""")
    private val TRAILING_DR_CR_REGEX = Regex("""\s+(DR|CR)\s*$""", RegexOption.IGNORE_CASE)
    private val ACCOUNTING_PARENS_REGEX = Regex("""^\((.+)\)$""")
    private val CURRENCY_TOKEN_REGEX = Regex(
        """(?:NGN|USD|GBP|EUR|GHS|KES|ZAR|XOF|JPY|KWD|KSH|CFA|KD|[₦$£€₵¥])""",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_ALPHA_REGEX = Regex("""^[A-Za-z]{3}$""")

    private fun strictFormatter(pattern: String): DateTimeFormatter {
        return DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT)
    }

    private fun twoDigitYearFormatter(patternPrefix: String): DateTimeFormatter {
        return DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(patternPrefix)
            .appendValueReduced(ChronoField.YEAR, 2, 2, 1970)
            .toFormatter(Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT)
    }

    private val ISO_FORMATTER: DateTimeFormatter = strictFormatter("uuuu-M-d")
    private val COMPACT_YMD_FORMATTER: DateTimeFormatter = strictFormatter("uuuuMMdd")
    private val DMY_SLASH_FORMATTER: DateTimeFormatter = strictFormatter("d/M/uuuu")
    private val DMY_SLASH_2Y_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("d/M/")
    private val MDY_SLASH_FORMATTER: DateTimeFormatter = strictFormatter("M/d/uuuu")
    private val MDY_SLASH_2Y_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("M/d/")
    private val DMY_DASH_FORMATTER: DateTimeFormatter = strictFormatter("d-M-uuuu")
    private val DMY_DASH_2Y_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("d-M-")
    private val MDY_DASH_FORMATTER: DateTimeFormatter = strictFormatter("M-d-uuuu")
    private val MDY_DASH_2Y_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("M-d-")
    private val DMY_DOT_FORMATTER: DateTimeFormatter = strictFormatter("d.M.uuuu")
    private val DMY_DOT_2Y_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("d.M.")
    private val YMD_SLASH_FORMATTER: DateTimeFormatter = strictFormatter("uuuu/M/d")
    private val DD_MMM_YYYY_SPACE_FORMATTER: DateTimeFormatter = strictFormatter("d MMM uuuu")
    private val DD_MMM_YY_SPACE_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("d MMM ")
    private val DD_MMMM_YYYY_SPACE_FORMATTER: DateTimeFormatter = strictFormatter("d MMMM uuuu")
    private val DD_MMM_YYYY_DASH_FORMATTER: DateTimeFormatter = strictFormatter("d-MMM-uuuu")
    private val DD_MMM_YY_DASH_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("d-MMM-")
    private val DD_MMMM_YYYY_DASH_FORMATTER: DateTimeFormatter = strictFormatter("d-MMMM-uuuu")
    private val MMM_DD_YYYY_COMMA_FORMATTER: DateTimeFormatter = strictFormatter("MMM d, uuuu")
    private val MMM_DD_YY_COMMA_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("MMM d, ")
    private val MMMM_DD_YYYY_COMMA_FORMATTER: DateTimeFormatter = strictFormatter("MMMM d, uuuu")
    private val MMM_DD_YYYY_SPACE_FORMATTER: DateTimeFormatter = strictFormatter("MMM d uuuu")
    private val MMM_DD_YY_SPACE_FORMATTER: DateTimeFormatter = twoDigitYearFormatter("MMM d ")
    private val MMMM_DD_YYYY_SPACE_FORMATTER: DateTimeFormatter = strictFormatter("MMMM d uuuu")

    private val CHANNEL_SAMPLE_TOKENS = setOf(
        "mobile", "pos", "web", "ussd", "atm", "nip", "transfer", "wallet",
        "card", "online", "branch", "app", "qr", "ach", "wire", "eft",
        "e channel", "echannel", "mobile app", "internet banking", "bank app",
        "web pay", "webpay", "pos terminal", "atm withdrawal", "cash", "cheque", "check"
    )

    private val COUNTERPARTY_DIRECTION_REGEX = Regex(
        """^(?:.*?)(?:\b(?:transfer|trf|xfer)\s+(?:to|from)|(?:paid|sent|received)\s+(?:to|from))\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val SELF_TRANSFER_GUARD_TOKENS = setOf(
        "self", "own", "internal", "owealth", "autosave", "piggyvest", "savings",
        "wallet", "vault", "stash", "pocket", "between"
    )
    private val OWNER_NOISE_TOKENS = setOf(
        "mr", "mrs", "miss", "ms", "dr", "engr", "chief", "alhaji",
        "ltd", "limited", "plc", "bank", "ngn", "usd", "account", "acct"
    )

    fun normalizeHeader(header: String): String {
        var cleaned = header
            .removePrefix("\uFEFF")
            .trim()
            .lowercase(Locale.ROOT)
        cleaned = PAREN_CURRENCY_REGEX.replace(cleaned, " ")
        cleaned = CURRENCY_SYMBOL_REGEX.replace(cleaned, " ")
        cleaned = NON_ALNUM_REGEX.replace(cleaned, " ")
        cleaned = MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
        if (cleaned.contains(' ')) {
            cleaned = TRAILING_CURRENCY_CODE_REGEX.replace(cleaned, "").trim()
        }
        return cleaned
    }

    fun normalizeDescription(raw: String): String {
        val replaced = NON_ALNUM_REGEX.replace(raw.trim().lowercase(Locale.ROOT), " ")
        return MULTI_SPACE_REGEX.replace(replaced, " ").trim()
    }

    fun isEmptyAmountPlaceholder(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return true
        return trimmed.lowercase(Locale.ROOT) in EMPTY_PLACEHOLDERS
    }

    fun computeHeaderFingerprint(headers: List<String>): String {
        val canonical = headers.joinToString(separator = "\u001F") { normalizeHeader(it) }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte ->
            "%02x".format(byte.toInt() and 0xFF)
        }
    }

    fun serializeColumnMappings(mappings: Map<CsvTargetField, Int>): String {
        if (mappings.isEmpty()) return ""
        val entries = mappings.entries
            .sortedBy { it.key.ordinal }
            .map { "${it.key.name}=${it.value}" }
        return CsvRfc4180Writer.encodeRow(entries)
    }

    fun deserializeColumnMappings(serialized: String): Map<CsvTargetField, Int> {
        if (serialized.isBlank()) return emptyMap()
        val parts = CsvRfc4180Parser.parseSingleRecord(serialized).orEmpty()
        val result = linkedMapOf<CsvTargetField, Int>()
        for (part in parts) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val fieldName = part.substring(0, eq).trim()
            val colIndex = part.substring(eq + 1).trim().toIntOrNull() ?: continue
            val field = enumValues<CsvTargetField>().firstOrNull { it.name == fieldName } ?: continue
            if (colIndex >= 0) {
                result[field] = colIndex
            }
        }
        return result
    }

    fun serializeConfidenceScores(scores: Map<CsvTargetField, Int>): String {
        if (scores.isEmpty()) return ""
        val entries = scores.entries
            .sortedBy { it.key.ordinal }
            .map { "${it.key.name}=${it.value.coerceIn(0, 100)}" }
        return CsvRfc4180Writer.encodeRow(entries)
    }

    fun deserializeConfidenceScores(serialized: String): Map<CsvTargetField, Int> {
        if (serialized.isBlank()) return emptyMap()
        val parts = CsvRfc4180Parser.parseSingleRecord(serialized).orEmpty()
        val result = linkedMapOf<CsvTargetField, Int>()
        for (part in parts) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val fieldName = part.substring(0, eq).trim()
            val score = part.substring(eq + 1).trim().toIntOrNull() ?: continue
            val field = enumValues<CsvTargetField>().firstOrNull { it.name == fieldName } ?: continue
            result[field] = score.coerceIn(0, 100)
        }
        return result
    }

    fun detectSepDirectiveDelimiter(rawCsvText: String): Char? {
        val normalizedText = rawCsvText.removePrefix("\uFEFF")
        val firstNonBlankLine = normalizedText.lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?: return null
        val match = SEP_DIRECTIVE_REGEX.matchEntire(firstNonBlankLine.trimStart(' ')) ?: return null
        return when (match.groupValues[1].lowercase(Locale.ROOT)) {
            "," -> ','
            ";" -> ';'
            "\t", "\\t" -> '\t'
            "|" -> '|'
            else -> null
        }
    }

    private fun isSepDirectiveRecord(rec: CsvParsedRecord): Boolean {
        if (rec.fields.size != 1) return false
        val raw = rec.fields.first().removePrefix("\uFEFF")
        return SEP_DIRECTIVE_REGEX.matches(raw.trimStart(' '))
    }

    fun detectDelimiter(rawCsvText: String): Char {
        detectSepDirectiveDelimiter(rawCsvText)?.let { return it }
        var bestDelimiter = ','
        var bestScore = -1

        for (candidate in CANDIDATE_DELIMITERS) {
            val rawDoc = (CsvRfc4180Parser.parseAllRecords(
                rawInput = rawCsvText,
                delimiter = candidate,
                maxRecords = 80
            ) as? CsvRawParseResult.Success)?.document ?: continue

            val nonBlankRecords = rawDoc.records.filter { rec -> rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec) }
            if (nonBlankRecords.isEmpty()) continue

            val multiColCounts = nonBlankRecords
                .map { it.fields.size }
                .filter { it >= 2 }
                .groupingBy { it }
                .eachCount()

            if (multiColCounts.isEmpty()) continue

            val modalEntry = multiColCounts.entries.maxWithOrNull(
                compareBy<Map.Entry<Int, Int>> { it.value * if (it.key >= 3) 2 else 1 }
                    .thenBy { it.key }
            ) ?: continue

            val modalWidth = modalEntry.key
            val modalCount = modalEntry.value

            var longestRun = 0
            var currentRun = 0
            for (rec in nonBlankRecords) {
                if (rec.fields.size == modalWidth) {
                    currentRun++
                    if (currentRun > longestRun) longestRun = currentRun
                } else {
                    currentRun = 0
                }
            }

            val topHeaderScore = nonBlankRecords.indices
                .take(40)
                .filter { idx -> nonBlankRecords[idx].fields.size >= 2 }
                .maxOfOrNull { idx ->
                    val rec = nonBlankRecords[idx]
                    val nextRows = nonBlankRecords.drop(idx + 1).take(10).map { it.fields }
                    val auto = autoDetectMappings(rec.fields, nextRows)
                    (auto.columnMappings.size * 15) + (auto.secondaryColumns.size * 8)
                } ?: 0

            val score = (modalCount * 12) +
                (longestRun * 15) +
                (if (modalWidth >= 3) 45 else 0) +
                topHeaderScore

            if (score > bestScore) {
                bestScore = score
                bestDelimiter = candidate
            }
        }

        return bestDelimiter
    }

    fun inspectCsv(
        rawCsvText: String,
        delimiterOption: CsvDelimiterOption,
        headerRowIndexOverride: Int? = null,
        expectedHeaders: List<String>? = null
    ): GenericCsvInspectionResult {
        val resolvedDelimiter = delimiterOption.delimiterChar ?: detectDelimiter(rawCsvText)
        val rawDoc = when (val res = CsvRfc4180Parser.parseAllRecords(rawCsvText, delimiter = resolvedDelimiter)) {
            is CsvRawParseResult.Success -> res.document
            is CsvRawParseResult.Failure -> return GenericCsvInspectionResult.Failure(res.message)
        }

        val allRecords = rawDoc.records
        val nonBlankRows = allRecords.withIndex().filter { (_, rec) ->
            rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec)
        }
        if (nonBlankRows.isEmpty()) {
            return GenericCsvInspectionResult.Failure("CSV file does not contain any non-empty rows.")
        }

        val headerAnalysis = analyzeHeaderCandidates(allRecords)

        val allRowCandidates = nonBlankRows.take(30).map { (idx, rec) ->
            headerAnalysis.candidatesByIndex[idx] ?: buildManualCandidateInfo(idx, rec)
        }

        val selectedIdx: Int = when {
            headerRowIndexOverride != null && headerRowIndexOverride in allRecords.indices ->
                headerRowIndexOverride
            !expectedHeaders.isNullOrEmpty() -> {
                val targetNorm = expectedHeaders.map { normalizeHeader(it) }
                allRecords.indexOfFirst { rec ->
                    rec.fields.map { normalizeHeader(it) } == targetNorm
                }.takeIf { it >= 0 }
                    ?: headerAnalysis.bestCandidate?.recordIndex
                    ?: nonBlankRows.first().index
            }
            headerAnalysis.bestCandidate != null ->
                headerAnalysis.bestCandidate.recordIndex
            else ->
                nonBlankRows.first().index
        }

        val headerRecord = allRecords[selectedIdx]
        val cleanHeaders = headerRecord.fields.map { it.trim() }
        if (cleanHeaders.all { it.isBlank() }) {
            return GenericCsvInspectionResult.Failure("Selected CSV header row cannot be blank.")
        }

        val fingerprint = computeHeaderFingerprint(cleanHeaders)
        val leadingRecords = allRecords.take(selectedIdx)
        val afterHeaderRecords = allRecords.drop(selectedIdx + 1)

        val preliminaryBodySamples = afterHeaderRecords
            .asSequence()
            .filter { rec -> rec.fields.any { it.isNotBlank() } }
            .take(25)
            .map { it.fields }
            .toList()

        val autoDetection = autoDetectMappings(
            headers = cleanHeaders,
            sampleRows = preliminaryBodySamples
        )

        val partitionedBody = partitionTransactionBodyAndFooter(
            recordsAfterHeader = afterHeaderRecords,
            headerCount = cleanHeaders.size,
            columnMappings = autoDetection.columnMappings
        )

        val sampleBodyRows = partitionedBody.transactionRecords.take(25).map { it.fields }
        val refinedDetection = autoDetectMappings(
            headers = cleanHeaders,
            sampleRows = sampleBodyRows
        )

        val dateSamples = refinedDetection.columnMappings[CsvTargetField.DATE]?.let { dateCol ->
            partitionedBody.transactionRecords.mapNotNull { it.fields.getOrNull(dateCol)?.trim() }
        }.orEmpty()
        val dateDetection = detectDateFormat(dateSamples)

        val numberSamples = partitionedBody.transactionRecords.flatMap { rec ->
            listOfNotNull(
                refinedDetection.columnMappings[CsvTargetField.AMOUNT]?.let { rec.fields.getOrNull(it) },
                refinedDetection.columnMappings[CsvTargetField.DEBIT]?.let { rec.fields.getOrNull(it) },
                refinedDetection.columnMappings[CsvTargetField.CREDIT]?.let { rec.fields.getOrNull(it) }
            ).filter { !isEmptyAmountPlaceholder(it) }
        }
        val detectedNumberFormat = detectNumberFormat(numberSamples)

        val statementMetadata = extractStatementMetadata(
            leadingRecords = leadingRecords,
            trailingSummaryRecords = partitionedBody.trailingSummaryRecords
        )

        val requiresHeaderConfirmation: Boolean
        val confidence: HeaderDetectionConfidence
        val confirmationReason: String?

        if (headerRowIndexOverride != null) {
            confidence = HeaderDetectionConfidence.HIGH
            requiresHeaderConfirmation = false
            confirmationReason = null
        } else {
            val strongCandidates = headerAnalysis.strongCandidates
            val bestEval = headerAnalysis.evaluationsByIndex[selectedIdx]
            when {
                strongCandidates.size > 1 -> {
                    confidence = HeaderDetectionConfidence.AMBIGUOUS_MULTIPLE_TABLES
                    requiresHeaderConfirmation = true
                    confirmationReason =
                        "Multiple candidate table headers were detected (${strongCandidates.joinToString { "Row ${it.rowNumber}" }}). Please confirm the transaction header row."
                }
                bestEval == null || !bestEval.isReliable -> {
                    confidence = HeaderDetectionConfidence.LOW_UNCERTAIN
                    requiresHeaderConfirmation = true
                    confirmationReason =
                        "Could not automatically confirm a reliable transaction header row with Date and Amount/Debit/Credit columns. Please select the correct header row."
                }
                else -> {
                    confidence = HeaderDetectionConfidence.HIGH
                    requiresHeaderConfirmation = false
                    confirmationReason = null
                }
            }
        }

        val candidateList = if (headerAnalysis.strongCandidates.isNotEmpty()) {
            headerAnalysis.strongCandidates
        } else {
            allRowCandidates
        }

        return GenericCsvInspectionResult.Success(
            GenericCsvInspectionSuccess(
                headers = cleanHeaders,
                headerFingerprint = fingerprint,
                resolvedDelimiter = resolvedDelimiter,
                selectedHeaderRecordIndex = selectedIdx,
                selectedHeaderRowNumber = headerRecord.rowNumber,
                headerDetectionConfidence = confidence,
                requiresHeaderConfirmation = requiresHeaderConfirmation,
                headerConfirmationReason = confirmationReason,
                candidateHeaders = candidateList,
                allNonBlankRowCandidates = allRowCandidates,
                statementMetadata = statementMetadata,
                skippedLeadingRowCount = leadingRecords.count { rec -> rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec) },
                skippedTrailingSummaryRowCount = partitionedBody.trailingSummaryRecords.size,
                dataRowCount = partitionedBody.transactionRecords.size,
                sampleBodyRows = sampleBodyRows,
                autoDetection = refinedDetection,
                dateDetection = dateDetection,
                detectedNumberFormat = detectedNumberFormat
            )
        )
    }

    fun parseWithMappings(
        rawCsvText: String,
        delimiterOption: CsvDelimiterOption,
        columnMappings: Map<CsvTargetField, Int>,
        headerRowIndexOverride: Int? = null,
        expectedHeaders: List<String>? = null
    ): GenericCsvParseResult {
        val resolvedDelimiter = delimiterOption.delimiterChar ?: detectDelimiter(rawCsvText)
        val rawDoc = when (val res = CsvRfc4180Parser.parseAllRecords(rawCsvText, delimiter = resolvedDelimiter)) {
            is CsvRawParseResult.Success -> res.document
            is CsvRawParseResult.Failure -> return GenericCsvParseResult.Failure(res.message)
        }

        val allRecords = rawDoc.records
        val nonBlank = allRecords.withIndex().filter { (_, r) -> r.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(r) }
        if (nonBlank.isEmpty()) {
            return GenericCsvParseResult.Failure("CSV file does not contain any records.")
        }

        val resolvedIdx = when {
            headerRowIndexOverride != null && headerRowIndexOverride in allRecords.indices ->
                headerRowIndexOverride
            !expectedHeaders.isNullOrEmpty() -> {
                val targetNorm = expectedHeaders.map { normalizeHeader(it) }
                allRecords.indexOfFirst { rec ->
                    rec.fields.map { normalizeHeader(it) } == targetNorm
                }.takeIf { it >= 0 }
                    ?: analyzeHeaderCandidates(allRecords).bestCandidate?.recordIndex
                    ?: nonBlank.first().index
            }
            else ->
                analyzeHeaderCandidates(allRecords).bestCandidate?.recordIndex
                    ?: nonBlank.first().index
        }

        val headerRecord = allRecords[resolvedIdx]
        val cleanHeaders = headerRecord.fields.map { it.trim() }
        if (cleanHeaders.all { it.isBlank() }) {
            return GenericCsvParseResult.Failure("CSV header row cannot be blank.")
        }

        val leadingRecords = allRecords.take(resolvedIdx)
        val afterHeader = allRecords.drop(resolvedIdx + 1)
        val partitioned = partitionTransactionBodyAndFooter(
            recordsAfterHeader = afterHeader,
            headerCount = cleanHeaders.size,
            columnMappings = columnMappings
        )

        if (partitioned.transactionRecords.isEmpty()) {
            return GenericCsvParseResult.Failure("CSV file contains headers (Row ${headerRecord.rowNumber}) but no transaction rows.")
        }

        val autoSec = autoDetectMappings(
            headers = cleanHeaders,
            sampleRows = partitioned.transactionRecords.take(20).map { it.fields }
        ).secondaryColumns.filterValues { colIdx -> colIdx !in columnMappings.values }

        val statementMetadata = extractStatementMetadata(
            leadingRecords = leadingRecords,
            trailingSummaryRecords = partitioned.trailingSummaryRecords
        )
        val fingerprint = computeHeaderFingerprint(cleanHeaders)

        fun cell(fields: List<String>, target: CsvTargetField): String {
            val colIdx = columnMappings[target] ?: return ""
            return fields.getOrNull(colIdx)?.trim().orEmpty()
        }

        fun secCell(fields: List<String>, role: SecondaryColumnRole): String {
            val colIdx = autoSec[role] ?: return ""
            return fields.getOrNull(colIdx)?.trim().orEmpty()
        }

        val rows = partitioned.transactionRecords.mapIndexed { idx, rec ->
            val fields = rec.fields
            GenericCsvParsedRow(
                dataRowIndex = idx + 1,
                rawCsvRow = rec.rawRowText,
                columnCountMismatch = fields.size != cleanHeaders.size,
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
            headers = cleanHeaders,
            headerFingerprint = fingerprint,
            resolvedDelimiter = resolvedDelimiter,
            rows = rows,
            resolvedHeaderRecordIndex = resolvedIdx,
            resolvedHeaderRowNumber = headerRecord.rowNumber,
            secondaryColumns = autoSec,
            statementMetadata = statementMetadata,
            skippedLeadingRowCount = leadingRecords.count { rec -> rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec) },
            skippedTrailingSummaryRowCount = partitioned.trailingSummaryRecords.size
        )
    }

    fun autoDetectMappings(
        headers: List<String>,
        sampleRows: List<List<String>>
    ): ColumnAutoDetectionResult {
        val normalizedHeaders = headers.map { normalizeHeader(it) }
        val candidates = mutableListOf<Triple<CsvTargetField, Int, Int>>()

        for (target in CsvTargetField.entries) {
            val fieldSynonyms = SYNONYMS[target].orEmpty()
            normalizedHeaders.forEachIndexed { colIdx, normHeader ->
                if (normHeader.isEmpty()) return@forEachIndexed
                var score = scorePrimaryField(target, normHeader, fieldSynonyms)
                if (score <= 0) return@forEachIndexed

                val rawSamples = sampleRows
                    .take(20)
                    .mapNotNull { it.getOrNull(colIdx)?.trim()?.takeIf { v -> v.isNotEmpty() } }

                if (target == CsvTargetField.SOURCE_ACCOUNT &&
                    isLikelyChannelColumn(headers.getOrNull(colIdx).orEmpty(), rawSamples)
                ) {
                    return@forEachIndexed
                }

                score += sampleDataAdjustment(target, rawSamples)
                val bounded = score.coerceIn(0, 99)
                if (bounded >= 45) {
                    candidates += Triple(target, colIdx, bounded)
                }
            }
        }

        val sortedCandidates = candidates.sortedByDescending { it.third }
        val assignedMappings = linkedMapOf<CsvTargetField, Int>()
        val assignedScores = linkedMapOf<CsvTargetField, Int>()
        val usedColumns = hashSetOf<Int>()

        for ((field, colIdx, score) in sortedCandidates) {
            if (assignedMappings.containsKey(field) || usedColumns.contains(colIdx)) continue
            assignedMappings[field] = colIdx
            assignedScores[field] = score
            usedColumns += colIdx
        }

        val secondaryCandidates = mutableListOf<Triple<SecondaryColumnRole, Int, Int>>()
        for (role in SecondaryColumnRole.entries) {
            val roleSynonyms = SECONDARY_SYNONYMS[role].orEmpty()
            normalizedHeaders.forEachIndexed { colIdx, normHeader ->
                if (colIdx in usedColumns || normHeader.isEmpty()) return@forEachIndexed
                val baseScore = scoreHeaderAgainstSynonyms(normHeader, roleSynonyms)
                if (baseScore >= 60) {
                    secondaryCandidates += Triple(role, colIdx, baseScore)
                }
            }
        }

        val assignedSecondary = linkedMapOf<SecondaryColumnRole, Int>()
        val usedSecondaryCols = hashSetOf<Int>()
        for ((role, colIdx, _) in secondaryCandidates.sortedByDescending { it.third }) {
            if (assignedSecondary.containsKey(role) || colIdx in usedColumns || colIdx in usedSecondaryCols) continue
            assignedSecondary[role] = colIdx
            usedSecondaryCols += colIdx
        }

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
                val looksLikeDirection = flowSamples.any { parseExplicitFlowType(it) != null }
                if (looksLikeDirection) {
                    CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN
                } else {
                    CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME
                }
            }
            else -> CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME
        }

        return ColumnAutoDetectionResult(
            columnMappings = assignedMappings,
            confidenceScores = assignedScores,
            suggestedConvention = convention,
            secondaryColumns = assignedSecondary
        )
    }

    fun detectSecondaryColumns(
        headers: List<String>,
        excludedColumns: Set<Int>
    ): Map<SecondaryColumnRole, Int> {
        val normalizedHeaders = headers.map { normalizeHeader(it) }
        val candidates = mutableListOf<Triple<SecondaryColumnRole, Int, Int>>()
        for (role in SecondaryColumnRole.entries) {
            val syns = SECONDARY_SYNONYMS[role].orEmpty()
            normalizedHeaders.forEachIndexed { colIdx, norm ->
                if (colIdx in excludedColumns || norm.isEmpty()) return@forEachIndexed
                val score = scoreHeaderAgainstSynonyms(norm, syns)
                if (score >= 60) {
                    candidates += Triple(role, colIdx, score)
                }
            }
        }
        val result = linkedMapOf<SecondaryColumnRole, Int>()
        val used = excludedColumns.toMutableSet()
        for ((role, colIdx, _) in candidates.sortedByDescending { it.third }) {
            if (!result.containsKey(role) && used.add(colIdx)) {
                result[role] = colIdx
            }
        }
        return result
    }

    fun extractChannelFromRawRow(
        rawCsvRow: String,
        delimiter: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>
    ): String {
        val channelCol = secondaryColumns[SecondaryColumnRole.CHANNEL] ?: return ""
        val fields = CsvRfc4180Parser.parseSingleRecord(rawCsvRow, delimiter).orEmpty()
        return fields.getOrNull(channelCol)?.trim().orEmpty()
    }

    fun extractSecondaryDisplaySummary(
        rawCsvRow: String,
        delimiter: Char,
        secondaryColumns: Map<SecondaryColumnRole, Int>
    ): String? {
        if (secondaryColumns.isEmpty()) return null
        val fields = CsvRfc4180Parser.parseSingleRecord(rawCsvRow, delimiter) ?: return null
        val parts = mutableListOf<String>()
        secondaryColumns[SecondaryColumnRole.CHANNEL]?.let { idx ->
            val v = fields.getOrNull(idx)?.trim().orEmpty()
            if (v.isNotEmpty() && !isEmptyAmountPlaceholder(v)) {
                parts += "Channel: $v"
            }
        }
        secondaryColumns[SecondaryColumnRole.VALUE_DATE]?.let { idx ->
            val v = fields.getOrNull(idx)?.trim().orEmpty()
            if (v.isNotEmpty() && !isEmptyAmountPlaceholder(v)) {
                parts += "Value Date: $v"
            }
        }
        secondaryColumns[SecondaryColumnRole.RUNNING_BALANCE]?.let { idx ->
            val v = fields.getOrNull(idx)?.trim().orEmpty()
            if (v.isNotEmpty() && !isEmptyAmountPlaceholder(v)) {
                parts += "Bal After: $v"
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }

    fun looksLikeChannelValues(samples: List<String>): Boolean {
        val nonEmpty = samples
            .map { normalizeHeader(it) }
            .filter { it.isNotEmpty() && !isEmptyAmountPlaceholder(it) }
        if (nonEmpty.size < 2) return false
        val distinctCount = nonEmpty.toSet().size
        val matchesChannel = nonEmpty.count { it in CHANNEL_SAMPLE_TOKENS }
        return matchesChannel.toFloat() / nonEmpty.size.toFloat() >= 0.7f && distinctCount <= 6
    }

    fun isLikelyChannelColumn(
        header: String,
        sampleValues: List<String>
    ): Boolean {
        val norm = normalizeHeader(header)
        if (SECONDARY_SYNONYMS[SecondaryColumnRole.CHANNEL].orEmpty().any { it == norm }) {
            return true
        }
        if (norm.contains("channel") || norm == "medium" || norm == "method" || norm == "mode") {
            return true
        }
        return looksLikeChannelValues(sampleValues)
    }

    fun analyzeMeaningHint(
        description: String,
        channel: String,
        flowType: FlowType?,
        accountOwnerName: String? = null,
        activeAccountNames: List<String> = emptyList()
    ): RowMeaningAnalysis {
        if (flowType != FlowType.EXPENSE && flowType != FlowType.INCOME) {
            return RowMeaningAnalysis(MeaningReviewHint.NONE)
        }
        val normDesc = normalizeDescription(description)
        val normChan = normalizeDescription(channel)
        val combined = "$normDesc $normChan".trim()
        if (combined.isEmpty()) {
            return RowMeaningAnalysis(MeaningReviewHint.NONE)
        }

        val debtCues = listOf(
            "loan repayment", "loan payment", "debt repayment", "debt payment",
            "principal repayment", "credit card payment", "card repayment",
            "mortgage payment", "mortgage repayment", "installment payment",
            "emi payment", "overdraft repayment", "loan settlement"
        )
        if (debtCues.any { normDesc.contains(it) || combined.contains(it) }) {
            return RowMeaningAnalysis(
                hint = MeaningReviewHint.POSSIBLE_DEBT_REPAYMENT,
                warningMessage = "Description suggests a loan/debt repayment — confirm whether this should be Debt Principal Repayment targeting a liability account."
            )
        }

        val strongSelfTransferCues = listOf(
            "internal transfer", "own account", "self transfer", "transfer to self",
            "transfer from self", "trf to self", "trf from self", "between accounts",
            "savings transfer", "wallet funding", "fund wallet", "wallet transfer",
            "sweep to savings", "move to savings",
            "auto save", "autosave", "owealth", "withdrawal and payment",
            "piggyvest", "wallet sweep", "savings sweep", "vault transfer",
            "stash transfer", "pocket transfer"
        )
        if (strongSelfTransferCues.any { normDesc.contains(it) || normChan.contains(it) }) {
            return RowMeaningAnalysis(
                hint = MeaningReviewHint.POSSIBLE_INTERNAL_TRANSFER,
                warningMessage = "Description/channel suggests a transfer or savings sweep — confirm whether this moves funds between your own accounts (Internal Transfer) rather than external ${flowType.displayName}."
            )
        }

        val counterpartyNorm = extractCounterpartyNorm(description)
        val descTokens = normDesc.split(' ').filter { it.isNotEmpty() }.toSet()
        val chanTokens = normChan.split(' ').filter { it.isNotEmpty() }.toSet()

        if (matchesOwnOwnerOrAccount(
                normDesc = normDesc,
                counterpartyNorm = counterpartyNorm,
                accountOwnerName = accountOwnerName,
                activeAccountNames = activeAccountNames
            )
        ) {
            return RowMeaningAnalysis(
                hint = MeaningReviewHint.POSSIBLE_INTERNAL_TRANSFER,
                warningMessage = "Counterparty matches your own account/name — confirm whether this is an Internal Transfer rather than external ${flowType.displayName}."
            )
        }

        val counterpartyTokens = counterpartyNorm?.split(' ')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
        val hasReservedSelfGuard = counterpartyTokens.any { it in SELF_TRANSFER_GUARD_TOKENS } ||
            chanTokens.any { it in SELF_TRANSFER_GUARD_TOKENS }
        if (counterpartyNorm != null && !hasReservedSelfGuard) {
            return RowMeaningAnalysis(MeaningReviewHint.NONE)
        }

        val generalTransferCues = listOf(
            "bank transfer", "nip transfer", "nip trf", "neft transfer", "neft",
            "interbank transfer", "inter bank transfer", "ach transfer",
            "wire transfer", "funds transfer", "instant transfer"
        )
        val hasTransferCue =
            generalTransferCues.any { normDesc.contains(it) } ||
                "transfer" in descTokens ||
                "trf" in descTokens ||
                "xfer" in descTokens ||
                "transfer" in chanTokens

        if (hasTransferCue) {
            return RowMeaningAnalysis(
                hint = MeaningReviewHint.POSSIBLE_INTERNAL_TRANSFER,
                warningMessage = "Description/channel suggests a transfer — confirm whether this moves funds between your own accounts (Internal Transfer) rather than external ${flowType.displayName}."
            )
        }

        return RowMeaningAnalysis(MeaningReviewHint.NONE)
    }

    private fun extractCounterpartyNorm(rawDescription: String): String? {
        val match = COUNTERPARTY_DIRECTION_REGEX.matchEntire(rawDescription.trim()) ?: return null
        val primarySegment = match.groupValues[1].substringBefore('|').trim()
        val norm = normalizeDescription(primarySegment)
        return norm.takeIf { it.isNotEmpty() }
    }

    private fun matchesOwnOwnerOrAccount(
        normDesc: String,
        counterpartyNorm: String?,
        accountOwnerName: String?,
        activeAccountNames: List<String>
    ): Boolean {
        val searchSpace = counterpartyNorm ?: normDesc
        val searchTokens = searchSpace.split(' ').filter { it.isNotEmpty() }.toSet()

        val ownerTokens = accountOwnerName
            ?.let { normalizeDescription(it) }
            ?.split(' ')
            ?.filter { it.length >= 3 && it !in OWNER_NOISE_TOKENS }
            ?.distinct()
            .orEmpty()
        if (ownerTokens.size >= 2) {
            val matchedOwnerTokens = ownerTokens.count { it in searchTokens }
            if (matchedOwnerTokens >= 2) {
                return true
            }
        }

        for (rawAccName in activeAccountNames) {
            val normAcc = normalizeDescription(rawAccName)
            if (normAcc.length < 4 || normAcc in OWNER_NOISE_TOKENS) continue
            val paddedSearch = " $searchSpace "
            if (paddedSearch.contains(" $normAcc ")) {
                return true
            }
        }
        return false
    }

    fun extractStatementMetadata(
        leadingRecords: List<CsvParsedRecord>,
        trailingSummaryRecords: List<CsvParsedRecord> = emptyList()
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

            when {
                key in setOf("bank", "bank name", "institution", "financial institution", "provider", "issuer") ->
                    if (bankOrProvider == null) bankOrProvider = cleanVal
                key in setOf("account name", "acct name", "account holder", "customer name", "holder name", "account title") ->
                    if (accountName == null) accountName = cleanVal
                key in setOf("account number", "account no", "acct no", "acct number", "iban", "nuban", "card number") ->
                    if (maskedAccountNumber == null) maskedAccountNumber = maskAccountNumber(cleanVal)
                key in setOf("account type", "acct type", "product", "product name", "account category") ->
                    if (accountType == null) accountType = cleanVal
                key in setOf("currency", "ccy", "account currency", "currency code") ->
                    if (currencyCode == null) currencyCode = resolveCurrencyCode(cleanVal) ?: cleanVal
                key in setOf("statement period", "period", "reporting period", "date range", "statement date range") ->
                    if (statementPeriod == null) statementPeriod = cleanVal
                key in setOf("from date", "start date", "period start") ->
                    if (periodStartRaw == null) periodStartRaw = cleanVal
                key in setOf("to date", "end date", "period end") ->
                    if (periodEndRaw == null) periodEndRaw = cleanVal
                key in setOf("opening balance", "beginning balance", "start balance", "balance brought forward", "balance b f", "open balance") ->
                    if (openingBalanceRaw == null) openingBalanceRaw = cleanVal
                key in setOf("closing balance", "ending balance", "end balance", "balance carried forward", "balance c f", "close balance", "available balance") ->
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

        val combinedMetaRecords = leadingRecords + trailingSummaryRecords
        for ((index, rec) in combinedMetaRecords.withIndex()) {
            if (isSepDirectiveRecord(rec)) continue
            val nonBlank = rec.fields.map { it.trim() }.filter { it.isNotEmpty() }
            if (nonBlank.isEmpty()) continue

            if (nonBlank.size >= 2) {
                var i = 0
                while (i + 1 < nonBlank.size) {
                    val k = nonBlank[i]
                    val v = nonBlank[i + 1]
                    if (k.length <= 40 && v.isNotEmpty()) {
                        absorbPair(k, v)
                    }
                    i += 2
                }
            } else {
                val line = nonBlank.first()
                val colonIdx = line.indexOf(':')
                val eqIdx = line.indexOf('=')
                val sepIdx = when {
                    colonIdx > 0 -> colonIdx
                    eqIdx > 0 -> eqIdx
                    else -> -1
                }
                if (sepIdx > 0 && sepIdx < line.length - 1) {
                    val k = line.substring(0, sepIdx).trim()
                    val v = line.substring(sepIdx + 1).trim()
                    absorbPair(k, v)
                } else if (index < 2 && bankOrProvider == null && line.length in 3..64) {
                    val lower = line.lowercase(Locale.ROOT)
                    if (lower != "account statement" && lower != "statement" && lower != "bank statement") {
                        bankOrProvider = line
                    }
                }
            }
        }

        if (statementPeriod == null && periodStartRaw != null && periodEndRaw != null) {
            statementPeriod = "$periodStartRaw to $periodEndRaw"
        }

        if (currencyCode == null) {
            val probe = listOfNotNull(openingBalanceRaw, closingBalanceRaw, totalDebitsRaw, totalCreditsRaw)
                .joinToString(" ")
            currencyCode = inferCurrencyFromText(probe)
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
            extraFacts = extraFacts
        )
    }

    private fun scorePrimaryField(
        target: CsvTargetField,
        normHeader: String,
        synonyms: List<String>
    ): Int {
        if (target == CsvTargetField.AMOUNT ||
            target == CsvTargetField.DEBIT ||
            target == CsvTargetField.CREDIT
        ) {
            if (normHeader.contains("balance") || normHeader == "bal" || normHeader.startsWith("bal ")) {
                return 0
            }
        }
        if (target == CsvTargetField.FLOW_TYPE) {
            if (normHeader.contains("account") || normHeader.contains("channel")) {
                return 0
            }
        }
        if (target == CsvTargetField.CATEGORY || target == CsvTargetField.SOURCE_ACCOUNT) {
            if (SECONDARY_SYNONYMS[SecondaryColumnRole.CHANNEL].orEmpty().any { it == normHeader }) {
                return 0
            }
        }

        if (target == CsvTargetField.DATE) {
            if (PRIMARY_DATE_SYNONYMS.any { it == normHeader }) return 94
            if (SECONDARY_DATE_SYNONYMS.any { it == normHeader }) return 72
        }

        return scoreHeaderAgainstSynonyms(normHeader, synonyms)
    }

    private fun scoreHeaderAgainstSynonyms(
        normalizedHeader: String,
        synonyms: List<String>
    ): Int {
        if (synonyms.any { it == normalizedHeader }) {
            return 90
        }
        val headerTokens = normalizedHeader.split(' ').filter { it.isNotEmpty() }.toSet()
        for (syn in synonyms) {
            val synTokens = syn.split(' ').filter { it.isNotEmpty() }
            if (synTokens.size > 1 && normalizedHeader.contains(syn)) {
                return 80
            }
            if (synTokens.size == 1 && headerTokens.contains(synTokens.first())) {
                return 72
            }
        }
        for (syn in synonyms) {
            if (syn.length >= 4 && normalizedHeader.contains(syn)) {
                return 60
            }
        }
        return 0
    }

    private fun sampleDataAdjustment(
        target: CsvTargetField,
        samples: List<String>
    ): Int {
        if (samples.isEmpty()) return 0
        return when (target) {
            CsvTargetField.DATE -> {
                val nonEmpty = samples.filter { !isEmptyAmountPlaceholder(it) }
                if (nonEmpty.isEmpty()) return 0
                val valid = nonEmpty.count { parseRegionalDate(it, CsvDateFormatOption.AUTO) != null }
                val ratio = valid.toFloat() / nonEmpty.size.toFloat()
                when {
                    ratio >= 0.7f -> 8
                    ratio >= 0.4f -> 0
                    else -> -40
                }
            }
            CsvTargetField.AMOUNT, CsvTargetField.DEBIT, CsvTargetField.CREDIT -> {
                val meaningful = samples.filter { !isEmptyAmountPlaceholder(it) }
                if (meaningful.isEmpty()) return 0
                val valid = meaningful.count {
                    parseRegionalAmount(it, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null
                }
                val ratio = valid.toFloat() / meaningful.size.toFloat()
                when {
                    ratio >= 0.7f -> 8
                    ratio >= 0.4f -> 0
                    else -> -40
                }
            }
            CsvTargetField.CURRENCY -> {
                val valid = samples.count { CURRENCY_ALPHA_REGEX.matches(it) }
                if (valid.toFloat() / samples.size.toFloat() >= 0.7f) 8 else -25
            }
            else -> 0
        }
    }

    private data class CandidateEvaluation(
        val candidate: HeaderCandidateInfo,
        val isReliable: Boolean
    )

    private data class HeaderAnalysisSummary(
        val evaluationsByIndex: Map<Int, CandidateEvaluation>,
        val candidatesByIndex: Map<Int, HeaderCandidateInfo>,
        val strongCandidates: List<HeaderCandidateInfo>,
        val bestCandidate: HeaderCandidateInfo?
    )

    private data class PartitionedTableBody(
        val transactionRecords: List<CsvParsedRecord>,
        val trailingSummaryRecords: List<CsvParsedRecord>
    )

    private fun analyzeHeaderCandidates(records: List<CsvParsedRecord>): HeaderAnalysisSummary {
        val evals = linkedMapOf<Int, CandidateEvaluation>()
        val candidatesByIdx = linkedMapOf<Int, HeaderCandidateInfo>()
        val scanLimit = minOf(records.size, 80)

        for (i in 0 until scanLimit) {
            val rec = records[i]
            if (isSepDirectiveRecord(rec)) continue
            val trimmedFields = rec.fields.map { it.trim() }
            val nonBlankFields = trimmedFields.filter { it.isNotEmpty() }
            if (trimmedFields.size < 2 || nonBlankFields.size < 2) continue

            val dataLikeHeaderCells = nonBlankFields.count { cell ->
                parseAnyReasonableDate(cleanDateToken(cell)) != null ||
                    parseRegionalAmount(cell, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null
            }
            if (dataLikeHeaderCells * 2 >= nonBlankFields.size) continue

            val subsequentNonBlank = records
                .drop(i + 1)
                .filter { r -> r.fields.any { it.isNotBlank() } }
                .take(20)

            if (subsequentNonBlank.isEmpty()) continue

            val sameWidthSamples = subsequentNonBlank
                .takeWhile { kotlin.math.abs(it.fields.size - trimmedFields.size) <= 1 }
                .ifEmpty { subsequentNonBlank.take(10) }

            val detection = autoDetectMappings(
                headers = trimmedFields,
                sampleRows = sameWidthSamples.map { it.fields }
            )

            val dateCol = detection.columnMappings[CsvTargetField.DATE]
            val amountCol = detection.columnMappings[CsvTargetField.AMOUNT]
            val debitCol = detection.columnMappings[CsvTargetField.DEBIT]
            val creditCol = detection.columnMappings[CsvTargetField.CREDIT]
            val descCol = detection.columnMappings[CsvTargetField.DESCRIPTION]

            val hasDate = dateCol != null
            val hasMonetary = amountCol != null || debitCol != null || creditCol != null
            val hasBothDebitCredit = debitCol != null && creditCol != null

            val dateRatio = if (dateCol != null) {
                val vals = sameWidthSamples.mapNotNull { it.fields.getOrNull(dateCol)?.trim() }
                    .filter { it.isNotEmpty() }
                if (vals.isEmpty()) 0f
                else vals.count { parseRegionalDate(it, CsvDateFormatOption.AUTO) != null }.toFloat() / vals.size
            } else {
                0f
            }

            val amountRatio = if (hasMonetary) {
                val validCount = sameWidthSamples.count { row ->
                    val a = amountCol?.let { row.fields.getOrNull(it).orEmpty() }.orEmpty()
                    val d = debitCol?.let { row.fields.getOrNull(it).orEmpty() }.orEmpty()
                    val c = creditCol?.let { row.fields.getOrNull(it).orEmpty() }.orEmpty()
                    (!isEmptyAmountPlaceholder(a) && parseRegionalAmount(a, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null) ||
                        (!isEmptyAmountPlaceholder(d) && parseRegionalAmount(d, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null) ||
                        (!isEmptyAmountPlaceholder(c) && parseRegionalAmount(c, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null)
                }
                validCount.toFloat() / sameWidthSamples.size.coerceAtLeast(1)
            } else {
                0f
            }

            if (trimmedFields.size == 2 && (!hasDate || !hasMonetary || amountRatio < 0.4f || dateRatio < 0.4f)) {
                continue
            }

            var score = 0
            if (hasDate) score += 30
            if (hasBothDebitCredit) score += 34 else if (hasMonetary) score += 25
            if (descCol != null) score += 20
            score += ((detection.columnMappings.size - (if (hasDate) 1 else 0) - (if (hasMonetary) 1 else 0))
                .coerceAtLeast(0) * 6).coerceAtMost(24)
            score += (detection.secondaryColumns.size * 6).coerceAtMost(18)

            val matchingWidthRows = sameWidthSamples.count { it.fields.size == trimmedFields.size }
            score += (matchingWidthRows.coerceAtMost(10) * 3)
            if (trimmedFields.size >= 3) score += 10

            score += when {
                !hasDate -> 0
                dateRatio >= 0.6f -> 20
                dateRatio >= 0.35f -> 8
                else -> -25
            }
            score += when {
                !hasMonetary -> 0
                amountRatio >= 0.5f -> 20
                amountRatio >= 0.25f -> 6
                else -> -20
            }

            val isReliable = hasDate && hasMonetary && dateRatio >= 0.45f && amountRatio >= 0.35f
            val info = HeaderCandidateInfo(
                recordIndex = i,
                rowNumber = rec.rowNumber,
                headers = trimmedFields,
                score = score,
                mappedFields = detection.columnMappings,
                secondaryColumns = detection.secondaryColumns,
                previewSummary = buildHeaderPreview(rec.rowNumber, trimmedFields)
            )
            candidatesByIdx[i] = info
            if (score >= 45 || (isReliable && score >= 35)) {
                evals[i] = CandidateEvaluation(candidate = info, isReliable = isReliable)
            }
        }

        val sortedEvals = evals.values.sortedByDescending { it.candidate.score }
        val top = sortedEvals.firstOrNull()

        val distinctStrong = if (top == null) {
            emptyList()
        } else {
            val kept = mutableListOf<HeaderCandidateInfo>()
            for (ev in sortedEvals) {
                if (!ev.isReliable && ev.candidate.score < 60) continue
                val sameShapeAsExisting = kept.any { existing ->
                    existing.headers.map { normalizeHeader(it) } == ev.candidate.headers.map { normalizeHeader(it) } &&
                        kotlin.math.abs(existing.recordIndex - ev.candidate.recordIndex) < 3
                }
                if (!sameShapeAsExisting) {
                    kept += ev.candidate
                }
            }
            kept.sortedBy { it.recordIndex }
        }

        return HeaderAnalysisSummary(
            evaluationsByIndex = evals,
            candidatesByIndex = candidatesByIdx,
            strongCandidates = distinctStrong,
            bestCandidate = top?.candidate
        )
    }

    private fun buildManualCandidateInfo(recordIndex: Int, record: CsvParsedRecord): HeaderCandidateInfo {
        val trimmed = record.fields.map { it.trim() }
        val detection = autoDetectMappings(trimmed, emptyList())
        return HeaderCandidateInfo(
            recordIndex = recordIndex,
            rowNumber = record.rowNumber,
            headers = trimmed,
            score = 0,
            mappedFields = detection.columnMappings,
            secondaryColumns = detection.secondaryColumns,
            previewSummary = buildHeaderPreview(record.rowNumber, trimmed)
        )
    }

    private fun buildHeaderPreview(rowNumber: Int, headers: List<String>): String {
        val cols = headers.filter { it.isNotBlank() }.take(5).joinToString(" | ")
        val suffix = if (headers.count { it.isNotBlank() } > 5) " (+more)" else ""
        return "Row $rowNumber: $cols$suffix"
    }

    private fun partitionTransactionBodyAndFooter(
        recordsAfterHeader: List<CsvParsedRecord>,
        headerCount: Int,
        columnMappings: Map<CsvTargetField, Int>
    ): PartitionedTableBody {
        val nonBlankRecords = recordsAfterHeader.filter { rec ->
            rec.fields.any { it.isNotBlank() } && !isSepDirectiveRecord(rec)
        }
        if (nonBlankRecords.isEmpty()) {
            return PartitionedTableBody(emptyList(), emptyList())
        }

        val txRecords = mutableListOf<CsvParsedRecord>()
        val summaryRecords = mutableListOf<CsvParsedRecord>()
        var hitFooterBlock = false

        for (rec in nonBlankRecords) {
            if (hitFooterBlock) {
                summaryRecords += rec
                continue
            }

            if (looksLikeSummaryOrFooterRow(
                    rec = rec,
                    headerCount = headerCount,
                    columnMappings = columnMappings,
                    hasSeenTxRows = txRecords.isNotEmpty()
                )
            ) {
                if (rec.fields.size < headerCount - 1) {
                    hitFooterBlock = true
                }
                summaryRecords += rec
            } else {
                txRecords += rec
            }
        }

        return PartitionedTableBody(
            transactionRecords = txRecords,
            trailingSummaryRecords = summaryRecords
        )
    }

    private fun looksLikeSummaryOrFooterRow(
        rec: CsvParsedRecord,
        headerCount: Int,
        columnMappings: Map<CsvTargetField, Int>,
        hasSeenTxRows: Boolean
    ): Boolean {
        val dateCol = columnMappings[CsvTargetField.DATE]
        val descCol = columnMappings[CsvTargetField.DESCRIPTION]
        val refCol = columnMappings[CsvTargetField.BANK_REFERENCE]
        val amountCol = columnMappings[CsvTargetField.AMOUNT]
        val debitCol = columnMappings[CsvTargetField.DEBIT]
        val creditCol = columnMappings[CsvTargetField.CREDIT]

        val dateVal = dateCol?.let { rec.fields.getOrNull(it)?.trim().orEmpty() }.orEmpty()
        val hasValidDate = dateVal.isNotEmpty() && parseAnyReasonableDate(cleanDateToken(dateVal)) != null

        val firstNonBlank = rec.fields.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val descVal = descCol?.let { rec.fields.getOrNull(it)?.trim().orEmpty() }.orEmpty()
        val refVal = refCol?.let { rec.fields.getOrNull(it)?.trim().orEmpty() }.orEmpty()

        val normFirst = normalizeHeader(firstNonBlank)
        val normDesc = normalizeHeader(descVal)

        val matchesOpeningOrCarried = OPENING_OR_CARRIED_BALANCE_PREFIXES.any { prefix ->
            normFirst == prefix || normFirst.startsWith("$prefix ") ||
                normDesc == prefix || normDesc.startsWith("$prefix ")
        }

        val monetaryCells = listOfNotNull(amountCol, debitCol, creditCol)
            .map { idx -> rec.fields.getOrNull(idx)?.trim().orEmpty() }
        val allMonetaryBlankOrZero = monetaryCells.isNotEmpty() && monetaryCells.all { raw ->
            isEmptyAmountPlaceholder(raw) ||
                parseRegionalAmount(raw, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) == 0L
        }

        if (matchesOpeningOrCarried && refVal.isEmpty() && (!hasValidDate || allMonetaryBlankOrZero)) {
            return true
        }

        if (!hasSeenTxRows || hasValidDate) return false

        val matchesSummaryLabel = SUMMARY_ROW_PREFIXES.any { prefix ->
            normFirst == prefix || normFirst.startsWith("$prefix ") ||
                normDesc == prefix || normDesc.startsWith("$prefix ")
        }
        if (matchesSummaryLabel && refVal.isEmpty() && dateVal.isEmpty()) {
            return true
        }

        val isNarrowFooterNote = headerCount >= 4 && rec.fields.size <= 2 && dateVal.isEmpty()
        if (isNarrowFooterNote && (matchesSummaryLabel || firstNonBlank.contains(':'))) {
            return true
        }

        return false
    }

    private fun maskAccountNumber(raw: String): String {
        val trimmed = raw.trim()
        val digitsOnly = trimmed.filter { it.isDigit() }
        return if (digitsOnly.length >= 6 && !trimmed.contains('*') && !trimmed.contains('•')) {
            "••••${digitsOnly.takeLast(4)}"
        } else {
            trimmed
        }
    }

    private fun resolveCurrencyCode(raw: String): String? {
        val trimmed = raw.trim()
        SupportedCurrency.entries.firstOrNull { it.code.equals(trimmed, ignoreCase = true) }?.let {
            return it.code
        }
        return inferCurrencyFromText(trimmed)
    }

    private fun inferCurrencyFromText(text: String): String? {
        if (text.isBlank()) return null
        if (text.contains("₦")) return SupportedCurrency.NGN.code
        if (text.contains("£")) return SupportedCurrency.GBP.code
        if (text.contains("€")) return SupportedCurrency.EUR.code
        if (text.contains("₵")) return SupportedCurrency.GHS.code
        if (text.contains("¥")) return SupportedCurrency.JPY.code
        if (text.contains("$")) return SupportedCurrency.USD.code
        val upper = text.uppercase(Locale.ROOT)
        return SupportedCurrency.entries.firstOrNull {
            Regex("""\b${it.code}\b""").containsMatchIn(upper)
        }?.code
    }

    fun detectDateFormat(rawDates: List<String>): ResolvedDateDetection {
        val samples = rawDates.map { cleanDateToken(it) }.filter { it.isNotEmpty() }
        if (samples.isEmpty()) {
            return ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, isAmbiguous = false)
        }

        if (samples.any { ISO_DATE_PREFIX_REGEX.matches(it) || COMPACT_YMD_REGEX.matches(it) }) {
            return ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, isAmbiguous = false)
        }
        if (samples.any { YMD_SLASH_REGEX.matches(it) }) {
            return ResolvedDateDetection(CsvDateFormatOption.YMD_SLASH, isAmbiguous = false)
        }
        if (samples.any { DMY_DOT_REGEX.matches(it) }) {
            return ResolvedDateDetection(CsvDateFormatOption.DMY_DOT, isAmbiguous = false)
        }
        if (samples.any {
                tryParseAnyFormatter(
                    it,
                    DD_MMM_YYYY_SPACE_FORMATTER,
                    DD_MMM_YY_SPACE_FORMATTER,
                    DD_MMMM_YYYY_SPACE_FORMATTER,
                    DD_MMM_YYYY_DASH_FORMATTER,
                    DD_MMM_YY_DASH_FORMATTER,
                    DD_MMMM_YYYY_DASH_FORMATTER
                ) != null
            }
        ) {
            return ResolvedDateDetection(CsvDateFormatOption.DD_MMM_YYYY, isAmbiguous = false)
        }
        if (samples.any {
                tryParseAnyFormatter(
                    it,
                    MMM_DD_YYYY_COMMA_FORMATTER,
                    MMM_DD_YY_COMMA_FORMATTER,
                    MMMM_DD_YYYY_COMMA_FORMATTER,
                    MMM_DD_YYYY_SPACE_FORMATTER,
                    MMM_DD_YY_SPACE_FORMATTER,
                    MMMM_DD_YYYY_SPACE_FORMATTER
                ) != null
            }
        ) {
            return ResolvedDateDetection(CsvDateFormatOption.MMM_DD_YYYY, isAmbiguous = false)
        }

        val slashOrDashMatches = samples.mapNotNull { SLASH_OR_DASH_DATE_REGEX.matchEntire(it) }
        if (slashOrDashMatches.isNotEmpty()) {
            val usesDash = slashOrDashMatches.count { it.groupValues[2] == "-" } >
                slashOrDashMatches.count { it.groupValues[2] == "/" }
            val anyFirstGt12 = slashOrDashMatches.any { (it.groupValues[1].toIntOrNull() ?: 0) > 12 }
            val anySecondGt12 = slashOrDashMatches.any { (it.groupValues[3].toIntOrNull() ?: 0) > 12 }

            return when {
                anyFirstGt12 && !anySecondGt12 -> ResolvedDateDetection(
                    resolvedFormat = if (usesDash) CsvDateFormatOption.DMY_DASH else CsvDateFormatOption.DMY_SLASH,
                    isAmbiguous = false
                )
                anySecondGt12 && !anyFirstGt12 -> ResolvedDateDetection(
                    resolvedFormat = if (usesDash) CsvDateFormatOption.MDY_DASH else CsvDateFormatOption.MDY_SLASH,
                    isAmbiguous = false
                )
                else -> ResolvedDateDetection(
                    resolvedFormat = if (usesDash) CsvDateFormatOption.DMY_DASH else CsvDateFormatOption.DMY_SLASH,
                    isAmbiguous = true
                )
            }
        }

        return ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, isAmbiguous = false)
    }

    fun parseRegionalDate(
        rawDate: String,
        option: CsvDateFormatOption
    ): Long? {
        val cleaned = cleanDateToken(rawDate)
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
                lastDot >= 0 && lastComma >= 0 -> {
                    if (lastDot > lastComma) dotDecimalEvidence += 2 else commaDecimalEvidence += 2
                }
                lastComma >= 0 -> {
                    val afterComma = cleaned.substring(lastComma + 1)
                    val commaCount = cleaned.count { it == ',' }
                    if (commaCount == 1 && afterComma.length in 1..2) {
                        commaDecimalEvidence += 1
                    } else if (commaCount >= 1 && afterComma.length == 3) {
                        dotDecimalEvidence += 1
                    }
                }
                lastDot >= 0 -> {
                    val afterDot = cleaned.substring(lastDot + 1)
                    val dotCount = cleaned.count { it == '.' }
                    if (dotCount == 1 && afterDot.length in 1..2) {
                        dotDecimalEvidence += 1
                    } else if (dotCount >= 1 && afterDot.length == 3) {
                        commaDecimalEvidence += 1
                    }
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
        if (decimalIdx >= 0) {
            val lastGroupIdx = s.lastIndexOf(groupSep)
            if (lastGroupIdx > decimalIdx) return null
        }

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
                    return ResolvedGenericAmountAndFlow(
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Could not parse Debit amount '$rawDebit'."
                    )
                }
                if (!creditEmpty && creditMinor == null) {
                    return ResolvedGenericAmountAndFlow(
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Could not parse Credit amount '$rawCredit'."
                    )
                }

                val absDebit = debitMinor?.let { kotlin.math.abs(it) } ?: 0L
                val absCredit = creditMinor?.let { kotlin.math.abs(it) } ?: 0L

                when {
                    absDebit > 0L && absCredit > 0L -> ResolvedGenericAmountAndFlow(
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Row has both non-zero Debit ($rawDebit) and Credit ($rawCredit) values."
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
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Both Debit and Credit amounts are zero or blank."
                    )
                }
            }

            CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME,
            CsvDebitCreditConvention.POSITIVE_EXPENSE_NEGATIVE_INCOME -> {
                val parsed = parseRegionalAmount(rawAmount, numberFormat, currency)
                    ?: return ResolvedGenericAmountAndFlow(
                        flowType = explicitFlow,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Could not parse amount '${rawAmount.ifBlank { "(blank)" }}'."
                    )
                if (parsed == 0L) {
                    return ResolvedGenericAmountAndFlow(
                        flowType = explicitFlow,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Amount must be non-zero."
                    )
                }
                val absAmount = kotlin.math.abs(parsed)
                val inferredBySign = if (convention == CsvDebitCreditConvention.NEGATIVE_EXPENSE_POSITIVE_INCOME) {
                    if (parsed < 0L) FlowType.EXPENSE else FlowType.INCOME
                } else {
                    if (parsed > 0L) FlowType.EXPENSE else FlowType.INCOME
                }
                val finalFlow = when (explicitFlow) {
                    FlowType.INTERNAL_TRANSFER, FlowType.DEBT_PRINCIPAL_REPAYMENT -> explicitFlow
                    else -> inferredBySign
                }
                ResolvedGenericAmountAndFlow(
                    flowType = finalFlow,
                    positiveAmountMinorUnits = absAmount
                )
            }

            CsvDebitCreditConvention.EXPLICIT_TYPE_COLUMN -> {
                if (explicitFlow == null) {
                    return ResolvedGenericAmountAndFlow(
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Unrecognized or missing transaction type '${rawFlowType.ifBlank { "(blank)" }}'."
                    )
                }
                val parsed = if (!isEmptyAmountPlaceholder(rawAmount)) {
                    parseRegionalAmount(rawAmount, numberFormat, currency)
                } else if (!isEmptyAmountPlaceholder(rawDebit)) {
                    parseRegionalAmount(rawDebit, numberFormat, currency)
                } else if (!isEmptyAmountPlaceholder(rawCredit)) {
                    parseRegionalAmount(rawCredit, numberFormat, currency)
                } else {
                    null
                }
                if (parsed == null || parsed == 0L) {
                    return ResolvedGenericAmountAndFlow(
                        flowType = explicitFlow,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Amount is missing, zero, or invalid."
                    )
                }
                ResolvedGenericAmountAndFlow(
                    flowType = explicitFlow,
                    positiveAmountMinorUnits = kotlin.math.abs(parsed)
                )
            }
        }
    }

    fun parseExplicitFlowType(raw: String): FlowType? {
        val norm = normalizeHeader(raw)
        if (norm.isEmpty()) return null
        return when (norm) {
            "expense", "debit", "dr", "d", "deb", "outflow", "withdrawal", "payment",
            "paid out", "purchase", "spend", "charge", "pos", "pos purchase",
            "card purchase", "atm withdrawal", "out" -> FlowType.EXPENSE
            "income", "credit", "cr", "c", "crd", "inflow", "deposit", "paid in",
            "salary", "refund", "receipt", "in" -> FlowType.INCOME
            "transfer", "internal transfer", "xfer", "trf" -> FlowType.INTERNAL_TRANSFER
            "debt", "debt repayment", "debt principal repayment",
            "loan repayment" -> FlowType.DEBT_PRINCIPAL_REPAYMENT
            else -> null
        }
    }
}
