package com.balancesentinel.app.data.fx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ConversionRateTest {

    private val rate = ConversionRate(BigDecimal("7.0"), "2026-12-20", 1L)

    @Test
    fun `usd to cny multiplies and rounds to cents`() {
        assertEquals(70.0, rate.convert(10.0, "USD", "CNY"), 0.0001)
        assertEquals(70.06, rate.convert(10.0085, "USD", "CNY"), 0.0001)
    }

    @Test
    fun `cny to usd divides and rounds to cents`() {
        assertEquals(10.0, rate.convert(70.0, "CNY", "USD"), 0.0001)
    }

    @Test
    fun `same currency returns amount unchanged`() {
        assertEquals(12.34, rate.convert(12.34, "USD", "USD"), 0.0)
    }

    @Test
    fun `otherCurrency maps only fiat pair`() {
        assertEquals("USD", ConversionRate.otherCurrency("CNY"))
        assertEquals("CNY", ConversionRate.otherCurrency("usd"))
        assertNull(ConversionRate.otherCurrency("Token"))
        assertNull(ConversionRate.otherCurrency("%"))
    }

    @Test
    fun `isFiat accepts only cny and usd`() {
        assertTrue(ConversionRate.isFiat("CNY"))
        assertTrue(ConversionRate.isFiat("usd"))
        assertFalse(ConversionRate.isFiat("Token"))
        assertFalse(ConversionRate.isFiat("%"))
    }

    @Test
    fun `parse frankfurter extracts rate and date`() {
        val parsed = ReferenceExchangeRate.parseFrankfurter(
            """{"base":"USD","date":"2026-12-20","rates":{"CNY":7.1234}}"""
        )
        assertEquals("2026-12-20", parsed?.rateDate)
        assertEquals(0, BigDecimal("7.1234").compareTo(parsed?.usdToCny))
    }

    @Test
    fun `parse frankfurter rejects malformed or missing cny`() {
        assertNull(ReferenceExchangeRate.parseFrankfurter("not json"))
        assertNull(ReferenceExchangeRate.parseFrankfurter("""{"base":"USD","date":"2026-12-20","rates":{"EUR":1.1}}"""))
    }

    @Test
    fun `parse manual validates range`() {
        assertEquals(0, BigDecimal("7.1").compareTo(ReferenceExchangeRate.parseManual(" 7.1 ")))
        assertNull(ReferenceExchangeRate.parseManual("0.5"))
        assertNull(ReferenceExchangeRate.parseManual("100"))
        assertNull(ReferenceExchangeRate.parseManual("abc"))
    }
}