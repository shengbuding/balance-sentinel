package com.balancesentinel.app.data.conversion

import android.content.Context
import androidx.room.withTransaction
import com.balancesentinel.app.data.api.BalanceEntry
import com.balancesentinel.app.data.fx.ConversionRate
import com.balancesentinel.app.data.fx.CurrencyConversionPrefs
import com.balancesentinel.app.data.local.WalletDatabase
import com.balancesentinel.app.data.local.WalletDatabaseProvider
import com.balancesentinel.app.data.local.conversion.AccountConversionIntervalEntity
import com.balancesentinel.app.data.local.settings.AccountAlertSettingEntity

/** 一次账户级重定基折算的上下文：活动区间 + 当日汇率。 */
data class ConversionContext(
    val interval: AccountConversionIntervalEntity,
    val rate: ConversionRate
) {
    fun appliesTo(entry: BalanceEntry): Boolean =
        ConversionRate.isFiat(entry.currency) &&
            entry.currency.uppercase() == interval.sourceCurrency.uppercase() &&
            interval.targetCurrency.uppercase() != interval.sourceCurrency.uppercase()

    /** 把源币种条目折算成目标币种条目；不适用时原样返回。 */
    fun convert(entry: BalanceEntry): BalanceEntry {
        if (!appliesTo(entry)) return entry
        val to = interval.targetCurrency
        return entry.copy(
            currency = to,
            totalBalance = rate.convert(entry.totalBalance, entry.currency, to),
            grantedBalance = entry.grantedBalance?.let { rate.convert(it, entry.currency, to) },
            toppedUpBalance = entry.toppedUpBalance?.let { rate.convert(it, entry.currency, to) }
        )
    }
}

sealed interface ConversionToggleResult {
    data class Enabled(val interval: AccountConversionIntervalEntity) : ConversionToggleResult
    data class Disabled(val frozen: AccountConversionIntervalEntity) : ConversionToggleResult
    data class AlreadyEnabled(val interval: AccountConversionIntervalEntity) : ConversionToggleResult
    data object AlreadyDisabled : ConversionToggleResult
    /** 目标币种不是源币种的可折算法币对。 */
    data class UnsupportedCurrency(val source: String, val target: String) : ConversionToggleResult
    /** 还没有可用汇率，不能开启（否则历史会混币）。 */
    data object MissingRate : ConversionToggleResult
}

/**
 * 账户级「人民币/美元互转」状态与事务。
 *
 * 开启：写入新的活动区间（source→target），并把该账户在告警/通知/运行时状态里的
 * (accountId, currency) 配置键从 source 迁到 target，保持启用状态与位次不丢。
 * 关闭：冻结当前区间，配置键迁回 source。
 *
 * 只改「读取/消费边界」的派生数据；历史表由刷新提交按区间写入 target 币种，并用
 * source_* 字段保留原币金额与汇率，供充值/消耗判定使用。
 */
