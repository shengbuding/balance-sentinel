package com.balancesentinel.app.data.refresh

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.balancesentinel.app.data.api.BalanceEntry
import com.balancesentinel.app.data.api.PERCENTAGE_CURRENCY
import com.balancesentinel.app.data.api.cache.ProviderCache
import com.balancesentinel.app.data.conversion.AccountConversionRepository
import com.balancesentinel.app.data.conversion.ConversionContext
import com.balancesentinel.app.data.model.AccountInfo
import com.balancesentinel.app.data.model.RawRecord
import com.balancesentinel.app.data.model.RefreshLogEntry
import com.balancesentinel.app.data.model.RefreshLogType
import com.balancesentinel.app.data.model.UsageSnapshot
import com.balancesentinel.app.data.repository.AlertChecker
import com.balancesentinel.app.data.repository.DataMutationCoordinator
import com.balancesentinel.app.data.repository.RoomRefreshPersistence
import com.balancesentinel.app.data.local.WalletDatabaseProvider
import com.balancesentinel.app.widget.AccountBalance
import com.balancesentinel.app.widget.BalanceWidgetDataStore
import com.balancesentinel.app.widget.StaticWidgetProvider_2x1
import com.balancesentinel.app.widget.StaticWidgetProvider_2x2
import com.balancesentinel.app.widget.StaticWidgetProvider_3x1
import com.balancesentinel.app.widget.StaticWidgetProvider_4x2
import com.balancesentinel.app.widget.StaticWidgetProvider_5x1
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException

fun interface RefreshAlertDispatcher {
    fun check(account: AccountInfo, balance: BalanceEntry)
}

fun interface WidgetRedrawNotifier {
    fun notifyRedraw()
}

