package com.argental.finance.ui.screens.quickadd

import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency

data class KeypadMutationResult(
    val value: String,
    val wasRejected: Boolean = false,
    val rejectionMessage: String? = null
)

object MinorUnitKeypadInput {

    private const val MAX_MAJOR_DIGITS = 12

    fun appendDigit(
        current: String,
        digit: Char,
        currency: SupportedCurrency
    ): KeypadMutationResult {
        if (digit !in '0'..'9') {
            return KeypadMutationResult(
                value = current,
                wasRejected = true,
                rejectionMessage = "Only numeric digits are allowed."
            )
        }

        val dotIndex = current.indexOf('.')
        if (dotIndex >= 0) {
            if (currency.decimalPlaces == 0) {
                return KeypadMutationResult(
                    value = current,
                    wasRejected = true,
                    rejectionMessage = "${currency.code} does not use decimal places."
                )
            }
            val fractionPart = current.substring(dotIndex + 1)
            if (fractionPart.length >= currency.decimalPlaces) {
                return KeypadMutationResult(
                    value = current,
                    wasRejected = true,
                    rejectionMessage = "${currency.code} supports at most ${currency.decimalPlaces} decimal places."
                )
            }
            return KeypadMutationResult(value = current + digit)
        }

        if (current == "0") {
            return KeypadMutationResult(value = digit.toString())
        }

        if (current.length >= MAX_MAJOR_DIGITS) {
            return KeypadMutationResult(
                value = current,
                wasRejected = true,
                rejectionMessage = "Maximum supported amount length reached."
            )
        }

        return KeypadMutationResult(value = current + digit)
    }

    fun appendDecimalPoint(
        current: String,
        currency: SupportedCurrency
    ): KeypadMutationResult {
        if (currency.decimalPlaces == 0) {
            return KeypadMutationResult(
                value = current,
                wasRejected = true,
                rejectionMessage = "${currency.code} does not support decimal places."
            )
        }
        if (current.contains('.')) {
            return KeypadMutationResult(
                value = current,
                wasRejected = true,
                rejectionMessage = "Amount already contains a decimal point."
            )
        }
        val next = if (current.isEmpty()) "0." else "$current."
        return KeypadMutationResult(value = next)
    }

    fun backspace(current: String): String {
        return if (current.isEmpty()) "" else current.dropLast(1)
    }

    fun clear(): String = ""

    fun fromMoney(
        money: Money,
        currency: SupportedCurrency
    ): String {
        val absMinor = if (money.minorUnits < 0L) {
            java.lang.Math.negateExact(money.minorUnits)
        } else {
            money.minorUnits
        }
        if (absMinor == 0L) return ""
        if (currency.decimalPlaces == 0) return absMinor.toString()

        val major = absMinor / currency.minorUnitsPerMajor
        val minor = absMinor % currency.minorUnitsPerMajor
        return if (minor == 0L) {
            major.toString()
        } else {
            val paddedMinor = minor.toString().padStart(currency.decimalPlaces, '0')
            "$major.$paddedMinor"
        }
    }

    fun parseToMoneyOrNull(
        rawInput: String,
        currency: SupportedCurrency
    ): Money? {
        if (rawInput.isEmpty()) return null
        return Money.parseDecimalInput(rawInput, currency)
    }

    fun formatDisplay(
        rawInput: String,
        currency: SupportedCurrency
    ): String {
        if (rawInput.isEmpty()) {
            return when (currency.decimalPlaces) {
                0 -> "${currency.symbol}0"
                else -> "${currency.symbol}0.${"0".repeat(currency.decimalPlaces)}"
            }
        }

        val dotIndex = rawInput.indexOf('.')
        val integerPart = if (dotIndex >= 0) rawInput.substring(0, dotIndex) else rawInput
        val groupedInteger = groupWithCommas(integerPart.ifEmpty { "0" })

        return if (dotIndex >= 0) {
            val fractionPart = rawInput.substring(dotIndex + 1)
            "${currency.symbol}$groupedInteger.$fractionPart"
        } else {
            "${currency.symbol}$groupedInteger"
        }
    }

    private fun groupWithCommas(digits: String): String {
        if (digits.length <= 3) return digits
        val builder = StringBuilder(digits.length + digits.length / 3)
        var count = 0
        for (i in digits.length - 1 downTo 0) {
            if (count > 0 && count % 3 == 0) {
                builder.append(',')
            }
            builder.append(digits[i])
            count++
        }
        return builder.reverse().toString()
    }
}
