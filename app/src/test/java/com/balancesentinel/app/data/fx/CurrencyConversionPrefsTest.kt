package com.balancesentinel.app.data.fx

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
class CurrencyConversionPrefsTest {

    private fun prefs(): CurrencyConversionPrefs =
        CurrencyConversionPrefs(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun `online rate round trips and blocks same-day refetch`() {
        val prefs = prefs()
        val now = System.currentTimeMillis()
        prefs.saveOnlineRate(BigDecimal("7.2"), "2026-12-20", now)

        val cached = prefs.cachedRate()
        assertEquals(0, BigDecimal("7.2").compareTo(cached?.usdToCny))
        assertEquals("2026-12-20", cached?.rateDate)
        assertFalse(prefs.isManual())
        assertFalse(prefs.shouldFetch(now))
        assertTrue(prefs.shouldFetch(now + 24 * 3600_000L))
    }

    @Test
    fun `manual rate overrides and is marked manual`() {
        val prefs = prefs()
        prefs.saveManualRate(BigDecimal("6.9"))
        assertTrue(prefs.isManual())
        assertEquals(0, BigDecimal("6.9").compareTo(prefs.cachedRate()?.usdToCny))
        assertEquals("manual", prefs.cachedRate()?.rateDate)
    }

    @Test
    fun `clear removes cached rate`() {
        val prefs = prefs()
        prefs.saveOnlineRate(BigDecimal("7.1"), "2026-12-20")
        prefs.clear()
        assertNull(prefs.cachedRate())
    }
}