class RefreshResultCommitter(
    private val context: Context,
    private val accountStore: RefreshAccountStore,
    private val providerCache: ProviderCache = ProviderCache(context),
    private val alertDispatcher: RefreshAlertDispatcher = AndroidRefreshAlertDispatcher(context),
    private val widgetRedrawNotifier: WidgetRedrawNotifier = AndroidWidgetRedrawNotifier(context),
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val roomPersistence: RoomRefreshPersistence =
        RoomRefreshPersistence(WalletDatabaseProvider.get(context)),
    private val afterPersistenceWrite: () -> Unit = {},
    private val runRecorder: RefreshRunRecorder? = null,
    private val conversionRepository: AccountConversionRepository = AccountConversionRepository(context),
    private val staleProjection: suspend (String, RefreshFailure) -> AccountRefreshResult =
        { accountId, failure -> AccountRefreshResult.Failed(accountId, failure) }
) : RefreshCommitter {

    override val recordsRunOutcome: Boolean = runRecorder != null

    override suspend fun commit(
        request: RefreshRequest,
        fetched: BalanceFetchResult.Success,
        isLatest: () -> Boolean
    ): AccountRefreshResult = RefreshMutationBarrier.withRefreshCommitSuspend {
        RefreshDiagnostics.record(
            stage = RefreshDiagnosticStage.DATA_MUTATION_WAIT,
            runId = request.runId,
            accountId = request.accountId,
            trigger = request.trigger,
            generation = request.token,
            timestamp = wallClock()
        )
        DataMutationCoordinator.withMutationSuspend {
        RefreshDiagnostics.record(
            stage = RefreshDiagnosticStage.DATA_MUTATION_ENTERED,
            runId = request.runId,
            accountId = request.accountId,
            trigger = request.trigger,
            generation = request.token,
            timestamp = wallClock()
        )
        if (!isLatest()) return@withMutationSuspend recordTerminal(request, stale(request.accountId))
        val account = try {
            accountStore.getAccount(request.accountId)
        } catch (_: Exception) {
            return@withMutationSuspend recordFailure(request, RefreshFailure.PersistenceFailure("Refresh data could not be saved"))
        }
        if (
            account == null ||
            account.id != request.accountId ||
            account.revision != request.revision
        ) {
            return@withMutationSuspend recordTerminal(request, stale(request.accountId))
        }
        if (fetched.balance.balances.any { !it.hasPersistableAmounts() }) {
            return@withMutationSuspend recordFailure(request, RefreshFailure.ResponseSchemaFailure("Balance response schema is invalid"))
        }

        try {
            val currentAccount = try {
                accountStore.getAccount(request.accountId)
            } catch (_: Exception) {
                return@withMutationSuspend recordFailure(request, RefreshFailure.PersistenceFailure("Refresh data could not be saved"))
            }
            if (
                !isLatest() ||
                currentAccount == null ||
                currentAccount.id != request.accountId ||
                currentAccount.revision != request.revision
            ) {
                return@withMutationSuspend recordTerminal(request, stale(request.accountId))
            }

            val conversion = resolveConversion(account.id)
            val effectiveBalances = fetched.balance.balances.map { entry ->
                conversion?.convert(entry) ?: entry
            }
            val effective = fetched.balance.copy(balances = effectiveBalances)
            try {
                val rawTimestamp = wallClock()
                val rawBatch = fetched.balance.balances.map { entry ->
                    entry.toRawRecord(account.id, rawTimestamp, conversion)
                }
                val logs = effectiveBalances.map { entry ->
                    entry.toRefreshLog(request.trigger, account, effective.isAvailable, fetched.completedAt)
                }
                val usage = UsageSnapshot(account.id, fetched.completedAt, records = emptyList())
                val committed = AccountRefreshResult.Committed(
                    request.accountId,
                    effective,
                    fetched.completedAt
                )
                RefreshDiagnostics.record(
                    stage = RefreshDiagnosticStage.ROOM_COMMIT_STARTED,
                    runId = request.runId,
                    accountId = request.accountId,
                    trigger = request.trigger,
                    generation = request.token,
                    timestamp = wallClock()
                )
                val persistedResult = if (runRecorder != null && request.runId != null) {
                    runRecorder.recordAccount(request.runId, request, committed) {
                        roomPersistence.commit(
                            rawBatch,
                            listOf(usage),
                            logs,
                            "refresh:${fetched.completedAt}",
                            account.id
                        )
                    }
                } else {
                    roomPersistence.commit(
                        rawBatch,
                        listOf(usage),
                        logs,
                        "refresh:${fetched.completedAt}",
                        account.id
                    )
                    committed
                }
                RefreshDiagnostics.record(
                    stage = RefreshDiagnosticStage.ROOM_COMMIT_COMPLETED,
                    runId = request.runId,
                    accountId = request.accountId,
                    trigger = request.trigger,
                    generation = request.token,
                    timestamp = wallClock(),
                    detail = persistedResult.javaClass.simpleName
                )

                if (persistedResult !is AccountRefreshResult.Committed) {
                    return@withMutationSuspend persistedResult
                }

                // Cache/widget state is published only after the durable Room transaction succeeds.
                try {
                    providerCache.put(account.providerType, account.id, effective)
                } catch (_: Exception) {
                    // Provider cache is a best-effort optimization and must not
                    // prevent the durable widget projection from being published.
                }
                try {
                    BalanceWidgetDataStore.replaceAccountBalances(
                        context,
                        account.id,
                        effectiveBalances.map { entry ->
                            entry.toWidgetBalance(account, effective.isAvailable, fetched.completedAt)
                        }
                    )
                    afterPersistenceWrite()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Durable Room success is terminal. A projection failure must not
                    // contradict the committed ledger result.
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withMutationSuspend recordFailure(request, RefreshFailure.PersistenceFailure("Refresh data could not be saved"))
            }

            effectiveBalances.forEach { entry ->
                runCatching { alertDispatcher.check(account, entry) }
            }
            runCatching { widgetRedrawNotifier.notifyRedraw() }
            AccountRefreshResult.Committed(request.accountId, effective, fetched.completedAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            recordFailure(request, RefreshFailure.PersistenceFailure("Refresh data could not be saved"))
        }
        }
    }

    private suspend fun recordTerminal(
        request: RefreshRequest,
        result: AccountRefreshResult
    ): AccountRefreshResult =
        if (runRecorder != null && request.runId != null) {
            runRecorder.recordAccount(request.runId, request, result)
        } else {
            result
        }

    private suspend fun recordFailure(
        request: RefreshRequest,
        failure: RefreshFailure
    ): AccountRefreshResult {
        val projected = try {
            staleProjection(request.accountId, failure)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AccountRefreshResult.Failed(request.accountId, failure)
        }
        return recordTerminal(request, projected)
    }

    private fun BalanceEntry.toWidgetBalance(
        account: AccountInfo,
        available: Boolean,
        completedAt: Long
    ) = AccountBalance(
        accountId = account.id,
        label = account.label,
        totalBalance = totalBalance.toString(),
        currency = currency,
        isAvailable = available,
        grantedBalance = grantedBalance?.toString().orEmpty(),
        toppedUpBalance = toppedUpBalance?.toString().orEmpty(),
        displayFields = displayFields,
        quota = quota,
        lastUpdated = completedAt
    )

    private suspend fun resolveConversion(accountId: String): ConversionContext? =
        runCatching { conversionRepository.context(accountId) }.getOrNull()

    private fun BalanceEntry.toRawRecord(
        accountId: String,
        timestamp: Long,
        conversion: ConversionContext?
    ): RawRecord {
        if (currency == PERCENTAGE_CURRENCY && quota != null) {
            // The legacy three numeric columns are retained as a compact history
            // transport for quota windows: monthly, weekly, rolling 5h.
            return RawRecord(
                accountId = accountId,
                timestamp = timestamp,
                currency = currency,
                totalBalance = quota.remaining("monthly").toFloat(),
                grantedBalance = quota.remaining("weekly").toFloat(),
                toppedUpBalance = quota.remaining("rolling_5h").toFloat()
            )
        }
        if (conversion != null && conversion.appliesTo(this)) {
            val effective = conversion.convert(this)
            return RawRecord(
                accountId = accountId,
                timestamp = timestamp,
                currency = effective.currency,
                totalBalance = effective.totalBalance.toFloat(),
                grantedBalance = effective.grantedBalance?.toFloat() ?: 0f,
                toppedUpBalance = effective.toppedUpBalance?.toFloat() ?: 0f,
                sourceAmount = totalBalance.toFloat(),
                sourceCurrency = currency.uppercase(),
                fxRate = conversion.rate.usdToCny.toDouble(),
                fxDate = conversion.rate.rateDate
            )
        }
        return RawRecord(
            accountId = accountId,
            timestamp = timestamp,
            currency = currency,
            totalBalance = totalBalance.toFloat(),
            grantedBalance = grantedBalance?.toFloat() ?: 0f,
            toppedUpBalance = toppedUpBalance?.toFloat() ?: 0f
        )
    }

    private fun BalanceEntry.toRefreshLog(
        trigger: RefreshTrigger,
        account: AccountInfo,
        available: Boolean,
        completedAt: Long
    ) = RefreshLogEntry(
        id = nextLogId(completedAt),
        type = when (trigger) {
            RefreshTrigger.MANUAL_ALL, RefreshTrigger.MANUAL_ACCOUNT -> RefreshLogType.MANUAL
            else -> RefreshLogType.AUTO
        },
        totalBalance = totalBalance.toString(),
        currency = currency,
        isAvailable = available,
        grantedBalance = grantedBalance?.toString().orEmpty(),
        toppedUpBalance = toppedUpBalance?.toString().orEmpty(),
        timestamp = completedAt,
        message = account.label
    )

    private fun stale(accountId: String) = AccountRefreshResult.Stale(
        accountId,
        RefreshFailure.AccountStale("Refresh result is stale")
    )

    private fun persistenceFailure(accountId: String) = AccountRefreshResult.Failed(
        accountId,
        RefreshFailure.PersistenceFailure("Refresh data could not be saved")
    )

    private fun responseSchemaFailure(accountId: String) = AccountRefreshResult.Failed(
        accountId,
        RefreshFailure.ResponseSchemaFailure("Balance response schema is invalid")
    )

    private companion object {
        val LOG_ID = AtomicLong(System.currentTimeMillis())

        fun nextLogId(completedAt: Long): Long = LOG_ID.updateAndGet { previous ->
            maxOf(previous + 1, completedAt)
        }
    }
}

private class AndroidRefreshAlertDispatcher(
    private val context: Context
) : RefreshAlertDispatcher {
    override fun check(account: AccountInfo, balance: BalanceEntry) {
        if (balance.currency == PERCENTAGE_CURRENCY) return
        val amount = balance.totalBalance.toString()
        AlertChecker.checkPublished(context, account.id, amount, balance.currency, account.label)
        AlertChecker.checkChangePublished(context, account.id, amount, balance.currency, account.label)
    }
}

private class AndroidWidgetRedrawNotifier(context: Context) : WidgetRedrawNotifier {
    private val appContext = context.applicationContext

    override fun notifyRedraw() {
        val manager = AppWidgetManager.getInstance(appContext)
        WIDGET_PROVIDERS.forEach { providerClass ->
            val ids = manager.getAppWidgetIds(ComponentName(appContext, providerClass))
            if (ids.isNotEmpty()) {
                appContext.sendBroadcast(
                    Intent(appContext, providerClass).apply {
                        action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                        putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                    }
                )
            }
        }
    }

    private companion object {
        val WIDGET_PROVIDERS = listOf(
            StaticWidgetProvider_2x1::class.java,
            StaticWidgetProvider_2x2::class.java,
            StaticWidgetProvider_3x1::class.java,
            StaticWidgetProvider_4x2::class.java,
            StaticWidgetProvider_5x1::class.java
        )
    }
}
