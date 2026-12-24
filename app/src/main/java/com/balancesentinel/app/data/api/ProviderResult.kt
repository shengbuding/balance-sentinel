package com.balancesentinel.app.data.api

import com.balancesentinel.app.data.network.TransportTrustNotice
import com.balancesentinel.app.data.network.TransportTrustReader
import com.balancesentinel.app.data.network.isWebPageResponse
import javax.net.ssl.SSLException

private fun hasSslFailure(error: Throwable): Boolean {
    var current: Throwable? = error
    while (current != null) {
        if (current is SSLException) return true
        current = current.cause
    }
    return false
}

/**
 * 统一供应商操作结果
 */
sealed class ProviderResult<out T> {
    data class Success<T>(val data: T) : ProviderResult<T>()
    data class Failure(val error: ProviderError) : ProviderResult<Nothing>()
}

/**
 * 统一供应商错误类型
 */
sealed class ProviderError(
    val provider: ProviderType,
    val message: String,
    val cause: Throwable? = null
) {
    /**
     * 认证错误（401等）
     */
    class AuthError(
        provider: ProviderType,
        message: String,
        cause: Throwable? = null,
        /** HTTP status that produced this error, when the provider answered at all. */
        val httpStatus: Int? = null,
        /** Short upstream excerpt; distinguishes an expired subscription from a bad key. */
        val providerDetail: String? = null
    ) : ProviderError(provider, message, cause)

    /**
     * 速率限制（429等）
     */
    class RateLimitError(
        provider: ProviderType,
        val retryAfter: Long? = null,
        message: String = "请求过于频繁",
        cause: Throwable? = null
    ) : ProviderError(provider, message, cause)

    /**
     * 网络错误
     */
    class NetworkError(
        provider: ProviderType,
        cause: Throwable,
        /**
         * 这次失败是否出在 TLS 层。证书固定、VPN/抓包代理换证书、系统时钟错乱
         * 都会走到这里；普通超时和 DNS 失败不会。用户报「开了 VPN 就刷不出来」时，
         * 这是唯一能把这几种原因和「网络不好」区分开的信号。
         */
        val tlsFailure: Boolean = hasSslFailure(cause),
        /**
         * 对端用网页（HTML）替代了 JSON。自定义脚本与内置供应商都会遇到：通常是登录页、
         * 风控跳转页或已失效的接口地址。界面据此给出中文说明，而不是抛一句英文的错误。
         */
        val webPageResponse: Boolean = cause.isWebPageResponse(),
        /**
         * TLS 握手失败时，对端证书说明的处境：上游换证（[TransportTrustNotice.PIN_ROTATION]）
         * 还是代理插证书（[TransportTrustNotice.PROXY_INTERCEPTION]）。
         *
         * 两者要用户做的事完全不同，所以判定在出错的地方一次做完、顺着失败链往下传，
         * 而不是让 UI 事后去猜。读不出证书链时为 null，退回笼统提示。
         */
        val trustNotice: TransportTrustNotice? =
            if (tlsFailure) TransportTrustReader.noticeFor(cause) else null
    ) : ProviderError(
        provider,
        message = if (hasSslFailure(cause)) {
            "TLS certificate pinning/network failure"
        } else {
            "网络错误"
        },
        cause = null
    )

    /**
     * 服务端错误（5xx等）
     */
    class ServerError(
        provider: ProviderType,
        val code: Int,
        @Suppress("UNUSED_PARAMETER") responseBody: String? = null,
        cause: Throwable? = null
    ) : ProviderError(provider, "Server error (HTTP $code)", cause)

    /**
     * 配额超限
     */
    class QuotaExceededError(
        provider: ProviderType,
        message: String = "配额已用完"
    ) : ProviderError(provider, message)

    /**
     * 响应解析错误
     */
    class InvalidResponseError(
        provider: ProviderType,
        message: String,
        cause: Throwable? = null
    ) : ProviderError(provider, message, cause)

    /**
     * API不可用
     */
    class ApiUnavailableError(
        provider: ProviderType,
        message: String = "API不可用"
    ) : ProviderError(provider, message)
}

/**
 * 扩展函数：将ProviderResult转换为可空值
 */
fun <T> ProviderResult<T>.getOrNull(): T? {
    return when (this) {
        is ProviderResult.Success -> data
        is ProviderResult.Failure -> null
    }
}

/**
 * 扩展函数：获取数据或抛出异常
 */
fun <T> ProviderResult<T>.getOrThrow(): T {
    return when (this) {
        is ProviderResult.Success -> data
        is ProviderResult.Failure -> throw IllegalStateException(error.message)
    }
}

/**
 * 扩展函数：映射成功结果
 */
fun <T, R> ProviderResult<T>.map(transform: (T) -> R): ProviderResult<R> {
    return when (this) {
        is ProviderResult.Success -> ProviderResult.Success(transform(data))
        is ProviderResult.Failure -> this
    }
}
