package com.balancesentinel.app.widget

import android.content.Context
import android.content.SharedPreferences
import com.balancesentinel.app.data.api.PERCENTAGE_CURRENCY
import com.balancesentinel.app.data.api.QuotaSnapshot
import com.balancesentinel.app.data.util.Logger
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Widget 与 App 共享的余额缓存存储（多账户版）。
 * 使用普通 SharedPreferences，因为 Widget 进程中 EncryptedSharedPreferences 初始化较重。
 * 存储 JSON 序列化的 List<AccountBalance>，Widget 读取后汇总显示。
 */
object BalanceWidgetDataStore {

    private const val TAG = "BalanceWidgetDataStore"
    private const val PREFS_NAME = "widget_balance_cache"
    private const val KEY_BALANCES = "account_balances"
    private const val KEY_FAILURES = "account_balance_failures"

    private val json = Json { ignoreUnknownKeys = true }
    private val STORE_LOCK = Any()

    fun saveAccountBalance(
        context: Context,
        accountId: String,
        label: String,
        totalBalance: String,
        currency: String,
        isAvailable: Boolean,
        grantedBalance: String,
        toppedUpBalance: String,
        displayFields: Map<String, String> = emptyMap(),
        quota: QuotaSnapshot? = null
    ) {
        synchronized(STORE_LOCK) {
            val p = getPrefs(context)
            val balances = getAllBalances(p).toMutableList()
            val idx = balances.indexOfFirst { it.accountId == accountId && it.currency == currency }
            val entry = AccountBalance(
                accountId = accountId,
                label = label,
                totalBalance = totalBalance,
                currency = currency,
                isAvailable = isAvailable,
                grantedBalance = grantedBalance,
                toppedUpBalance = toppedUpBalance,
                displayFields = displayFields,
                quota = quota,
                lastUpdated = System.currentTimeMillis()
            )
            if (idx >= 0) balances[idx] = entry else balances.add(entry)
            val failures = getFailures(p).filterNot { it.accountId == accountId }
            check(p.edit().putString(KEY_BALANCES, json.encodeToString(balances))
                .putFailures(failures)
                .commit())
        }
    }

    fun removeAccountBalance(context: Context, accountId: String) {
        synchronized(STORE_LOCK) {
            val p = getPrefs(context)
            val balances = getAllBalances(p).filter { it.accountId != accountId }
            val failures = getFailures(p).filterNot { it.accountId == accountId }
            check(p.edit().putString(KEY_BALANCES, json.encodeToString(balances))
                .putFailures(failures)
                .commit())
        }
    }

    fun getAllBalances(context: Context): List<AccountBalance> = synchronized(STORE_LOCK) {
        getAllBalances(getPrefs(context))
    }

    /** Current balance and failure state. The two lists are published atomically. */
    fun getSnapshot(context: Context): BalanceCacheSnapshot = synchronized(STORE_LOCK) {
        getSnapshot(getPrefs(context))
    }

