package com.argental.finance.core.money

enum class SupportedCurrency(
    val code: String,
    val symbol: String,
    val displayName: String,
    val decimalPlaces: Int,
    val minorUnitsPerMajor: Long
) {
    NGN(
        code = "NGN",
        symbol = "₦",
        displayName = "Nigerian Naira",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    );

    companion object {
        val DEFAULT: SupportedCurrency = NGN

        fun fromCode(code: String): SupportedCurrency {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported currency code: $code")
        }
    }
}
