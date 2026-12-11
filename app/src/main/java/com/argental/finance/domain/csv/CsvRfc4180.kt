package com.argental.finance.domain.csv

data class CsvParsedRecord(
    val rowNumber: Int,
    val fields: List<String>,
    val rawRowText: String
)

data class CsvDocument(
    val headers: List<String>,
    val headerRawRowText: String,
    val records: List<CsvParsedRecord>
)

data class CsvRawDocument(
    val records: List<CsvParsedRecord>
)

sealed interface CsvParseResult {
    data class Success(val document: CsvDocument) : CsvParseResult
    data class Failure(val message: String) : CsvParseResult
}

sealed interface CsvRawParseResult {
    data class Success(val document: CsvRawDocument) : CsvRawParseResult
    data class Failure(val message: String) : CsvRawParseResult
}

object CsvRfc4180Parser {

    private const val UTF8_BOM: Char = '\uFEFF'

    private enum class State {
        START_OF_FIELD,
        IN_UNQUOTED_FIELD,
        IN_QUOTED_FIELD,
        AFTER_CLOSING_QUOTE
    }

    fun parse(
        rawInput: String,
        delimiter: Char = ','
    ): CsvParseResult {
        val rawResult = parseAllRecords(rawInput = rawInput, delimiter = delimiter)
        val parsedRows = when (rawResult) {
            is CsvRawParseResult.Success -> rawResult.document.records
            is CsvRawParseResult.Failure -> return CsvParseResult.Failure(rawResult.message)
        }

        if (parsedRows.isEmpty()) {
            return CsvParseResult.Failure("CSV file does not contain a header row.")
        }

        val headerRecord = parsedRows.first()
        if (headerRecord.fields.all { it.isBlank() }) {
            return CsvParseResult.Failure("CSV header row cannot be blank.")
        }

        return CsvParseResult.Success(
            CsvDocument(
                headers = headerRecord.fields,
                headerRawRowText = headerRecord.rawRowText,
                records = parsedRows.drop(1)
            )
        )
    }

