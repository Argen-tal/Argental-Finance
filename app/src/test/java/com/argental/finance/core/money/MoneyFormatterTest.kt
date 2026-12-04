package com.argental.finance.core.money

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyFormatterTest {

    @Test
    fun `formats zero positive and negative NGN amounts accurately`() {
        assertEquals("₦0.00", MoneyFormatter.format(Money.ZERO))
        assertEquals("₦1,500.00", MoneyFormatter.format(Money(150_000L)))
        assertEquals("₦1,250,000.75", MoneyFormatter.format(Money(125_000_075L)))
        assertEquals("-₦250.50", MoneyFormatter.format(Money(-25_050L)))
    }

    @Test
    fun `formats zero-decimal and three-decimal currencies accurately`() {
        assertEquals("¥1,500", MoneyFormatter.format(Money(1_500L), SupportedCurrency.JPY))
        assertEquals("-¥500", MoneyFormatter.format(Money(-500L), SupportedCurrency.JPY))
        assertEquals("CFA 25,000", MoneyFormatter.format(Money(25_000L), SupportedCurrency.XOF))

        assertEquals("KD 12.345", MoneyFormatter.format(Money(12_345L), SupportedCurrency.KWD))
        assertEquals("KD 12.050", MoneyFormatter.format(Money(12_050L), SupportedCurrency.KWD))
        assertEquals("KD 12", MoneyFormatter.format(Money(12_000L), SupportedCurrency.KWD, omitZeroDecimals = true))
    }

    @Test
    fun `supports explicit plus sign when requested`() {
        assertEquals("+₦500.00", MoneyFormatter.format(Money(50_000L), showPlusSign = true))
        assertEquals("₦0.00", MoneyFormatter.format(Money.ZERO, showPlusSign = true))
        assertEquals("-₦500.00", MoneyFormatter.format(Money(-50_000L), showPlusSign = true))
    }

    @Test
    fun `omitZeroDecimals hides trailing kobo only when kobo is zero`() {
        assertEquals("₦1,500", MoneyFormatter.format(Money(150_000L), omitZeroDecimals = true))
        assertEquals("₦1,500.05", MoneyFormatter.format(Money(150_005L), omitZeroDecimals = true))
    }

    @Test
    fun `formatPlain omits currency symbol while preserving grouping and decimals`() {
        assertEquals("1,500.50", MoneyFormatter.formatPlain(Money(150_050L)))
        assertEquals("-250.00", MoneyFormatter.formatPlain(Money(-25_000L)))
    }
}
