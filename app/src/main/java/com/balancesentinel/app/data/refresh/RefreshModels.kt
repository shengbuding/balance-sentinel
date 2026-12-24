package com.balancesentinel.app.data.refresh

import com.balancesentinel.app.data.api.UnifiedBalance
import com.balancesentinel.app.data.model.AccountInfo
import com.balancesentinel.app.data.network.TransportTrustNotice
import com.balancesentinel.app.data.repository.ApiKeyManager
import com.balancesentinel.app.data.credentials.DataCorruptionException
import com.balancesentinel.app.data.repository.AccountRepository
import com.balancesentinel.app.data.repository.AccountLoadState
import com.balancesentinel.app.data.repository.AccountUiRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class RefreshTrigger { MANUAL_ALL, MANUAL_ACCOUNT, SERVICE, BACKGROUND, WIDGET, WATCHDOG }

/**
 * Why an authentication attempt was rejected. These need different user actions, so the
 * refresh pipeline carries the distinction instead of one opaque "Authentication failed".
 */
enum class AuthenticationFailureKind(val message: String) {
    /** No usable credential is stored; the user must enter one. */
    MISSING_CREDENTIAL("API Key is empty"),
    /** The provider rejected the credential; the user must re-enter it. */
    INVALID_CREDENTIAL("API Key is invalid"),
    /** The credential is fine but the plan lapsed; the user must renew or ignore the account. */
    SUBSCRIPTION_EXPIRED("Subscription expired"),
    /** The provider rejected the credential for a reason the evidence cannot classify. */
    UNKNOWN("Authentication failed");

    companion object {
        fun fromStorage(value: String): AuthenticationFailureKind =
            entries.firstOrNull { it.name == value }
                ?: throw IllegalArgumentException("Unknown AuthenticationFailureKind: $value")
    }
}

sealed interface RefreshFailure {
    val message: String
    /** Whether a subsequent refresh may retry this failure automatically. */
    val retryable: Boolean
        get() = false
    /** Provider-suggested retry delay (milliseconds or provider-native value). */
    val retryAfter: Long?
        get() = null

    data class NetworkFailure(
        override val message: String,
        override val retryable: Boolean = true,
        override val retryAfter: Long? = null,
        val cause: Throwable? = null,
        /**
         * 对端返回的是 HTML 网页而不是 JSON。登录页、风控跳转页、域名被劫持或接口地址失效
         * 都会走到这里；和普通「网络不好」不同，它需要用户检查地址或稍后重试，而不是查网络。
         */
        val webPageResponse: Boolean = false,
        /**
         * TLS 握手被拒时对端证书说明的处境，见 [TransportTrustNotice]。null 表示这次失败
         * 要么不是 TLS 层，要么证据不足以判定 —— 两种都只给笼统提示，不猜。
         */
        val trustNotice: TransportTrustNotice? = null
    ) : RefreshFailure
    data class AuthenticationFailure(
        override val message: String,
        val kind: AuthenticationFailureKind = AuthenticationFailureKind.UNKNOWN,
        val httpStatus: Int? = null,
        val providerDetail: String? = null
    ) : RefreshFailure
    data class RateLimited(
        override val message: String,
        override val retryable: Boolean = true,
        override val retryAfter: Long? = null
    ) : RefreshFailure
    data class ResponseSchemaFailure(override val message: String) : RefreshFailure
    data class ScriptTimeout(override val message: String) : RefreshFailure
    data class ScriptPolicyDenied(override val message: String) : RefreshFailure
    data class AccountStale(override val message: String) : RefreshFailure
    data class PersistenceFailure(override val message: String) : RefreshFailure
    data class AccountCorrupt(override val message: String) : RefreshFailure
    data class Cancelled(override val message: String = "Refresh cancelled") : RefreshFailure
}

/** The authentication verdict carried by this failure, or null when it is not an auth rejection. */
fun RefreshFailure.authenticationKind(): AuthenticationFailureKind? =
    (this as? RefreshFailure.AuthenticationFailure)?.kind

/** 这次网络失败是否因为对端返回了网页（HTML）而不是 JSON。 */
fun RefreshFailure.webPageResponse(): Boolean =
    (this as? RefreshFailure.NetworkFailure)?.webPageResponse == true

/** The certificate verdict carried by this failure, or null when it is not a TLS rejection. */
fun RefreshFailure.trustNotice(): TransportTrustNotice? =
    (this as? RefreshFailure.NetworkFailure)?.trustNotice

