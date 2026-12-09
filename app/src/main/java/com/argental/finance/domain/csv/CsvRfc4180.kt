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

sealed interface CsvParseResult {
    data class Success(val document: CsvDocument) : CsvParseResult
    data class Failure(val message: String) : CsvParseResult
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
        require(delimiter != '"' && delimiter != '\r' && delimiter != '\n') {
            "CSV delimiter cannot be a quote or line terminator."
        }

        val input = if (rawInput.isNotEmpty() && rawInput[0] == UTF8_BOM) {
            rawInput.substring(1)
        } else {
            rawInput
        }

        if (input.isEmpty()) {
            return CsvParseResult.Failure("CSV file is empty.")
        }

        val parsedRows = mutableListOf<CsvParsedRecord>()
        val currentRowFields = mutableListOf<String>()
        val currentField = StringBuilder()

        var state = State.START_OF_FIELD
        var rowStartIndex = 0
        var rowNumber = 1
        var index = 0
        val length = input.length

        fun finishCurrentRow(rowEndExclusive: Int) {
            currentRowFields.add(currentField.toString())
            currentField.setLength(0)
            parsedRows.add(
                CsvParsedRecord(
                    rowNumber = rowNumber,
                    fields = currentRowFields.toList(),
                    rawRowText = input.substring(rowStartIndex, rowEndExclusive)
                )
            )
            currentRowFields.clear()
            rowNumber++
        }

        while (index < length) {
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
                            if (index + 1 < length && input[index + 1] == '\n') {
                                index += 2
                            } else {
                                index++
                            }
                            rowStartIndex = index
                            state = State.START_OF_FIELD
                        }
                        '\n' -> {
                            finishCurrentRow(index)
                            index++
                            rowStartIndex = index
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
                            return CsvParseResult.Failure(
                                "Unexpected quote inside unquoted field at row $rowNumber, column ${currentRowFields.size + 1}."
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
                            if (index + 1 < length && input[index + 1] == '\n') {
                                index += 2
                            } else {
                                index++
                            }
                            rowStartIndex = index
                            state = State.START_OF_FIELD
                        }
                        '\n' -> {
                            finishCurrentRow(index)
                            index++
                            rowStartIndex = index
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
                            if (index + 1 < length && input[index + 1] == '\n') {
                                index += 2
                            } else {
                                index++
                            }
                            rowStartIndex = index
                            state = State.START_OF_FIELD
                        }
                        '\n' -> {
                            finishCurrentRow(index)
                            index++
                            rowStartIndex = index
                            state = State.START_OF_FIELD
                        }
                        else -> {
                            return CsvParseResult.Failure(
                                "Unexpected character '$ch' after closing quote at row $rowNumber, column ${currentRowFields.size + 1}."
                            )
                        }
                    }
                }
            }
        }

        if (state == State.IN_QUOTED_FIELD) {
            return CsvParseResult.Failure(
                "Unclosed quoted field starting before end of file (row $rowNumber, column ${currentRowFields.size + 1})."
            )
        }

        val hasPendingData = currentRowFields.isNotEmpty() ||
            currentField.isNotEmpty() ||
            state == State.AFTER_CLOSING_QUOTE
        if (hasPendingData) {
            finishCurrentRow(length)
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

    fun parseSingleRecord(
        rawRow: String,
        delimiter: Char = ','
    ): List<String>? {
        val result = parse(rawInput = rawRow, delimiter = delimiter) as? CsvParseResult.Success
            ?: return null
        return result.document.headers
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
