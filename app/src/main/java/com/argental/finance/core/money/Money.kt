package com.argental.finance.core.money

@JvmInline
value class Money(val minorUnits: Long) : Comparable<Money> {

    val isZero: Boolean
        get() = minorUnits == 0L

    val isPositive: Boolean
        get() = minorUnits > 0L

    val isNegative: Boolean
        get() = minorUnits < 0L

    operator fun plus(other: Money): Money {
        return Money(java.lang.Math.addExact(minorUnits, other.minorUnits))
    }

    operator fun minus(other: Money): Money {
        return Money(java.lang.Math.subtractExact(minorUnits, other.minorUnits))
    }

    operator fun unaryMinus(): Money {
        return Money(java.lang.Math.negateExact(minorUnits))
    }

    fun abs(): Money {
        return if (minorUnits < 0L) Money(java.lang.Math.negateExact(minorUnits)) else this
    }

    override fun compareTo(other: Money): Int {
        return minorUnits.compareTo(other.minorUnits)
    }

    companion object {
        val ZERO: Money = Money(0L)

        fun fromMinorUnits(minorUnits: Long): Money = Money(minorUnits)

        fun fromMajorUnits(
            majorUnits: Long,
            currency: SupportedCurrency = SupportedCurrency.DEFAULT
        ): Money {
            return Money(java.lang.Math.multiplyExact(majorUnits, currency.minorUnitsPerMajor))
        }

        fun parseDecimalInput(
            rawInput: String,
            currency: SupportedCurrency = SupportedCurrency.DEFAULT
        ): Money? {
            val trimmed = rawInput.trim().replace(",", "")
            if (trimmed.isEmpty()) return null

            val isNegative = trimmed.startsWith("-")
            val unsigned = when {
                trimmed.startsWith("-") || trimmed.startsWith("+") -> trimmed.substring(1)
                else -> trimmed
            }
            if (unsigned.isEmpty()) return null

            if (currency.decimalPlaces == 0 && unsigned.contains('.')) return null

            val parts = unsigned.split('.')
            if (parts.size > 2) return null

            val majorPart = parts[0]
            val minorPart = if (parts.size == 2) parts[1] else ""

            if (majorPart.isEmpty() && minorPart.isEmpty()) return null
            if (!majorPart.all { it in '0'..'9' }) return null
            if (!minorPart.all { it in '0'..'9' }) return null
            if (minorPart.length > currency.decimalPlaces) return null

            return try {
                val major = if (majorPart.isEmpty()) 0L else majorPart.toLong()
                val paddedMinor = minorPart.padEnd(currency.decimalPlaces, '0')
                val minor = if (paddedMinor.isEmpty()) 0L else paddedMinor.toLong()
                val totalMinor = java.lang.Math.addExact(
                    java.lang.Math.multiplyExact(major, currency.minorUnitsPerMajor),
                    minor
                )
                if (totalMinor == 0L) {
                    ZERO
                } else if (isNegative) {
                    Money(java.lang.Math.negateExact(totalMinor))
                } else {
                    Money(totalMinor)
                }
            } catch (_: NumberFormatException) {
                null
            } catch (_: ArithmeticException) {
                null
            }
        }
    }
}
