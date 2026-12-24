package com.balancesentinel.app.data.conversion

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.balancesentinel.app.data.fx.CurrencyConversionPrefs
import com.balancesentinel.app.data.local.WalletDatabase
import com.balancesentinel.app.data.local.createWalletTestDatabase
import com.balancesentinel.app.data.local.settings.AccountAlertSettingEntity
import com.balancesentinel.app.data.local.settings.NotificationWalletSelectionEntity
import com.balancesentinel.app.data.local.testAccount
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
class AccountConversionRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db: WalletDatabase = createWalletTestDatabase()
    private val ratePrefs = CurrencyConversionPrefs(context)
    private val repository = AccountConversionRepository(db, ratePrefs)

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedAccountAndSettings() {
        db.accountDao().insertCreate(testAccount("a1"))
        db.settingsDao().replaceAccountAlertSettings(
            listOf(AccountAlertSettingEntity("a1", "USD", balanceAlertEnabled = true, changeAlertEnabled = false))
        )
        db.settingsDao().replaceNotificationSelections(
            listOf(NotificationWalletSelectionEntity("a1", "USD", displayOrder = 3))
        )
    }

    @Test
    fun `enable requires a cached rate`() = runTest {
        db.accountDao().insertCreate(testAccount("a1"))
        val noRate = AccountConversionRepository(
            db,
            ratePrefs,
            object : com.balancesentinel.app.data.fx.ExchangeRateFetcher(ratePrefs) {
                override suspend fun refreshIfNeeded(now: Long): com.balancesentinel.app.data.fx.ConversionRate? = null
            }
        )
        val result = noRate.enable("a1", "USD", "CNY")
        assertTrue(result is ConversionToggleResult.MissingRate)
        assertNull(db.accountConversionIntervalDao().activeForAccount("a1"))
    }

    @Test
    fun `enable creates active interval and migrates settings to target currency`() = runTest {
        seedAccountAndSettings()
        ratePrefs.saveOnlineRate(BigDecimal("7.0"), "2026-12-20")

        val result = repository.enable("a1", "USD", "CNY")
        assertTrue(result is ConversionToggleResult.Enabled)

        val active = db.accountConversionIntervalDao().activeForAccount("a1")
        assertNotNull(active)
        assertEquals("USD", active!!.sourceCurrency)
        assertEquals("CNY", active.targetCurrency)

        val alerts = db.settingsDao().getAccountAlertSettings().filter { it.accountId == "a1" }
        assertEquals(1, alerts.size)
        assertEquals("CNY", alerts.single().currency)
        assertTrue(alerts.single().balanceAlertEnabled)

        val selections = db.settingsDao().getNotificationSelections().filter { it.accountId == "a1" }
        assertEquals(1, selections.size)
        assertEquals("CNY", selections.single().currency)
        assertEquals(3, selections.single().displayOrder)
    }

    @Test
    fun `disable freezes interval and migrates settings back to source currency`() = runTest {
        seedAccountAndSettings()
        ratePrefs.saveOnlineRate(BigDecimal("7.0"), "2026-12-20")
        repository.enable("a1", "USD", "CNY")

        val result = repository.disable("a1")
        assertTrue(result is ConversionToggleResult.Disabled)

        assertNull(db.accountConversionIntervalDao().activeForAccount("a1"))
        val intervals = db.accountConversionIntervalDao().forAccount("a1")
        assertEquals(1, intervals.size)
        assertNotNull(intervals.single().frozenAt)

        val alerts = db.settingsDao().getAccountAlertSettings().filter { it.accountId == "a1" }
        assertEquals("USD", alerts.single().currency)
        val selections = db.settingsDao().getNotificationSelections().filter { it.accountId == "a1" }
        assertEquals("USD", selections.single().currency)
    }

    @Test
    fun `enable rejects unsupported currency pair`() = runTest {
        db.accountDao().insertCreate(testAccount("a1"))
        ratePrefs.saveOnlineRate(BigDecimal("7.0"), "2026-12-20")
        val result = repository.enable("a1", "CNY", "EUR")
        assertTrue(result is ConversionToggleResult.UnsupportedCurrency)
    }
}