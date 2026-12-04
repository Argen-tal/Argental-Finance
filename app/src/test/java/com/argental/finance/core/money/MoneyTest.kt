package com.argental.finance.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {

    @Test
    fun `arithmetic operations preserve exact kobo minor units`() {
        val income = Money.fromMajorUnits(150_000L)
        val expense = Money.fromMinorUnits(42_575L)
        val remaining = income - expense

        assertEquals(14_957_425L, remaining.minorUnits)
        assertEquals(income, remaining + expense)
    }

    @Test(expected = ArithmeticException::class)
    fun `addition overflow throws ArithmeticException instead of wrapping`() {
        Money(Long.MAX_VALUE) + Money(1L)
    }

    @Test
    fun `parseDecimalInput parses valid major and minor amounts`() {
        assertEquals(Money(150_000L), Money.parseDecimalInput("1500"))
        assertEquals(Money(150_050L), Money.parseDecimalInput("1,500.50"))
        assertEquals(Money(150_050L), Money.parseDecimalInput("1500.5"))
        assertEquals(Money(50L), Money.parseDecimalInput(".5"))
        assertEquals(Money(-25_075L), Money.parseDecimalInput("-250.75"))
        assertEquals(Money.ZERO, Money.parseDecimalInput("-0.00"))
    }

    @Test
    fun `parseDecimalInput handles zero-decimal and three-decimal currencies accurately`() {
        assertEquals(Money(1_500L), Money.parseDecimalInput("1,500", SupportedCurrency.JPY))
        assertNull(Money.parseDecimalInput("1500.", SupportedCurrency.JPY))
        assertNull(Money.parseDecimalInput("1500.5", SupportedCurrency.JPY))

        assertEquals(Money(12_345L), Money.parseDecimalInput("12.345", SupportedCurrency.KWD))
        assertEquals(Money(12_300L), Money.parseDecimalInput("12.3", SupportedCurrency.KWD))
        assertNull(Money.parseDecimalInput("12.3456", SupportedCurrency.KWD))
    }

    @Test
    fun `parseDecimalInput rejects invalid or over-precise inputs`() {
        assertNull(Money.parseDecimalInput(""))
        assertNull(Money.parseDecimalInput("   "))
        assertNull(Money.parseDecimalInput("."))
        assertNull(Money.parseDecimalInput("10.123"))
        assertNull(Money.parseDecimalInput("10.1.2"))
        assertNull(Money.parseDecimalInput("10abc"))
    }

    @Test
    fun `sign and comparison helpers work accurately`() {
        val positive = Money(100L)
        val negative = Money(-100L)

        assertTrue(positive.isPositive)
        assertTrue(negative.isNegative)
        assertTrue(Money.ZERO.isZero)
        assertEquals(positive, negative.abs())
        assertTrue(positive > negative)
    }
}