data class RefreshRequest(
    val accountId: String,
    val revision: Long,
    val token: Long,
    val trigger: RefreshTrigger,
    val startedAt: Long,
    val runId: String? = null
)

sealed interface BalanceFetchResult {
    data class Success(
        val balance: UnifiedBalance,
        val completedAt: Long
    ) : BalanceFetchResult

    data class Failure(val failure: RefreshFailure) : BalanceFetchResult
}

sealed interface AccountRefreshResult {
    val accountId: String

    data class Committed(
        override val accountId: String,
        val balance: UnifiedBalance,
        val dataTimestamp: Long? = null
    ) : AccountRefreshResult

    data class Failed(
        override val accountId: String,
        val failure: RefreshFailure,
        val stale: Boolean = false,
        val dataTimestamp: Long? = null,
        val lastError: String? = null
    ) : AccountRefreshResult

    data class Stale(
        override val accountId: String,
        val failure: RefreshFailure.AccountStale
    ) : AccountRefreshResult

    data class Skipped(
        override val accountId: String,
        val reason: String
    ) : AccountRefreshResult

}

fun interface AccountBalanceSource {
    suspend fun fetch(account: AccountInfo): BalanceFetchResult
}

interface RefreshCommitter {
    val recordsRunOutcome: Boolean
        get() = false

    suspend fun commit(
        request: RefreshRequest,
        fetched: BalanceFetchResult.Success,
        isLatest: () -> Boolean
    ): AccountRefreshResult
}

interface RefreshGateway {
    suspend fun refreshAccount(accountId: String, trigger: RefreshTrigger): AccountRefreshResult
    suspend fun refreshAll(trigger: RefreshTrigger): RefreshBatchResult
    fun invalidate(accountId: String)
    suspend fun readAccountSnapshot(): AccountStoreRead = AccountStoreRead.Missing
}

interface RefreshAccountStore {
    fun getAccount(accountId: String): AccountInfo?
    fun getAccounts(): List<AccountInfo>

    suspend fun readAccount(accountId: String): AccountStoreRead =
        getAccount(accountId)?.let { AccountStoreRead.Ready(listOf(it)) } ?: AccountStoreRead.Missing

    suspend fun readAccounts(): AccountStoreRead = AccountStoreRead.Ready(getAccounts())
}

sealed interface AccountStoreRead {
    data class Ready(val accounts: List<AccountInfo>) : AccountStoreRead
    data object Missing : AccountStoreRead
    data class Corrupt(val error: DataCorruptionException) : AccountStoreRead
}

class ApiKeyRefreshAccountStore(
    private val apiKeyManager: ApiKeyManager
) : RefreshAccountStore {
    override fun getAccount(accountId: String): AccountInfo? = apiKeyManager.getAccount(accountId)
    override fun getAccounts(): List<AccountInfo> = apiKeyManager.getAccounts()
}

/** Room metadata plus encrypted credential payload, loaded off the caller thread. */
class RoomRefreshAccountStore(
    private val accountRepository: AccountRepository,
    private val accountUiRepository: AccountUiRepository
) : RefreshAccountStore {
    @Volatile private var snapshot: List<AccountInfo> = emptyList()

    override fun getAccount(accountId: String): AccountInfo? = snapshot.firstOrNull { it.id == accountId }
    override fun getAccounts(): List<AccountInfo> = snapshot

    override suspend fun readAccount(accountId: String): AccountStoreRead =
        when (val result = readAccounts()) {
            is AccountStoreRead.Ready -> result.accounts.firstOrNull { it.id == accountId }
                ?.let { AccountStoreRead.Ready(listOf(it)) } ?: AccountStoreRead.Missing
            is AccountStoreRead.Corrupt -> result
            AccountStoreRead.Missing -> AccountStoreRead.Missing
        }

    override suspend fun readAccounts(): AccountStoreRead = withContext(Dispatchers.IO) {
        when (val state = accountUiRepository.observe().first { it !is AccountLoadState.Loading }) {
            is AccountLoadState.Ready -> {
                snapshot = state.accounts
                AccountStoreRead.Ready(state.accounts)
            }
            is AccountLoadState.Corrupt -> AccountStoreRead.Corrupt(state.error)
            AccountLoadState.Loading -> error("unreachable")
        }
    }
}