class AccountConversionRepository(
    private val database: WalletDatabase,
    private val ratePrefs: CurrencyConversionPrefs,
    private val rateFetcher: com.balancesentinel.app.data.fx.ExchangeRateFetcher =
        com.balancesentinel.app.data.fx.ExchangeRateFetcher(ratePrefs)
) {

    constructor(context: Context) : this(
        WalletDatabaseProvider.get(context),
        CurrencyConversionPrefs(context)
    )

    suspend fun active(accountId: String): AccountConversionIntervalEntity? =
        database.accountConversionIntervalDao().activeForAccount(accountId)

    suspend fun all(accountId: String): List<AccountConversionIntervalEntity> =
        database.accountConversionIntervalDao().forAccount(accountId)

    /** 读取当前活动折算上下文；没有开关或没有汇率时返回 null。 */
    suspend fun context(accountId: String): ConversionContext? {
        val interval = active(accountId) ?: return null
        val rate = ratePrefs.cachedRate() ?: return null
        return ConversionContext(interval, rate)
    }

    suspend fun enable(
        accountId: String,
        sourceCurrency: String,
        targetCurrency: String,
        now: Long = System.currentTimeMillis()
    ): ConversionToggleResult {
        val source = sourceCurrency.uppercase()
        val target = targetCurrency.uppercase()
        if (ConversionRate.otherCurrency(source) != target) {
            return ConversionToggleResult.UnsupportedCurrency(source, target)
        }
        // 开启前保证有当日汇率，避免历史混币；允许一次在线拉取。
        if (ratePrefs.cachedRate() == null) {
            runCatching { rateFetcher.refreshIfNeeded(now) }
        }
        return database.withTransaction {
            if (ratePrefs.cachedRate() == null) {
                return@withTransaction ConversionToggleResult.MissingRate
            }
            val existing = database.accountConversionIntervalDao().activeForAccount(accountId)
            if (existing != null) {
                return@withTransaction ConversionToggleResult.AlreadyEnabled(existing)
            }
            val seq = (database.accountConversionIntervalDao().maxSeq(accountId) ?: -1) + 1
            val interval = AccountConversionIntervalEntity(
                accountId = accountId,
                seq = seq,
                sourceCurrency = source,
                targetCurrency = target,
                startedAt = now,
                frozenAt = null
            )
            database.accountConversionIntervalDao().upsert(interval)
            migrateSettings(accountId, source, target)
            ConversionToggleResult.Enabled(interval)
        }
    }

    suspend fun disable(
        accountId: String,
        now: Long = System.currentTimeMillis()
    ): ConversionToggleResult = database.withTransaction {
        val active = database.accountConversionIntervalDao().activeForAccount(accountId)
            ?: return@withTransaction ConversionToggleResult.AlreadyDisabled
        val frozen = active.copy(frozenAt = now)
        database.accountConversionIntervalDao().upsert(frozen)
        migrateSettings(accountId, active.targetCurrency.uppercase(), active.sourceCurrency.uppercase())
        ConversionToggleResult.Disabled(frozen)
    }

    /**
     * 把该账户的 (accountId, currency) 配置键从 [from] 迁到 [to]。
     * 运行时状态双向都删除，避免旧 anchor 在切回后复活。
     */
    private suspend fun migrateSettings(accountId: String, from: String, to: String) {
        val settings = database.settingsDao()
        val fromUpper = from.uppercase()
        val toUpper = to.uppercase()

        val alertSettings = settings.getAccountAlertSettings()
        val sourceRow = alertSettings.firstOrNull {
            it.accountId == accountId && it.currency.uppercase() == fromUpper
        }
        if (sourceRow != null) {
            val targetRow = alertSettings.firstOrNull {
                it.accountId == accountId && it.currency.uppercase() == toUpper
            }
            val merged = AccountAlertSettingEntity(
                accountId = accountId,
                currency = toUpper,
                balanceAlertEnabled = sourceRow.balanceAlertEnabled || targetRow?.balanceAlertEnabled == true,
                changeAlertEnabled = sourceRow.changeAlertEnabled || targetRow?.changeAlertEnabled == true
            )
            val rewritten = alertSettings.filterNot {
                it.accountId == accountId &&
                    (it.currency.uppercase() == fromUpper || it.currency.uppercase() == toUpper)
            } + merged
            settings.replaceAccountAlertSettings(rewritten)
        }

        val runtimeStates = settings.getAlertRuntimeStates()
        val keptRuntime = runtimeStates.filterNot {
            it.accountId == accountId &&
                (it.currency.uppercase() == fromUpper || it.currency.uppercase() == toUpper)
        }
        if (keptRuntime.size != runtimeStates.size) {
            settings.replaceAlertRuntimeStates(keptRuntime)
        }

        val selections = settings.getNotificationSelections()
        val selection = selections.firstOrNull {
            it.accountId == accountId && it.currency.uppercase() == fromUpper
        }
        if (selection != null) {
            val targetExists = selections.any {
                it.accountId == accountId && it.currency.uppercase() == toUpper
            }
            val rewritten = if (targetExists) {
                selections.filterNot {
                    it.accountId == accountId && it.currency.uppercase() == fromUpper
                }
            } else {
                selections.map { row ->
                    if (row.accountId == accountId && row.currency.uppercase() == fromUpper) {
                        row.copy(currency = toUpper)
                    } else {
                        row
                    }
                }
            }
            settings.replaceNotificationSelections(rewritten)
        }
    }
}