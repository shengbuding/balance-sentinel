package com.balancesentinel.app.data.network

import java.io.IOException
import javax.net.ssl.SSLPeerUnverifiedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 判定器只做一件事：从 OkHttp 的证书固定失败消息里读出对端是谁的证书。
 * 这里用的是用户 2026-12-01 提交的两段真实报文，格式照抄，不手写简化版。
 */
class TransportTrustNoticeTest {

    private val amazonChain = """
        Certificate pinning failure!
          Peer certificate chain:
            sha256/oZ5/lkiQN2drjggEEnNXCIk0xiU/nJEx/+WKUJsllwI=: CN=*.deepseek.com
            sha256/v9ynqV4bb3tgtzvRDPip5WM67mIqDACOWO+xCSIrJL4=: CN=Amazon RSA 2048 S24,O=Amazon,C=US
            sha256/++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI=: CN=Amazon Root CA 1,O=Amazon,C=US
          Pinned certificates for api.deepseek.com:
            sha256/IS95653JtE1/bNto9qa5E/NHBmBbRDmfaLM+btVVTCk=
            sha256/eLVG2Nq6lNlY482AlhlwwHqvL3TsvXMFJx2ycA8gZpQ=
    """.trimIndent()

    /** VPN 把链换成 Amazon 链，但叶证书仍声称是 *.deepseek.com —— 这是换证，不是代理伪造。 */
    @Test
    fun `wildcard official leaf reads as pin rotation`() {
        assertEquals(
            TransportTrustNotice.PIN_ROTATION,
            TransportTrustReader.noticeFor(SSLPeerUnverifiedException(amazonChain))
        )
    }

    @Test
    fun `exact official leaf reads as pin rotation`() {
        val message = """
            Certificate pinning failure!
              Peer certificate chain:
                sha256/Yq4l7oxMeDwk9imRtZLPNjU0Z7pZaLaLE91ioMxbUCk=: CN=api.deepseek.com
              Pinned certificates for api.deepseek.com:
                sha256/IS95653JtE1/bNto9qa5E/NHBmBbRDmfaLM+btVVTCk=
        """.trimIndent()
        assertEquals(
            TransportTrustNotice.PIN_ROTATION,
            TransportTrustReader.noticeFor(SSLPeerUnverifiedException(message))
        )
    }

    /** 抓包代理换成自己的证书：主题与官方域名无关，用户能做的是关掉开关。 */
    @Test
    fun `third party leaf reads as proxy interception`() {
        val message = """
            Certificate pinning failure!
              Peer certificate chain:
                sha256/AAAABBBBCCCCDDDDEEEEFFFFGGGGHHHHIIIIJJJJKKK=: CN=proxy.local, O=Charles
              Pinned certificates for api.deepseek.com:
                sha256/IS95653JtE1/bNto9qa5E/NHBmBbRDmfaLM+btVVTCk=
        """.trimIndent()
        assertEquals(
            TransportTrustNotice.PROXY_INTERCEPTION,
            TransportTrustReader.noticeFor(SSLPeerUnverifiedException(message))
        )
    }

    /** 看不到证书链就什么都不说，让调用方退回原来的笼统提示。 */
    @Test
    fun `message without chain yields no verdict`() {
        assertNull(TransportTrustReader.noticeFor(SSLPeerUnverifiedException("handshake aborted")))
        assertNull(TransportTrustReader.noticeFor(null))
    }

    /** 异常常被包一层再抛，判定要沿 cause 链找。 */
    @Test
    fun `wrapped ssl failure is still found`() {
        val wrapped = IOException("unexpected end of stream", SSLPeerUnverifiedException(amazonChain))
        assertEquals(
            TransportTrustNotice.PIN_ROTATION,
            TransportTrustReader.noticeFor(wrapped)
        )
    }

    /** 不是证书固定失败的 SSL 异常不算数。 */
    @Test
    fun `unrelated exception yields no verdict`() {
        assertNull(TransportTrustReader.noticeFor(IllegalStateException("boom")))
    }
}
