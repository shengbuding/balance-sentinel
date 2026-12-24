package com.balancesentinel.app.data.fx

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId

/**
 * 人民币/美元汇率快照（每日一份）。
 *
 * [usdToCny] 表示 1 USD = usdToCny CNY；[rateDate] 为业务日期（如 "2026-12-20"）。
 */
data class ConversionRate(
    val usdToCny: BigDecimal,
    val rateDate: String,
    val fetchedAt: Long
) {
    fun convert(amount: Double, from: String, to: String): Double {
        val f = from.uppercase()
        val t = to.uppercase()
        if (f == t) return amount
        return when {
            f == "USD" && t == "CNY" -> usdToCny(amount)
            f == "CNY" && t == "USD" -> cnyToUsd(amount)
            else -> amount
        }
    }

    private fun usdToCny(usd: Double): Double =
        BigDecimal.valueOf(usd).multiply(usdToCny).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun cnyToUsd(cny: Double): Double {
        if (usdToCny.signum() == 0) return 0.0
        return BigDecimal.valueOf(cny)
            .divide(usdToCny, 8, RoundingMode.HALF_UP)
            .setScale(2, RoundingMode.HALF_UP)
            .toDouble()
    }

    companion object {
        /** 仅支持人民币/美元两种法币的互相折算。 */
        fun otherCurrency(currency: String?): String? = when (currency?.uppercase()) {
            "CNY" -> "USD"
            "USD" -> "CNY"
            else -> null
        }

        fun isFiat(currency: String?): Boolean =
            currency?.uppercase() == "CNY" || currency?.uppercase() == "USD"

        /** 本地时区的日期键 yyyy-MM-dd，用于「每日只取一次」。 */
        fun dayKey(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
            Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toString()
    }
}