package com.balancesentinel.app.data.network

import javax.net.ssl.SSLPeerUnverifiedException

/**
 * 握手被拒时，对端证书能告诉我们的两种完全不同的处境。
 *
 * 两种在 OkHttp 里抛的都是同一个 [SSLPeerUnverifiedException]，过去只能给一句
 * "TLS handshake rejected (certificate pinning or proxy)"：用户既不知道是不是自己开了代理，
 * 也不知道是不是应用该更新了。这里把异常自带的证书链读出来再分流。
 */
enum class TransportTrustNotice {
    /**
     * 对端出示的证书**属于官方域名**，只是不在应用固定的指纹里。
     * 只可能是上游换了证书或换了节点（固定策略该更新）。用户侧没有做错任何事：
     * 先试试关掉 VPN 走直连，仍不行就等应用更新；临时治标则是关掉「强制 HTTPS」。
     */
    PIN_ROTATION,

    /**
     * 对端出示的证书与官方域名无关，典型是 VPN / 抓包代理换上了自己的证书。
     * 用户侧有明确动作可做：关掉「强制 HTTPS」开关。
     */
    PROXY_INTERCEPTION
}

/**
 * 从一次 TLS 失败的异常链里读出「这是谁的证书」。
 *
 * 判据只有一条，且只用异常自带的文本，不联网、不依赖系统 API：
 * 证书链首项（叶证书）的主题若属于被固定的域名（`api.deepseek.com` 或 `*.deepseek.com`），
 * 说明对端是官方节点，只是指纹不在册 —— [TransportTrustNotice.PIN_ROTATION]；
 * 否则就是第三方插进来的证书 —— [TransportTrustNotice.PROXY_INTERCEPTION]。
 *
 * 读不出证书链时返回 null，调用方退回到笼统的「证书固定或代理」提示，
 * 不猜、不误报。
 */
internal object TransportTrustReader {

    private val SHA256_PIN = Regex("sha256/[A-Za-z0-9+/=]+")
    private val SUBJECT_CN = Regex("CN\\s*=\\s*([^,\\r\\n]+)")
    private const val PEER_CHAIN_HEADER = "Peer certificate chain:"
    private const val PINNED_HEADER = "Pinned certificates for "
    private const val MAX_CAUSE_DEPTH = 16

    /** 沿 cause 链找到第一条证书固定失败，读完链再给结论。 */
    fun noticeFor(error: Throwable?): TransportTrustNotice? {
        val ssl = sslFailureOf(error) ?: return null
        val text = ssl.message.orEmpty()
        val chain = peerChainSection(text) ?: return null
        val leafSubject = SUBJECT_CN.find(chain)?.groupValues?.get(1)?.trim().orEmpty()
        if (leafSubject.isEmpty()) return null
        return if (isOfficialSubject(leafSubject)) {
            TransportTrustNotice.PIN_ROTATION
        } else {
            TransportTrustNotice.PROXY_INTERCEPTION
        }
    }

    fun sslFailureOf(error: Throwable?): SSLPeerUnverifiedException? {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth++ < MAX_CAUSE_DEPTH) {
            if (current is SSLPeerUnverifiedException) return current
            current = current.cause
        }
        return null
    }

    /**
     * 取 "Peer certificate chain:" 之后、下一个标题（"Pinned certificates for ..."）之前的文本。
     * OkHttp 的这段消息自 3.x 起格式稳定，见 CertificatePinner.check。
     */
    private fun peerChainSection(text: String): String? {
        val start = text.indexOf(PEER_CHAIN_HEADER)
        if (start < 0) return null
        val body = text.substring(start + PEER_CHAIN_HEADER.length)
        val end = body.indexOf(PINNED_HEADER)
        return if (end < 0) body else body.substring(0, end)
    }

    /**
     * 证书主题是否属于官方域名。`*.deepseek.com` 这种通配符也算 —— DeepSeek 的部分
     * 节点就是用通配证书签发的，2026-11 那次 `CN=*.deepseek.com` 的失败正是证书轮换，
     * 不是代理。
     */
    private fun isOfficialSubject(subject: String): Boolean {
        val cn = subject.trim()
        if (cn.isEmpty()) return false
        return officialHosts.any { host ->
            cn.equals(host, ignoreCase = true) ||
                (cn.startsWith("*.") && cn.substring(2).equals(host, ignoreCase = true))
        }
    }

    /** 只列真正被固定、且证书主题可能出现的域名。 */
    private val officialHosts = listOf(DeepSeekTlsPolicy.HOST, "deepseek.com")

    /** 仅用于调试与测试：把一段异常消息里的指纹全部读出来。 */
    internal fun pinsIn(text: String): List<String> = SHA256_PIN.findAll(text).map { it.value }.toList()
}
