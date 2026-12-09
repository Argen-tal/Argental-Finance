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

data class ColumnAutoDetectionResult(
    val columnMappings: Map<CsvTargetField, Int>,
    val confidenceScores: Map<CsvTargetField, Int>,
    val suggestedConvention: CsvDebitCreditConvention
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
    val rawCurrency: String
)

sealed interface GenericCsvParseResult {
    data class Success(
        val headers: List<String>,
        val headerFingerprint: String,
        val resolvedDelimiter: Char,
        val rows: List<GenericCsvParsedRow>
    ) : GenericCsvParseResult

    data class Failure(val message: String) : GenericCsvParseResult
}

object GenericCsvCodec {

    private val CANDIDATE_DELIMITERS = listOf(',', ';', '\t', '|')

    private val SYNONYMS: Map<CsvTargetField, List<String>> = mapOf(
        CsvTargetField.DATE to listOf(
            "date", "transaction date", "tx date", "trans date", "posting date",
            "posted date", "value date", "occurred date", "settled date",
            "settlement date", "booking date", "entry date", "timestamp"
        ),
        CsvTargetField.AMOUNT to listOf(
            "amount", "amt", "value", "transaction amount", "tx amount",
            "net amount", "total", "total amount", "amount minor units"
        ),
        CsvTargetField.DEBIT to listOf(
            "debit", "debits", "withdrawal", "withdrawals", "money out",
            "outflow", "paid out", "dr", "debit amount", "expense"
        ),
        CsvTargetField.CREDIT to listOf(
            "credit", "credits", "deposit", "deposits", "money in",
            "inflow", "paid in", "cr", "credit amount", "income"
        ),
        CsvTargetField.FLOW_TYPE to listOf(
            "type", "transaction type", "tx type", "flow type", "dr cr",
            "cr dr", "debit credit", "direction", "polarity", "kind"
        ),
        CsvTargetField.DESCRIPTION to listOf(
            "description", "narration", "memo", "note", "notes", "details",
            "particulars", "remarks", "payee", "merchant", "summary", "label",
            "transaction details", "narrative"
        ),
        CsvTargetField.SOURCE_ACCOUNT to listOf(
            "account", "account name", "account number", "acct", "from account",
            "source account", "wallet", "card", "bank account"
        ),
        CsvTargetField.DESTINATION_ACCOUNT to listOf(
            "destination account", "to account", "target account",
            "counterparty account", "recipient account", "beneficiary account"
        ),
        CsvTargetField.CATEGORY to listOf(
            "category", "category name", "main category", "expense category", "group"
        ),
        CsvTargetField.SUBCATEGORY to listOf(
            "subcategory", "sub category", "sub-category", "subcategory name"
        ),
        CsvTargetField.BANK_REFERENCE to listOf(
            "reference", "ref", "bank reference", "reference number", "ref no",
            "tx id", "transaction id", "txid", "tran id", "check no",
            "check number", "cheque no", "stan", "rrn", "fitid", "external id"
        ),
        CsvTargetField.CURRENCY to listOf(
            "currency", "ccy", "curr", "currency code"
        )
    )

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{Nd}]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val TRAILING_TIME_REGEX = Regex(
        """(?:[T\s]+\d{1,2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:\s*(?:AM|PM))?(?:\s*(?:Z|[+-]\d{2}:?\d{2}))?)$""",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_ALPHA_REGEX = Regex("^[A-Za-z]{3}$")
    private val SLASH_OR_DASH_DATE_REGEX = Regex("""^(\d{1,2})([/-])(\d{1,2})\2(\d{4})$""")
    private val ISO_DATE_PREFIX_REGEX = Regex("""^\d{4}-\d{1,2}-\d{1,2}$""")
    private val YMD_SLASH_REGEX = Regex("""^\d{4}/\d{1,2}/\d{1,2}$""")
    private val DMY_DOT_REGEX = Regex("""^\d{1,2}\.\d{1,2}\.\d{4}$""")
    private val ACCOUNTING_PARENS_REGEX = Regex("""^\((.+)\)$""")
    private val TRAILING_DR_CR_REGEX = Regex("""(?i)\s*(DR|CR)$""")
    private val CURRENCY_TOKEN_REGEX = Regex(
        """(?i)(?:NGN|USD|GBP|EUR|GHS|KES|ZAR|XOF|JPY|KWD|KSh|CFA|KD|[₦$£€₵¥])"""
    )

    private val ISO_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-M-d")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DMY_SLASH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("d/M/uuuu")
        .withResolverStyle(ResolverStyle.STRICT)
    private val MDY_SLASH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d/uuuu")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DMY_DASH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("d-M-uuuu")
        .withResolverStyle(ResolverStyle.STRICT)
    private val MDY_DASH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("M-d-uuuu")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DMY_DOT_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M.uuuu")
        .withResolverStyle(ResolverStyle.STRICT)
    private val YMD_SLASH_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu/M/d")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DD_MMM_YYYY_SPACE_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("d MMM uuuu")
        .toFormatter(Locale.ENGLISH)
        .withResolverStyle(ResolverStyle.STRICT)
    private val DD_MMM_YYYY_DASH_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("d-MMM-uuuu")
        .toFormatter(Locale.ENGLISH)
        .withResolverStyle(ResolverStyle.STRICT)
    private val MMM_DD_YYYY_COMMA_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("MMM d, uuuu")
        .toFormatter(Locale.ENGLISH)
        .withResolverStyle(ResolverStyle.STRICT)
    private val MMM_DD_YYYY_SPACE_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("MMM d uuuu")
        .toFormatter(Locale.ENGLISH)
        .withResolverStyle(ResolverStyle.STRICT)

    fun normalizeHeader(header: String): String {
        val cleaned = header
            .trim()
            .lowercase(Locale.ROOT)
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('/', ' ')
        return MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
    }

    fun normalizeDescription(raw: String): String {
        val replaced = NON_ALNUM_REGEX.replace(raw.trim().lowercase(Locale.ROOT), " ")
        return MULTI_SPACE_REGEX.replace(replaced, " ").trim()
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

    fun detectDelimiter(rawCsvText: String): Char {
        val sampleLines = rawCsvText
            .removePrefix("\uFEFF")
            .lineSequence()
            .filter { it.isNotBlank() }
            .take(15)
            .joinToString("\n")

        if (sampleLines.isBlank()) return ','

        var bestDelimiter = ','
        var bestScore = -1

        for (candidate in CANDIDATE_DELIMITERS) {
            val parsed = CsvRfc4180Parser.parse(sampleLines, delimiter = candidate)
                as? CsvParseResult.Success ?: continue
            val headerCount = parsed.document.headers.size
            if (headerCount < 2) continue

            val records = parsed.document.records
            val matchingRows = records.count { it.fields.size == headerCount }
            val consistencyBonus = if (records.isNotEmpty() && matchingRows == records.size) 50 else 0
            val score = consistencyBonus + (matchingRows * 10) + headerCount
            if (score > bestScore) {
                bestScore = score
                bestDelimiter = candidate
            }
        }
        return bestDelimiter
    }

    fun parseWithMappings(
        rawCsvText: String,
        delimiterOption: CsvDelimiterOption,
        columnMappings: Map<CsvTargetField, Int>
    ): GenericCsvParseResult {
        val resolvedDelimiter = delimiterOption.delimiterChar ?: detectDelimiter(rawCsvText)
        val parsedDoc = when (val res = CsvRfc4180Parser.parse(rawCsvText, delimiter = resolvedDelimiter)) {
            is CsvParseResult.Success -> res.document
            is CsvParseResult.Failure -> return GenericCsvParseResult.Failure(res.message)
        }

        if (parsedDoc.records.isEmpty()) {
            return GenericCsvParseResult.Failure("CSV file contains headers but no data rows.")
        }

        val cleanHeaders = parsedDoc.headers.map { it.trim() }
        val fingerprint = computeHeaderFingerprint(cleanHeaders)

        fun cell(fields: List<String>, target: CsvTargetField): String {
            val colIdx = columnMappings[target] ?: return ""
            return fields.getOrNull(colIdx)?.trim().orEmpty()
        }

        val rows = parsedDoc.records.mapIndexed { idx, rec ->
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
                rawCurrency = cell(fields, CsvTargetField.CURRENCY)
            )
        }

        return GenericCsvParseResult.Success(
            headers = cleanHeaders,
            headerFingerprint = fingerprint,
            resolvedDelimiter = resolvedDelimiter,
            rows = rows
        )
    }

    fun autoDetectMappings(
        headers: List<String>,
        sampleRows: List<List<String>>
    ): ColumnAutoDetectionResult {
        val normalizedHeaders = headers.map { normalizeHeader(it) }
        val candidates = mutableListOf<Triple<CsvTargetField, Int, Int>>() // field, colIdx, score

        for (target in CsvTargetField.entries) {
            val fieldSynonyms = SYNONYMS[target].orEmpty()
            normalizedHeaders.forEachIndexed { colIdx, normHeader ->
                if (normHeader.isEmpty()) return@forEachIndexed
                var score = scoreHeaderAgainstSynonyms(normHeader, fieldSynonyms)
                if (score <= 0) return@forEachIndexed

                val sampleValues = sampleRows
                    .take(20)
                    .mapNotNull { it.getOrNull(colIdx)?.trim()?.takeIf { v -> v.isNotEmpty() } }

                score += sampleDataAdjustment(target, sampleValues)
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
            suggestedConvention = convention
        )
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
                val valid = samples.count { parseAnyReasonableDate(it) != null }
                val ratio = valid.toFloat() / samples.size.toFloat()
                when {
                    ratio >= 0.7f -> 8
                    ratio >= 0.4f -> 0
                    else -> -40
                }
            }
            CsvTargetField.AMOUNT, CsvTargetField.DEBIT, CsvTargetField.CREDIT -> {
                val valid = samples.count {
                    parseRegionalAmount(it, CsvNumberFormatOption.AUTO, SupportedCurrency.DEFAULT) != null
                }
                val ratio = valid.toFloat() / samples.size.toFloat()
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

    fun detectDateFormat(rawDates: List<String>): ResolvedDateDetection {
        val samples = rawDates.map { cleanDateToken(it) }.filter { it.isNotEmpty() }
        if (samples.isEmpty()) {
            return ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, isAmbiguous = false)
        }

        if (samples.any { ISO_DATE_PREFIX_REGEX.matches(it) }) {
            return ResolvedDateDetection(CsvDateFormatOption.ISO_YYYY_MM_DD, isAmbiguous = false)
        }
        if (samples.any { YMD_SLASH_REGEX.matches(it) }) {
            return ResolvedDateDetection(CsvDateFormatOption.YMD_SLASH, isAmbiguous = false)
        }
        if (samples.any { DMY_DOT_REGEX.matches(it) }) {
            return ResolvedDateDetection(CsvDateFormatOption.DMY_DOT, isAmbiguous = false)
        }
        if (samples.any { tryParseFormatter(it, DD_MMM_YYYY_SPACE_FORMATTER) != null || tryParseFormatter(it, DD_MMM_YYYY_DASH_FORMATTER) != null }) {
            return ResolvedDateDetection(CsvDateFormatOption.DD_MMM_YYYY, isAmbiguous = false)
        }
        if (samples.any { tryParseFormatter(it, MMM_DD_YYYY_COMMA_FORMATTER) != null || tryParseFormatter(it, MMM_DD_YYYY_SPACE_FORMATTER) != null }) {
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
            CsvDateFormatOption.ISO_YYYY_MM_DD -> tryParseFormatter(cleaned, ISO_FORMATTER)
            CsvDateFormatOption.DMY_SLASH -> tryParseFormatter(cleaned, DMY_SLASH_FORMATTER)
            CsvDateFormatOption.MDY_SLASH -> tryParseFormatter(cleaned, MDY_SLASH_FORMATTER)
            CsvDateFormatOption.DMY_DASH -> tryParseFormatter(cleaned, DMY_DASH_FORMATTER)
            CsvDateFormatOption.MDY_DASH -> tryParseFormatter(cleaned, MDY_DASH_FORMATTER)
            CsvDateFormatOption.DMY_DOT -> tryParseFormatter(cleaned, DMY_DOT_FORMATTER)
            CsvDateFormatOption.YMD_SLASH -> tryParseFormatter(cleaned, YMD_SLASH_FORMATTER)
            CsvDateFormatOption.DD_MMM_YYYY ->
                tryParseFormatter(cleaned, DD_MMM_YYYY_SPACE_FORMATTER)
                    ?: tryParseFormatter(cleaned, DD_MMM_YYYY_DASH_FORMATTER)
            CsvDateFormatOption.MMM_DD_YYYY ->
                tryParseFormatter(cleaned, MMM_DD_YYYY_COMMA_FORMATTER)
                    ?: tryParseFormatter(cleaned, MMM_DD_YYYY_SPACE_FORMATTER)
        }
        return localDate?.toEpochDay()
    }

    private fun parseAnyReasonableDate(cleaned: String): LocalDate? {
        return tryParseFormatter(cleaned, ISO_FORMATTER)
            ?: tryParseFormatter(cleaned, YMD_SLASH_FORMATTER)
            ?: tryParseFormatter(cleaned, DMY_SLASH_FORMATTER)
            ?: tryParseFormatter(cleaned, MDY_SLASH_FORMATTER)
            ?: tryParseFormatter(cleaned, DMY_DASH_FORMATTER)
            ?: tryParseFormatter(cleaned, MDY_DASH_FORMATTER)
            ?: tryParseFormatter(cleaned, DMY_DOT_FORMATTER)
            ?: tryParseFormatter(cleaned, DD_MMM_YYYY_SPACE_FORMATTER)
            ?: tryParseFormatter(cleaned, DD_MMM_YYYY_DASH_FORMATTER)
            ?: tryParseFormatter(cleaned, MMM_DD_YYYY_COMMA_FORMATTER)
            ?: tryParseFormatter(cleaned, MMM_DD_YYYY_SPACE_FORMATTER)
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
        if (s.isEmpty()) return null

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
                val debitMinor = if (rawDebit.isBlank()) null else parseRegionalAmount(rawDebit, numberFormat, currency)
                val creditMinor = if (rawCredit.isBlank()) null else parseRegionalAmount(rawCredit, numberFormat, currency)

                if (rawDebit.isNotBlank() && debitMinor == null) {
                    return ResolvedGenericAmountAndFlow(
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Could not parse Debit amount '${rawDebit}'."
                    )
                }
                if (rawCredit.isNotBlank() && creditMinor == null) {
                    return ResolvedGenericAmountAndFlow(
                        flowType = null,
                        positiveAmountMinorUnits = null,
                        errorMessage = "Could not parse Credit amount '${rawCredit}'."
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
                val parsed = if (rawAmount.isNotBlank()) {
                    parseRegionalAmount(rawAmount, numberFormat, currency)
                } else if (rawDebit.isNotBlank()) {
                    parseRegionalAmount(rawDebit, numberFormat, currency)
                } else if (rawCredit.isNotBlank()) {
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
            "expense", "debit", "dr", "outflow", "withdrawal", "payment",
            "paid out", "purchase", "spend", "charge" -> FlowType.EXPENSE
            "income", "credit", "cr", "inflow", "deposit", "paid in",
            "salary", "refund", "receipt" -> FlowType.INCOME
            "transfer", "internal transfer", "internal_transfer", "xfer" -> FlowType.INTERNAL_TRANSFER
            "debt", "debt repayment", "debt principal repayment",
            "debt_principal_repayment", "loan repayment" -> FlowType.DEBT_PRINCIPAL_REPAYMENT
            else -> null
        }
    }
}
