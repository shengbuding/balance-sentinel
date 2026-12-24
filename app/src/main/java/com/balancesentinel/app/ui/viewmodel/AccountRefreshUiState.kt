package com.balancesentinel.app.ui.viewmodel

import com.balancesentinel.app.data.network.TransportTrustNotice
import com.balancesentinel.app.data.refresh.AuthenticationFailureKind

/** UI facts for one account refresh generation. */
data class AccountRefreshUiState(
    val requestId: Long = 0L,
    val isLoading: Boolean = false,
    val lastSuccessAt: Long? = null,
    val dataTimestamp: Long? = null,
    val stale: Boolean = false,
    val errorMessage: String? = null,
    /**
     * Why an authentication failure happened, when the failure was one. An expired subscription
     * and a rejected key both stop the refresh, but only the first is fixed by renewing, so the
     * card must not paint them the same way.
     */
    val authFailureKind: AuthenticationFailureKind? = null,

    /**
     * TLS 握手被拒时对端证书说明的处境。过去这里只有一句「证书固定或代理」，
     * 用户既不知道该关代理还是该更新应用；判定一次、带到这里，卡片才能各说各的话。
     */
    val trustNotice: TransportTrustNotice? = null
) {
    val error: String?
        get() = errorMessage

    /** True when the account is still configured correctly and only the plan lapsed. */
    val subscriptionExpired: Boolean
        get() = authFailureKind == AuthenticationFailureKind.SUBSCRIPTION_EXPIRED

    /**
     * 上游换了证书 —— 应用该更新了，用户关 VPN 没用。和「代理插证书」必须分开说，
     * 否则用户会去做一件注定无效的事。
     */
    val certificatePinRotated: Boolean
        get() = trustNotice == TransportTrustNotice.PIN_ROTATION

    /** 代理插了证书 —— 关掉「强制 HTTPS」开关就能继续用。 */
    val proxyIntercepted: Boolean
        get() = trustNotice == TransportTrustNotice.PROXY_INTERCEPTION
}
