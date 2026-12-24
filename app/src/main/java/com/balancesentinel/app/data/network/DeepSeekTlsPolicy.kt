package com.balancesentinel.app.data.network

import okhttp3.CertificatePinner
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/**
 * The transport trust policy for the DeepSeek API.
 *
 * Pins are SPKI SHA-256 values collected from the live api.deepseek.com chain.
 * 采集时间 2026-12-01（node:tls 取链 + 对 SPKI 做 SHA-256；同日夹具见
 * app/src/test/resources/deepseek-chain/）：
 *
 *  - leaf      CN=api.deepseek.com              validTo 2027-02-14
 *  - 中间 CA    CN=TrustAsia DV TLS RSA CA 2025  validTo 2035-01-07
 *  - 根         CN=DigiCert Global Root G2       validTo 2038-01-15
 *
 * ⚠️ 上一版 CURRENT_PIN 是 2026-06-20 签发、2026-09-18 到期的旧叶证书，从 9 月起
 * 只能靠 [BACKUP_PIN]（中间 CA）侥幸过关；2026-12 用户走 VPN 时链路被换成 Amazon 链，
 * 两个 pin 同时落空，才把「直连也早晚要挂」这件事暴露出来。
 */
object DeepSeekTlsPolicy {
    const val HOST = "api.deepseek.com"

    /** 当前签发链的叶证书。上游换证即失效，那时该走证书轮换流程更新本值。 */
    const val CURRENT_PIN = "sha256/Yq4l7oxMeDwk9imRtZLPNjU0Z7pZaLaLE91ioMxbUCk="

    /**
     * 中间 CA（TrustAsia DV TLS RSA CA 2025）。它比叶证书长寿，负责在叶证书轮换
     * 但 CA 未变时继续放行 —— 这才是「备用 pin」真正该固定的对象。
     *
     * 注意它挡不住 VPN/抓包代理：代理换上的是另一条链（例如 Amazon 链），整条链
     * 一个 pin 都不匹配，那种情况归 [TransportTrustNotice.PROXY_INTERCEPTION]。
     */
    const val BACKUP_PIN = "sha256/eLVG2Nq6lNlY482AlhlwwHqvL3TsvXMFJx2ycA8gZpQ="

    val pins: List<String> = listOf(CURRENT_PIN, BACKUP_PIN)

    val certificatePinner: CertificatePinner = CertificatePinner.Builder()
        .add(HOST, *pins.toTypedArray())
        .build()

    /**
     * 把传输安全策略装到这条 client 上。严格态装 pinner，放宽态拆掉 pinner 并
     * 纳入用户 CA —— 两件事都在 [TransportSecurityClient] 里，见那里的说明。
     */
    fun apply(builder: OkHttpClient.Builder): OkHttpClient.Builder =
        TransportSecurityClient.apply(builder)

    fun isDeepSeek(url: HttpUrl): Boolean = url.host == HOST
}

/**
 * Construction seam used by the API clients. Delegates to [DeepSeekTlsPolicy],
 * which installs the pinner unless the user turned the HTTPS requirement off.
 */
internal object DeepSeekTlsPolicyAdapter {
    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder =
        DeepSeekTlsPolicy.apply(builder)
}
