package com.balancesentinel.app.data.fx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 在线参考汇率拉取（每日一次）。失败时回退到已缓存汇率。
 *
 * 只走系统 CA 的第三方域名，不涉及 api.deepseek.com 的证书固定。
 */
open class ExchangeRateFetcher(
    private val prefs: CurrencyConversionPrefs,
    private val client: OkHttpClient = defaultClient()
) {

    open suspend fun refreshIfNeeded(now: Long = System.currentTimeMillis()): ConversionRate? =
        withContext(Dispatchers.IO) {
            if (prefs.isManual()) return@withContext prefs.cachedRate()
            if (!prefs.shouldFetch(now)) return@withContext prefs.cachedRate()
            val fetched = runCatching { fetch() }.getOrNull()
            if (fetched != null) {
                prefs.saveOnlineRate(fetched.usdToCny, fetched.rateDate, now)
                prefs.cachedRate() ?: fetched
            } else {
                prefs.cachedRate()
            }
        }

    private fun fetch(): ConversionRate? {
        val request = Request.Builder()
            .url(ReferenceExchangeRate.ENDPOINT)
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val length = body.contentLength()
            if (length > MAX_BYTES) return null
            val text = body.string()
            if (text.length > MAX_BYTES) return null
            return ReferenceExchangeRate.parseFrankfurter(text)
        }
    }

    private companion object {
        const val MAX_BYTES = 64 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}