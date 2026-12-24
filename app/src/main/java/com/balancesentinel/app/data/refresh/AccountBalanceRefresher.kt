package com.balancesentinel.app.data.refresh

import com.balancesentinel.app.data.api.AiProvider
import com.balancesentinel.app.data.api.ProviderError
import com.balancesentinel.app.data.api.ProviderFactory
import com.balancesentinel.app.data.api.ProviderResult
import com.balancesentinel.app.data.api.ProviderType
import com.balancesentinel.app.data.api.UnifiedBalance
import com.balancesentinel.app.data.api.balance.ScriptExecutionException
import com.balancesentinel.app.data.model.AccountInfo
import com.balancesentinel.app.data.network.TransportTrustNotice
import kotlinx.coroutines.CancellationException

fun interface BalanceProviderResolver {
    fun resolve(account: AccountInfo): AiProvider
}

class AccountBalanceRefresher(
    private val providerResolver: BalanceProviderResolver = BalanceProviderResolver { account ->
        if (account.providerType == ProviderType.CUSTOM) {
            ProviderFactory.get(account.providerType, account.extraSettings["baseUrl"])
        } else {
            ProviderFactory.get(account.providerType)
        }
    },
    private val clock: () -> Long = System::currentTimeMillis
) : AccountBalanceSource {

    companion object {
        /**
         * 与 [mapProviderError] 里的普通网络失败区分开。用户报「关了强制 HTTPS 还失败」
         * 时，这条消息能直接说明握手仍被拒，而不是含糊的「网络不好」。
         */
        const val TLS_FAILURE_MESSAGE = "TLS handshake rejected (certificate pinning or proxy)"

        /**
         * 对端证书属于官方域名却不在固定列表里：上游换了证书，不是用户的问题。
         * 文案不再把「代理」挂在嘴上，免得用户去关 VPN 白折腾。
         */
        const val TLS_PIN_ROTATION_MESSAGE =
            "DeepSeek certificate chain is not pinned by this build"

        /** 既有握手指纹对不上、又看不出对端是谁时的兜底，保持原文案。 */
        const val TLS_PROXY_MESSAGE = TLS_FAILURE_MESSAGE

        /** Upstream wording used by subscription-backed providers when the plan lapsed. */
        val SUBSCRIPTION_PATTERN = Regex(
            "subscription|billing|expired|plan|quota_exhausted|insufficient_quota|payment",
            RegexOption.IGNORE_CASE
        )
    }

    override suspend fun fetch(account: AccountInfo): BalanceFetchResult {
        if (!account.usageScript.isNullOrBlank() && !account.usageScriptEnabled) {
            return failure(
                RefreshFailure.ScriptPolicyDenied("Custom balance script is disabled")
            )
        }

        return try {
            val provider = providerResolver.resolve(account)
            when (val result = provider.getBalance(account.toConfig())) {
                is ProviderResult.Success -> validate(account, result.data)
                is ProviderResult.Failure -> failure(mapProviderError(result.error))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalArgumentException) {
            failure(
                RefreshFailure.ResponseSchemaFailure("Provider configuration is invalid")
            )
        } catch (_: Exception) {
            failure(RefreshFailure.NetworkFailure("Balance request failed"))
        }
    }

    private fun validate(account: AccountInfo, balance: UnifiedBalance): BalanceFetchResult {
        val invalid = balance.accountId != account.id ||
            balance.provider != account.providerType ||
            balance.balances.isEmpty() ||
            balance.balances.any { entry ->
                entry.currency.isBlank() ||
                    !entry.hasPersistableAmounts()
            }
        return if (invalid) {
            failure(
                RefreshFailure.ResponseSchemaFailure("Balance response schema is invalid")
            )
        } else {
            BalanceFetchResult.Success(balance, completedAt = clock())
        }
    }

    private fun mapProviderError(error: ProviderError): RefreshFailure = when (error) {
        is ProviderError.AuthError -> error.toAuthenticationFailure()
        is ProviderError.RateLimitError ->
            RefreshFailure.RateLimited("Provider rate limit reached", retryAfter = error.retryAfter)
        is ProviderError.NetworkError ->
            // TLS 层失败要单独留痕：它和「网络不好」是两回事，用户看提示时必须能分清。
            if (error.tlsFailure) {
                RefreshFailure.NetworkFailure(
                    message = when (error.trustNotice) {
                        TransportTrustNotice.PIN_ROTATION -> TLS_PIN_ROTATION_MESSAGE
                        TransportTrustNotice.PROXY_INTERCEPTION -> TLS_PROXY_MESSAGE
                        null -> TLS_FAILURE_MESSAGE
                    },
                    retryable = true,
                    trustNotice = error.trustNotice
                )
            } else if (error.webPageResponse) {
                // 对端把网页当成了 JSON 返回：卡片要说清楚，而不是只给一句英文网络错误。
                RefreshFailure.NetworkFailure(
                    message = "Network request failed",
                    retryable = true,
                    webPageResponse = true
                )
            } else {
                RefreshFailure.NetworkFailure("Network request failed", retryable = true)
            }
        is ProviderError.ServerError ->
            RefreshFailure.NetworkFailure("Provider service failed (HTTP ${error.code})")
        is ProviderError.QuotaExceededError ->
            RefreshFailure.RateLimited("Provider quota is exhausted")
        is ProviderError.InvalidResponseError ->
            (error.cause as? ScriptExecutionException)?.failure
                ?: RefreshFailure.ResponseSchemaFailure("Balance response schema is invalid")
        is ProviderError.ApiUnavailableError ->
            RefreshFailure.ResponseSchemaFailure("Balance is unavailable for this provider")
    }

    /**
     * An authentication rejection is not one failure: a rejected key needs the credential
     * re-entered, an expired subscription needs a renewal, and a blank key needs configuration.
     * The upstream status and body are the only evidence available to tell them apart, so keep
     * them instead of collapsing everything into one message.
     */
    private fun ProviderError.AuthError.toAuthenticationFailure(): RefreshFailure.AuthenticationFailure {
        val kind = when {
            httpStatus == null && message.contains("empty", ignoreCase = true) ->
                AuthenticationFailureKind.MISSING_CREDENTIAL
            providerDetail == null -> AuthenticationFailureKind.INVALID_CREDENTIAL
            SUBSCRIPTION_PATTERN.containsMatchIn(providerDetail) ->
                AuthenticationFailureKind.SUBSCRIPTION_EXPIRED
            else -> AuthenticationFailureKind.INVALID_CREDENTIAL
        }
        return RefreshFailure.AuthenticationFailure(
            message = kind.message,
            kind = kind,
            httpStatus = httpStatus,
            providerDetail = providerDetail
        )
    }

    private fun failure(failure: RefreshFailure) = BalanceFetchResult.Failure(failure)
}
