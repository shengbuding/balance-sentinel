package com.balancesentinel.app.data.fx

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.math.BigDecimal

/**
 * 参考汇率来源：frankfurter.app（ECB 中间价，免 key）。
 *
 * 这里只负责解析（便于单测）；网络拉取由调用方用现有 OkHttp + 预算拦截器完成，
 * 通过 [endpoint] 得到 URL，再交给 [parseFrankfurter]。
 */
object ReferenceExchangeRate {

    const val ENDPOINT = "https://api.frankfurter.app/latest?from=USD&to=CNY"

    private val json = Json { ignoreUnknownKeys = true }

    /** 解析 {"base":"USD","date":"2026-12-20","rates":{"CNY":7.1234}}。 */
    fun parseFrankfurter(body: String, fetchedAt: Long = System.currentTimeMillis()): ConversionRate? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val date = root["date"]?.jsonPrimitive?.contentOrNull ?: return null
        val cny = root["rates"]?.jsonObject?.get("CNY")?.jsonPrimitive?.contentOrNull ?: return null
        val rate = cny.toBigDecimalOrNull() ?: return null
        if (rate.signum() <= 0) return null
        return ConversionRate(rate, date, fetchedAt)
    }

    /** 解析手动输入（"7.12"），业务日期记为 manual 由 prefs 处理。 */
    fun parseManual(input: String): BigDecimal? {
        val value = input.trim().toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0) return null
        // 合理性保护：USD/CNY 现实区间大致 1..20。
        if (value < BigDecimal.ONE || value > BigDecimal("20")) return null
        return value
    }
}