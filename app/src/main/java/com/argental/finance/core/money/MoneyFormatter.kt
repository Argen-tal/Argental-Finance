package com.argental.finance.core.money

import java.math.BigInteger

object MoneyFormatter {

    fun format(
        money: Money,
        currency: SupportedCurrency = SupportedCurrency.DEFAULT,
        omitZeroDecimals: Boolean = false,
        showPlusSign: Boolean = false
    ): String {
        val signPrefix = when {
            money.minorUnits < 0L -> "-"
            showPlusSign && money.minorUnits > 0L -> "+"
            else -> ""
        }

        val formattedNumber = formatUnsigned(
            minorUnits = money.minorUnits,
            currency = currency,
            omitZeroDecimals = omitZeroDecimals
        )

        return "$signPrefix${currency.symbol}$formattedNumber"
    }

    fun formatPlain(
        money: Money,
        currency: SupportedCurrency = SupportedCurrency.DEFAULT,
        omitZeroDecimals: Boolean = false
    ): String {
        val signPrefix = if (money.minorUnits < 0L) "-" else ""
        val formattedNumber = formatUnsigned(
            minorUnits = money.minorUnits,
            currency = currency,
            omitZeroDecimals = omitZeroDecimals
        )
        return "$signPrefix$formattedNumber"
    }

    private fun formatUnsigned(
        minorUnits: Long,
        currency: SupportedCurrency,
        omitZeroDecimals: Boolean
    ): String {
        val divisor = BigInteger.valueOf(currency.minorUnitsPerMajor)
        val absValue = BigInteger.valueOf(minorUnits).abs()
        val (majorPart, minorPart) = absValue.divideAndRemainder(divisor)

        val groupedMajor = groupThousands(majorPart.toString())

        if (currency.decimalPlaces == 0) {
            return groupedMajor
        }

        val hasZeroMinor = minorPart == BigInteger.ZERO
        if (omitZeroDecimals && hasZeroMinor) {
            return groupedMajor
        }

        val paddedMinor = minorPart.toString().padStart(currency.decimalPlaces, '0')
        return "$groupedMajor.$paddedMinor"
    }

    private fun groupThousands(digits: String): String {
        if (digits.length <= 3) return digits
        val sb = StringBuilder(digits.length + digits.length / 3)
        var count = 0
        for (i in digits.length - 1 downTo 0) {
            if (count > 0 && count % 3 == 0) {
                sb.append(',')
            }
            sb.append(digits[i])
            count++
        }
        return sb.reverse().toString()
    }
}