    fun parseAllRecords(
        rawInput: String,
        delimiter: Char = ',',
        maxRecords: Int = Int.MAX_VALUE
    ): CsvRawParseResult {
        require(delimiter != '"' && delimiter != '\r' && delimiter != '\n') {
            "CSV delimiter cannot be a quote or line terminator."
        }
        require(maxRecords > 0) { "maxRecords must be positive." }

        val input = if (rawInput.isNotEmpty() && rawInput[0] == UTF8_BOM) {
            rawInput.substring(1)
        } else {
            rawInput
        }

        if (input.isEmpty()) {
            return CsvRawParseResult.Failure("CSV file is empty.")
        }

        val parsedRows = mutableListOf<CsvParsedRecord>()
        val currentRowFields = mutableListOf<String>()
        val currentField = StringBuilder()

        var state = State.START_OF_FIELD
        var rowStartIndex = 0
        var physicalLineNumber = 1
        var recordStartLineNumber = 1
        var index = 0
        val length = input.length

        fun finishCurrentRow(rowEndExclusive: Int) {
            currentRowFields.add(currentField.toString())
            currentField.setLength(0)
            parsedRows.add(
                CsvParsedRecord(
                    rowNumber = recordStartLineNumber,
                    fields = currentRowFields.toList(),
                    rawRowText = input.substring(rowStartIndex, rowEndExclusive)
                )
            )
            currentRowFields.clear()
        }

        while (index < length && parsedRows.size < maxRecords) {
            val ch = input[index]
            when (state) {
                State.START_OF_FIELD -> {
                    when (ch) {
                        '"' -> {
                            state = State.IN_QUOTED_FIELD
                            index++
                        }
                        delimiter -> {
                            currentRowFields.add("")
                            state = State.START_OF_FIELD
                            index++
                        }
                        '\r' -> {
                            finishCurrentRow(index)
                            physicalLineNumber++
                            if (index + 1 < length && input[index + 1] == '\n') {
                                index += 2
                            } else {
                                index++
                            }
                            rowStartIndex = index
                            recordStartLineNumber = physicalLineNumber
                            state = State.START_OF_FIELD
                        }
                        '\n' -> {
                            finishCurrentRow(index)
                            physicalLineNumber++
                            index++
                            rowStartIndex = index
                            recordStartLineNumber = physicalLineNumber
                            state = State.START_OF_FIELD
                        }
                        else -> {
                            currentField.append(ch)
                            state = State.IN_UNQUOTED_FIELD
                            index++
                        }
                    }
                }

                State.IN_UNQUOTED_FIELD -> {
                    when (ch) {
                        '"' -> {
                            return CsvRawParseResult.Failure(
                                "Unexpected quote inside unquoted field at row $recordStartLineNumber, column ${currentRowFields.size + 1}."
                            )
                        }
                        delimiter -> {
                            currentRowFields.add(currentField.toString())
                            currentField.setLength(0)
                            state = State.START_OF_FIELD
                            index++
                        }
                        '\r' -> {
                            finishCurrentRow(index)
                            physicalLineNumber++
                            if (index + 1 < length && input[index + 1] == '\n') {
                                index += 2
                            } else {
                                index++
                            }
                            rowStartIndex = index
                            recordStartLineNumber = physicalLineNumber
                            state = State.START_OF_FIELD
                        }
                        '\n' -> {
                            finishCurrentRow(index)
                            physicalLineNumber++
                            index++
                            rowStartIndex = index
                            recordStartLineNumber = physicalLineNumber
                            state = State.START_OF_FIELD
                        }
                        else -> {
                            currentField.append(ch)
                            index++
                        }
                    }
                }

                State.IN_QUOTED_FIELD -> {
                    if (ch == '"') {
                        if (index + 1 < length && input[index + 1] == '"') {
                            currentField.append('"')
                            index += 2
                        } else {
                            state = State.AFTER_CLOSING_QUOTE
                            index++
                        }
                    } else {
                        if (ch == '\n' || (ch == '\r' && (index + 1 >= length || input[index + 1] != '\n'))) {
                            physicalLineNumber++
                        }
                        currentField.append(ch)
                        index++
                    }
                }

                State.AFTER_CLOSING_QUOTE -> {
                    when (ch) {
                        delimiter -> {
                            currentRowFields.add(currentField.toString())
                            currentField.setLength(0)
                            state = State.START_OF_FIELD
                            index++
                        }
                        '\r' -> {
                            finishCurrentRow(index)
                            physicalLineNumber++
                            if (index + 1 < length && input[index + 1] == '\n') {
                                index += 2
                            } else {
                                index++
                            }
                            rowStartIndex = index
                            recordStartLineNumber = physicalLineNumber
                            state = State.START_OF_FIELD
                        }
                        '\n' -> {
                            finishCurrentRow(index)
                            physicalLineNumber++
                            index++
                            rowStartIndex = index
                            recordStartLineNumber = physicalLineNumber
                            state = State.START_OF_FIELD
                        }
                        else -> {
                            return CsvRawParseResult.Failure(
                                "Unexpected character '$ch' after closing quote at row $recordStartLineNumber, column ${currentRowFields.size + 1}."
                            )
                        }
                    }
                }
            }
        }

        if (parsedRows.size < maxRecords) {
            if (state == State.IN_QUOTED_FIELD) {
                return CsvRawParseResult.Failure(
                    "Unclosed quoted field starting before end of file (row $recordStartLineNumber, column ${currentRowFields.size + 1})."
                )
            }

            val hasPendingData = currentRowFields.isNotEmpty() ||
                currentField.isNotEmpty() ||
                state == State.AFTER_CLOSING_QUOTE
            if (hasPendingData) {
                finishCurrentRow(length)
            }
        }

        if (parsedRows.isEmpty()) {
            return CsvRawParseResult.Failure("CSV file does not contain any records.")
        }

        return CsvRawParseResult.Success(CsvRawDocument(records = parsedRows))
    }

    fun parseSingleRecord(
        rawRow: String,
        delimiter: Char = ','
    ): List<String>? {
        val result = parseAllRecords(rawInput = rawRow, delimiter = delimiter, maxRecords = 2)
            as? CsvRawParseResult.Success ?: return null
        return result.document.records.firstOrNull()?.fields
    }
}

object CsvRfc4180Writer {

    private const val CRLF = "\r\n"

    fun write(
        headers: List<String>,
        rows: List<List<String>>,
        delimiter: Char = ','
    ): String {
        val out = StringBuilder()
        appendRow(out, headers, delimiter)
        for (row in rows) {
            out.append(CRLF)
            appendRow(out, row, delimiter)
        }
        out.append(CRLF)
        return out.toString()
    }

    fun encodeRow(
        fields: List<String>,
        delimiter: Char = ','
    ): String {
        val out = StringBuilder()
        appendRow(out, fields, delimiter)
        return out.toString()
    }

    fun escapeField(
        value: String,
        delimiter: Char = ','
    ): String {
        val needsQuoting = value.indexOf(delimiter) >= 0 ||
            value.indexOf('"') >= 0 ||
            value.indexOf('\r') >= 0 ||
            value.indexOf('\n') >= 0
        if (!needsQuoting) {
            return value
        }
        val escaped = StringBuilder(value.length + 4)
        escaped.append('"')
        for (ch in value) {
            if (ch == '"') {
                escaped.append("\"\"")
            } else {
                escaped.append(ch)
            }
        }
        escaped.append('"')
        return escaped.toString()
    }

    private fun appendRow(
        out: StringBuilder,
        fields: List<String>,
        delimiter: Char
    ) {
        fields.forEachIndexed { idx, field ->
            if (idx > 0) {
                out.append(delimiter)
            }
            out.append(escapeField(field, delimiter))
        }
    }
}