    /**
     * Observe the shared cache, including the current value immediately after subscription.
     * SharedPreferences is sufficient here because all app components run in the default
     * application process (there is no android:process split in the manifest).
     */
    fun observeSnapshot(context: Context): Flow<BalanceCacheSnapshot> = callbackFlow {
        val prefs = getPrefs(context.applicationContext)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_BALANCES || key == KEY_FAILURES) {
                trySend(getSnapshot(context.applicationContext))
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(getSnapshot(context.applicationContext))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    /** Bounded summary snapshot for UI/Widget consumers. */
    fun getSummaryBalances(context: Context): List<AccountBalance> = getAllBalances(context)

    private fun getAllBalances(p: SharedPreferences): List<AccountBalance> {
        val raw = p.getString(KEY_BALANCES, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AccountBalance>>(raw)
        } catch (e: Exception) {
            Logger.w(TAG, "Failed to parse widget balances: ${e.message}")
            emptyList()
        }
    }

    private fun getFailures(p: SharedPreferences): List<AccountBalanceFailure> {
        val raw = p.getString(KEY_FAILURES, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<AccountBalanceFailure>>(raw)
        } catch (e: Exception) {
            Logger.w(TAG, "Failed to parse widget balance failures: ${e.message}")
            emptyList()
        }
    }

    private fun getSnapshot(p: SharedPreferences): BalanceCacheSnapshot =
        BalanceCacheSnapshot(getAllBalances(p), getFailures(p))

    private fun SharedPreferences.Editor.putFailures(
        failures: List<AccountBalanceFailure>
    ): SharedPreferences.Editor = if (failures.isEmpty()) {
        remove(KEY_FAILURES)
    } else {
        putString(KEY_FAILURES, json.encodeToString(failures))
    }

    /**
     * 汇总所有可用账户的总余额。
     * 按币种汇总后取总额最大的两个币种（0 总额不显示）。
     */
    fun getAggregatedBalance(context: Context): AggregatedBalance? {
        val balances = getAllBalances(context)
        if (balances.isEmpty()) return null
        return aggregateTopTwo(balances)
    }

    /**
     * 从余额列表中提取总额最大的两个币种（总额为 0 的币种不显示）。
     */
    fun aggregateTopTwo(balances: List<AccountBalance>): AggregatedBalance? {
        // Percentage quota windows are account metadata, not money. Keeping them
        // out of this aggregation prevents a 97% quota from becoming a currency
        // total on the home widget.
        val moneyBalances = balances.filter { it.currency != PERCENTAGE_CURRENCY }
        if (moneyBalances.isEmpty()) return null

        // 按币种汇总
        val byCurrency = moneyBalances.groupBy { it.currency }
        val currencyTotals = byCurrency.mapValues { (_, entries) ->
            entries.sumOf { it.totalBalance.toDoubleOrNull() ?: 0.0 }
        }
        // 按总额降序，取前两个非零币种
        val sorted = currencyTotals.entries
            .filter { it.value > 0.0 }
            .sortedByDescending { it.value }
            .take(2)

        if (sorted.isEmpty()) {
            // 所有币种总额都为 0，回退使用第一个币种
            val first = byCurrency.keys.first()
            return AggregatedBalance(
                totalBalance = "0.00", currency = first,
                isAvailable = moneyBalances.all { it.isAvailable && !it.stale },
                grantedBalance = "0.00", toppedUpBalance = "0.00",
                accountCount = moneyBalances.map { it.accountId }.distinct().size,
                lastUpdated = moneyBalances.maxOf { it.lastUpdated }
            )
        }

        val primary = sorted[0]
        val total = primary.value
        val currency = primary.key
        val granted = byCurrency[currency]?.sumOf { it.grantedBalance.toDoubleOrNull() ?: 0.0 } ?: 0.0
        val toppedUp = byCurrency[currency]?.sumOf { it.toppedUpBalance.toDoubleOrNull() ?: 0.0 } ?: 0.0

        val secondary = sorted.getOrNull(1)
        val total2 = secondary?.value ?: 0.0
        val currency2 = secondary?.key ?: ""

        return AggregatedBalance(
            totalBalance = "%.2f".format(total),
            currency = currency,
            totalBalance2 = if (total2 > 0) "%.2f".format(total2) else "",
            currency2 = if (total2 > 0) currency2 else "",
            isAvailable = moneyBalances.all { it.isAvailable && !it.stale },
            grantedBalance = "%.2f".format(granted),
            toppedUpBalance = "%.2f".format(toppedUp),
            accountCount = moneyBalances.map { it.accountId }.distinct().size,
            lastUpdated = moneyBalances.maxOf { it.lastUpdated }
        )
    }

    /** 清除所有缓存的账户余额。 */
    fun clearAll(context: Context) {
        synchronized(STORE_LOCK) {
            check(getPrefs(context).edit().remove(KEY_BALANCES).remove(KEY_FAILURES).commit())
        }
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * 迁移账户ID
     * @param migrationMap 旧ID -> 新ID 的映射表
     */
    fun migrateAccountIds(context: Context, migrationMap: Map<String, String>) {
        if (migrationMap.isEmpty()) return

        synchronized(STORE_LOCK) {
            try {
                val prefs = getPrefs(context)
                val balances = getAllBalances(prefs).toMutableList()
                val failures = getFailures(prefs).toMutableList()
                var migrated = false

                for (i in balances.indices) {
                    val balance = balances[i]
                    val newId = migrationMap[balance.accountId]
                    if (newId != null) {
                        balances[i] = balance.copy(accountId = newId)
                        migrated = true
                    }
                }

                for (i in failures.indices) {
                    val failure = failures[i]
                    val newId = migrationMap[failure.accountId]
                    if (newId != null) {
                        failures[i] = failure.copy(accountId = newId)
                        migrated = true
                    }
                }

                if (migrated) {
                    val serialized = json.encodeToString(balances)
                    check(prefs.edit().putString(KEY_BALANCES, serialized).putFailures(failures).commit())
                }
            } catch (e: Exception) {
                // Widget 数据迁移失败不影响主功能。
            }
        }
    }

    fun replaceAccountBalances(
        context: Context,
        accountId: String,
        replacements: List<AccountBalance>
    ) {
        require(replacements.all { it.accountId == accountId })
        synchronized(STORE_LOCK) {
            val prefs = getPrefs(context)
            val balances = getAllBalances(prefs).filter { it.accountId != accountId } + replacements
            val failures = getFailures(prefs).filterNot { it.accountId == accountId }
            check(prefs.edit().putString(KEY_BALANCES, json.encodeToString(balances))
                .putFailures(failures)
                .commit())
        }
    }

    /** Preserve the last successful values while projecting the current failure. */
    fun markAccountStale(
        context: Context,
        accountId: String,
        reason: String,
        authFailureKind: String? = null,
        /** 失败原因是对端返回了 HTML 网页而不是 JSON；以便重启后首页仍能说中文。 */
        webPageResponse: Boolean = false,
        /** [com.balancesentinel.app.data.network.TransportTrustNotice] name, TLS rejections only. */
        transportNotice: String? = null
    ) {
        synchronized(STORE_LOCK) {
            val prefs = getPrefs(context)
            val balances = getAllBalances(prefs)
            val projected = balances.map { balance ->
                if (balance.accountId == accountId) {
                    balance.copy(
                        stale = true,
                        staleReason = reason,
                        staleKind = authFailureKind,
                        webPageResponse = webPageResponse,
                        transportNotice = transportNotice
                    )
                } else {
                    balance
                }
            }
            val failures = getFailures(prefs).filterNot { it.accountId == accountId }.toMutableList()
            failures += AccountBalanceFailure(
                accountId = accountId,
                reason = reason,
                failedAt = System.currentTimeMillis(),
                kind = authFailureKind,
                webPageResponse = webPageResponse,
                transportNotice = transportNotice
            )
            check(prefs.edit().putString(KEY_BALANCES, json.encodeToString(projected))
                .putFailures(failures)
                .commit())
        }
    }

    internal fun snapshotAccountBalances(
        context: Context,
        accountId: String
    ): List<AccountBalance> = synchronized(STORE_LOCK) {
        getAllBalances(getPrefs(context)).filter { it.accountId == accountId }
    }
}

@Serializable
data class AccountBalance(
    val accountId: String,
    val label: String,
    val totalBalance: String,
    val currency: String,
    val isAvailable: Boolean,
    val grantedBalance: String,
    val toppedUpBalance: String,
    val lastUpdated: Long,
    val stale: Boolean = false,
    val staleReason: String? = null,
    /**
     * [AuthenticationFailureKind] name backing [staleReason], kept as a plain string so the
     * cached payload stays readable when an older build or a new enum case is involved.
     */
    val staleKind: String? = null,
    /** 失败原因是接口返回了网页（HTML）而不是 JSON；重启后首页仍按此给中文提示。 */
    val webPageResponse: Boolean = false,
    /**
     * [com.balancesentinel.app.data.network.TransportTrustNotice] name when the stale reason was a
     * TLS rejection. Stored as a string for the same reason as [staleKind]: the cache must stay
     * readable across builds that know different enum cases.
     */
    val transportNotice: String? = null,
    val displayFields: Map<String, String> = emptyMap(),
    val quota: com.balancesentinel.app.data.api.QuotaSnapshot? = null
)

@Serializable
data class AccountBalanceFailure(
    val accountId: String,
    val reason: String,
    val failedAt: Long,
    /** [AuthenticationFailureKind] name when the failure was an authentication rejection. */
    val kind: String? = null,
    /** 失败原因是接口返回了网页（HTML）而不是 JSON。 */
    val webPageResponse: Boolean = false,
    /** [com.balancesentinel.app.data.network.TransportTrustNotice] name for TLS rejections. */
    val transportNotice: String? = null
)

data class BalanceCacheSnapshot(
    val balances: List<AccountBalance>,
    val failures: List<AccountBalanceFailure>
)

data class AggregatedBalance(
    val totalBalance: String,
    val currency: String,
    val totalBalance2: String = "",
    val currency2: String = "",
    val isAvailable: Boolean,
    val grantedBalance: String,
    val toppedUpBalance: String,
    val accountCount: Int,
    val lastUpdated: Long,
    /** Quota windows for subscription-style accounts; null for money balances. */
    val quota: com.balancesentinel.app.data.api.QuotaSnapshot? = null
)

