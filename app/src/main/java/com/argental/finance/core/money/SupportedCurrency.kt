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
    ),
    USD(
        code = "USD",
        symbol = "$",
        displayName = "US Dollar",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    ),
    GBP(
        code = "GBP",
        symbol = "£",
        displayName = "British Pound",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    ),
    EUR(
        code = "EUR",
        symbol = "€",
        displayName = "Euro",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    ),
    GHS(
        code = "GHS",
        symbol = "₵",
        displayName = "Ghanaian Cedi",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    ),
    KES(
        code = "KES",
        symbol = "KSh ",
        displayName = "Kenyan Shilling",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    ),
    ZAR(
        code = "ZAR",
        symbol = "R",
        displayName = "South African Rand",
        decimalPlaces = 2,
        minorUnitsPerMajor = 100L
    ),
    XOF(
        code = "XOF",
        symbol = "CFA ",
        displayName = "West African CFA Franc",
        decimalPlaces = 0,
        minorUnitsPerMajor = 1L
    ),
    JPY(
        code = "JPY",
        symbol = "¥",
        displayName = "Japanese Yen",
        decimalPlaces = 0,
        minorUnitsPerMajor = 1L
    ),
    KWD(
        code = "KWD",
        symbol = "KD ",
        displayName = "Kuwaiti Dinar",
        decimalPlaces = 3,
        minorUnitsPerMajor = 1000L
    );

    companion object {
        val DEFAULT: SupportedCurrency = NGN

        fun fromCode(code: String): SupportedCurrency {
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported currency code: $code")
        }

        fun fromCodeOrDefault(code: String?): SupportedCurrency {
            if (code.isNullOrBlank()) return DEFAULT
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: DEFAULT
        }
    }
}
