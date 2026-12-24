package com.balancesentinel.app.data.fx

import android.content.Context
import android.content.SharedPreferences
import java.math.BigDecimal

/**
 * 汇率缓存（每日一份）。放在独立 SharedPreferences，不随 Room 结构走。
 *
 * - 在线汇率：每天最多拉取一次，记录 [rateDate]（业务日期）与 [lastFetchDay]（本地日期键）。
 * - 手动汇率：用户手动指定时以手动值为准，[rateDate] 记为 "manual"。
 */
class CurrencyConversionPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("currency_conversion", Context.MODE_PRIVATE)

    fun cachedRate(): ConversionRate? {
        val value = prefs.getString(KEY_RATE, null) ?: return null
        val rate = value.toBigDecimalOrNull() ?: return null
        val date = prefs.getString(KEY_RATE_DATE, null) ?: return null
        if (rate.signum() <= 0) return null
        return ConversionRate(rate, date, prefs.getLong(KEY_FETCHED_AT, 0L))
    }

    fun lastFetchDay(): String? = prefs.getString(KEY_LAST_FETCH_DAY, null)

    fun shouldFetch(now: Long = System.currentTimeMillis()): Boolean =
        lastFetchDay() != ConversionRate.dayKey(now)

    fun saveOnlineRate(rate: BigDecimal, rateDate: String, now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_RATE, rate.toPlainString())
            .putString(KEY_RATE_DATE, rateDate)
            .putLong(KEY_FETCHED_AT, now)
            .putString(KEY_LAST_FETCH_DAY, ConversionRate.dayKey(now))
            .putBoolean(KEY_MANUAL, false)
            .apply()
    }

    fun saveManualRate(rate: BigDecimal, now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_RATE, rate.toPlainString())
            .putString(KEY_RATE_DATE, "manual")
            .putLong(KEY_FETCHED_AT, now)
            .putBoolean(KEY_MANUAL, true)
            .apply()
    }

    fun isManual(): Boolean = prefs.getBoolean(KEY_MANUAL, false)

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_RATE = "rate_usd_cny"
        const val KEY_RATE_DATE = "rate_date"
        const val KEY_FETCHED_AT = "fetched_at"
        const val KEY_LAST_FETCH_DAY = "last_fetch_day"
        const val KEY_MANUAL = "manual"
    }
}