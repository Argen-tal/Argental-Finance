package com.argental.finance.ui.screens.quickadd

import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MinorUnitKeypadInputTest {

    @Test
    fun `two-decimal currency NGN allows up to two decimals and rejects third digit without truncation`() {
        var input = ""
        input = MinorUnitKeypadInput.appendDigit(input, '1', SupportedCurrency.NGN).value
        input = MinorUnitKeypadInput.appendDigit(input, '5', SupportedCurrency.NGN).value
        input = MinorUnitKeypadInput.appendDigit(input, '0', SupportedCurrency.NGN).value
        input = MinorUnitKeypadInput.appendDecimalPoint(input, SupportedCurrency.NGN).value
        input = MinorUnitKeypadInput.appendDigit(input, '2', SupportedCurrency.NGN).value
        input = MinorUnitKeypadInput.appendDigit(input, '5', SupportedCurrency.NGN).value

        assertEquals("150.25", input)
        assertEquals(Money(15_025L), MinorUnitKeypadInput.parseToMoneyOrNull(input, SupportedCurrency.NGN))
        assertEquals("₦150.25", MinorUnitKeypadInput.formatDisplay(input, SupportedCurrency.NGN))

        val rejected = MinorUnitKeypadInput.appendDigit(input, '9', SupportedCurrency.NGN)
        assertTrue(rejected.wasRejected)
        assertEquals("150.25", rejected.value)
    }

    @Test
    fun `zero-decimal currency JPY rejects decimal point and keeps integer minor units`() {
        var input = ""
        input = MinorUnitKeypadInput.appendDigit(input, '2', SupportedCurrency.JPY).value
        input = MinorUnitKeypadInput.appendDigit(input, '5', SupportedCurrency.JPY).value
        input = MinorUnitKeypadInput.appendDigit(input, '0', SupportedCurrency.JPY).value
        input = MinorUnitKeypadInput.appendDigit(input, '0', SupportedCurrency.JPY).value

        val decimalAttempt = MinorUnitKeypadInput.appendDecimalPoint(input, SupportedCurrency.JPY)
        assertTrue(decimalAttempt.wasRejected)
        assertEquals("2500", decimalAttempt.value)
        assertEquals(Money(2500L), MinorUnitKeypadInput.parseToMoneyOrNull(input, SupportedCurrency.JPY))
        assertEquals("¥2,500", MinorUnitKeypadInput.formatDisplay(input, SupportedCurrency.JPY))
    }

    @Test
    fun `three-decimal currency KWD allows three decimal digits and rejects fourth`() {
        var input = ""
        input = MinorUnitKeypadInput.appendDigit(input, '1', SupportedCurrency.KWD).value
        input = MinorUnitKeypadInput.appendDecimalPoint(input, SupportedCurrency.KWD).value
        input = MinorUnitKeypadInput.appendDigit(input, '2', SupportedCurrency.KWD).value
        input = MinorUnitKeypadInput.appendDigit(input, '3', SupportedCurrency.KWD).value
        val third = MinorUnitKeypadInput.appendDigit(input, '4', SupportedCurrency.KWD)
        assertFalse(third.wasRejected)
        assertEquals("1.234", third.value)
        assertEquals(Money(1234L), MinorUnitKeypadInput.parseToMoneyOrNull(third.value, SupportedCurrency.KWD))

        val fourth = MinorUnitKeypadInput.appendDigit(third.value, '5', SupportedCurrency.KWD)
        assertTrue(fourth.wasRejected)
        assertEquals("1.234", fourth.value)
    }

    @Test
    fun `empty and decimal prefix behave cleanly`() {
        assertNull(MinorUnitKeypadInput.parseToMoneyOrNull("", SupportedCurrency.USD))
        assertEquals("$0.00", MinorUnitKeypadInput.formatDisplay("", SupportedCurrency.USD))

        val dotFirst = MinorUnitKeypadInput.appendDecimalPoint("", SupportedCurrency.USD)
        assertFalse(dotFirst.wasRejected)
        assertEquals("0.", dotFirst.value)

        val secondDot = MinorUnitKeypadInput.appendDecimalPoint(dotFirst.value, SupportedCurrency.USD)
        assertTrue(secondDot.wasRejected)
        assertEquals("0.", secondDot.value)

        assertEquals("0", MinorUnitKeypadInput.backspace(dotFirst.value))
        assertEquals("", MinorUnitKeypadInput.clear())
    }
}
