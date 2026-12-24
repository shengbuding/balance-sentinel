package com.balancesentinel.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.balancesentinel.app.R
import com.balancesentinel.app.data.api.ProviderType
import com.balancesentinel.app.data.api.QuotaPeriodSnapshot
import com.balancesentinel.app.data.api.quotaPeriodRank
import com.balancesentinel.app.data.model.BalanceResponse
import com.balancesentinel.app.ui.icons.ProviderIcons
import com.balancesentinel.app.ui.theme.WalletColors
import com.balancesentinel.app.ui.viewmodel.AccountRefreshUiState
import com.balancesentinel.app.util.LocalizedFormatter

/**
 * 账户余额卡片（支持多供应商）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccountBalanceCard(
    accountLabel: String,
    accountId: String,
    providerType: ProviderType,
    balance: BalanceResponse?,
    now: Long,
    onLongPress: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    accountMutationsEnabled: Boolean = true,
    accountRefreshEnabled: Boolean = true,
    onRefresh: () -> Unit = {},
    refreshState: AccountRefreshUiState = AccountRefreshUiState()
) {
    val context = LocalContext.current
    val providerName = stringResource(providerType.displayNameResource())
    val cardDescription = stringResource(R.string.account_card_long_press_delete, accountLabel)
    val formatter = remember(context, context.resources.configuration.locales[0]) {
        LocalizedFormatter(context)
    }
    val effectiveLoading = refreshState.isLoading
    val effectiveDataTimestamp = refreshState.dataTimestamp ?: refreshState.lastSuccessAt ?: 0L
    var showMenu by remember { mutableStateOf(false) }
    var showDebugDialog by remember { mutableStateOf(false) }

    // 调试对话框
    if (showDebugDialog) {
        DebugDialog(
            accountId = accountId,
            accountLabel = accountLabel,
            onDismiss = { showDebugDialog = false },
            onRefresh = onRefresh,
            isRefreshing = effectiveLoading
        )
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = cardDescription
            }
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    if (accountMutationsEnabled) onLongPress()
                }
            )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 顶部：供应商图标 + 账户名 + 菜单
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                // 左侧：供应商图标 + 账户信息
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 供应商图标（带背景）
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(ProviderIcons.getColor(providerType)).copy(alpha = 0.1f),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = ProviderIcons.getIcon(providerType),
                            contentDescription = providerName,
                            tint = Color(ProviderIcons.getColor(providerType)),
                            modifier = Modifier
                                .padding(12.dp)
                                .size(24.dp)
                        )
                    }

                    // 账户名称和供应商
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            accountLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            providerName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 右侧：加载指示器 + 状态 + 菜单
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 菜单按钮
                    Box {
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.account_more_actions),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.account_refresh)) },
                                enabled = accountRefreshEnabled,
                                onClick = {
                                    showMenu = false
                                    onRefresh()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.account_edit)) },
                                enabled = accountMutationsEnabled,
                                onClick = {
                                    showMenu = false
                                    onEdit()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.account_debug)) },
                                onClick = {
                                    showMenu = false
                                    showDebugDialog = true
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.account_delete), color = MaterialTheme.colorScheme.error) },
                                enabled = accountMutationsEnabled,
                                onClick = {
                                    showMenu = false
                                    onDelete()
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            )
                        }
                    }
                }
            }


            Spacer(modifier = Modifier.height(16.dp))

            // 余额内容区域
            when {
                effectiveLoading -> {
                    // 加载状态
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                stringResource(R.string.loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                balance != null -> {
                    // 有余额数据
                    // 状态芯片 + 刷新时间
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusChip(
                            available = balance.isAvailable,
                            hasBalance = balance.balanceInfos.isNotEmpty()
                        )
                        if (effectiveDataTimestamp > 0) {
                            Text(
                                formatter.formatRelativeTime(effectiveDataTimestamp, now),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (refreshState.errorMessage != null) {
                        if (refreshState.subscriptionExpired) {
                            SubscriptionExpiredNotice(MaterialTheme.typography.bodySmall)
                        } else if (refreshState.webPageResponse) {
                            WebPageResponseNotice(MaterialTheme.typography.bodySmall)
                        } else if (refreshState.certificatePinRotated) {
                            CertificateRotatedNotice(MaterialTheme.typography.bodySmall)
                        } else if (refreshState.proxyIntercepted) {
                            ProxyInterceptionNotice(MaterialTheme.typography.bodySmall)
                        } else {
                            Text(
                                refreshState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else if (refreshState.stale) {
                        Text(
                            stringResource(R.string.home_query_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 币种余额列表
                    if (balance.balanceInfos.isEmpty()) {
                        Text(
                            stringResource(R.string.home_no_data),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        balance.balanceInfos
                            .sortedByDescending { it.totalBalance.toDoubleOrNull() ?: 0.0 }
                            .forEach { info ->
                                BalanceInfoCard(info, formatter)
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                    }
                }
                refreshState.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (refreshState.subscriptionExpired) {
                            SubscriptionExpiredNotice(
                                style = MaterialTheme.typography.bodyMedium,
                                centered = true
                            )
                        } else if (refreshState.webPageResponse) {
                            WebPageResponseNotice(
                                style = MaterialTheme.typography.bodyMedium,
                                centered = true
                            )
                        } else if (refreshState.certificatePinRotated) {
                            CertificateRotatedNotice(
                                style = MaterialTheme.typography.bodyMedium,
                                centered = true
                            )
                        } else if (refreshState.proxyIntercepted) {
                            ProxyInterceptionNotice(
                                style = MaterialTheme.typography.bodyMedium,
                                centered = true
                            )
                        } else {
                            Text(
                                refreshState.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
                refreshState.stale && effectiveDataTimestamp > 0 -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(R.string.home_query_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                effectiveDataTimestamp > 0 -> {
                    // 曾经查询过但失败了
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                stringResource(R.string.home_query_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                formatter.formatRelativeTime(effectiveDataTimestamp, now),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> {
                    // 从未查询过
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            stringResource(R.string.account_waiting_refresh),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * An expired subscription is not a failure the user can retry away: the key is fine and only
 * the plan lapsed. Paint it as a warning that names the next action instead of the red
 * "query failed" text used for transport and credential errors.
 */
/**
 * 上游换了证书：提示语必须说「更新应用」，因为这是唯一有效的动作。
 * 用户关掉「强制 HTTPS」会把全部账户的证书固定一起拆掉，等于为了一个可以靠更新解决的问题
 * 去削弱所有账户的防护 —— 所以这里不提那个开关。
 */
@Composable
private fun CertificateRotatedNotice(
    style: TextStyle,
    centered: Boolean = false
) {
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            stringResource(R.string.home_query_failed_pin_rotated),
            style = style,
            color = WalletColors.warningText
        )
        Text(
            stringResource(R.string.home_query_failed_pin_rotated_hint),
            style = MaterialTheme.typography.labelSmall,
            color = WalletColors.warningTextDim
        )
    }
}

/**
 * 代理插了证书：对端证书的主题与 DeepSeek 毫无关系，说明流量被中间人换过。
 * 这里的下一步是用户自己的网络选择，所以指向设置里的那个开关。
 */
@Composable
private fun ProxyInterceptionNotice(
    style: TextStyle,
    centered: Boolean = false
) {
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            stringResource(R.string.home_query_failed_proxy_intercepted),
            style = style,
            color = WalletColors.warningText
        )
        Text(
            stringResource(R.string.home_query_failed_proxy_intercepted_hint),
            style = MaterialTheme.typography.labelSmall,
            color = WalletColors.warningTextDim
        )
    }
}

@Composable
private fun SubscriptionExpiredNotice(
    style: TextStyle,
    centered: Boolean = false
) {
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            stringResource(R.string.home_query_failed_subscription_expired),
            style = style,
            color = WalletColors.warningText
        )
        Text(
            stringResource(R.string.home_query_failed_subscription_expired_hint),
            style = MaterialTheme.typography.labelSmall,
            color = WalletColors.warningTextDim
        )
    }
}

/**
 * 接口把网页（HTML）当成余额数据返回了。
 *
 * 用户的请求本身没有发错，也不是「网络不好」：服务端返回的是登录页、风控跳转页，
 * 或者接口地址已经失效。所以这里不能只把原始英文错误摆出来，而要给出中文结论和
 * 可执行的一步：核对账户里的接口地址，或稍后再试。
 */
@Composable
private fun WebPageResponseNotice(
    style: TextStyle,
    centered: Boolean = false
) {
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            stringResource(R.string.home_query_failed_web_page),
            style = style,
            color = WalletColors.warningText
        )
        Text(
            stringResource(R.string.home_query_failed_web_page_hint),
            style = MaterialTheme.typography.labelSmall,
            color = WalletColors.warningTextDim
        )
    }
}

// ═══════════════════════════════════════════════════════════
// 状态芯片
// ═══════════════════════════════════════════════════════════

@Composable
private fun StatusChip(available: Boolean, hasBalance: Boolean = true) {
    val (backgroundColor, textColor, text) = when {
        !hasBalance -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.account_status_no_data)
        )
        available -> Triple(
            WalletColors.success.copy(alpha = 0.15f),
            WalletColors.success,
            stringResource(R.string.home_status_available)
        )
        else -> Triple(
            MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.error,
            stringResource(R.string.home_status_insufficient)
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = backgroundColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 状态指示点
            Surface(
                modifier = Modifier.size(8.dp),
                shape = RoundedCornerShape(4.dp),
                color = textColor
            ) {}
            // 状态文本
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════
// 余额信息卡片
// ═══════════════════════════════════════════════════════════

@Composable
private fun BalanceInfoCard(
    info: com.balancesentinel.app.data.model.BalanceInfo,
    formatter: LocalizedFormatter
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            val quotaPeriods = info.quota?.ordered().orEmpty()
            if (quotaPeriods.isNotEmpty()) {
                QuotaBalanceDetails(quotaPeriods)
            } else {
                // 币种和总额
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 币种标签
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                    ) {
                        Text(
                            info.currency,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    // 总额
                    Text(
                        formatter.formatAmount(info.totalBalance),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 赠送和充值明细
            if (quotaPeriods.isEmpty() &&
                (info.grantedBalance.isNotBlank() || info.toppedUpBalance.isNotBlank())
            ) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    if (info.grantedBalance.isNotBlank()) {
                        DetailItem(
                            label = stringResource(R.string.balance_granted_label),
                            value = formatter.formatAmount(info.grantedBalance),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (info.toppedUpBalance.isNotBlank()) {
                        DetailItem(
                            label = stringResource(R.string.balance_topped_up_label),
                            value = formatter.formatAmount(info.toppedUpBalance),
                            modifier = Modifier.weight(1f),
                            alignment = Alignment.End
                        )
                    }
                }
            }

            if (info.displayFields.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                )
                Spacer(modifier = Modifier.height(10.dp))
                info.displayFields.entries.forEach { (label, value) ->
                    DetailItem(label = label, value = value, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun QuotaBalanceDetails(periods: List<QuotaPeriodSnapshot>) {
    Text(
        text = stringResource(R.string.insights_quota_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
    periods.forEachIndexed { index, period ->
        if (index > 0) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
            )
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }
        QuotaBalancePeriodRow(period)
    }
}

@Composable
private fun QuotaBalancePeriodRow(period: QuotaPeriodSnapshot) {
    val periodName = when (quotaPeriodRank(period.id)) {
        0 -> stringResource(R.string.insights_quota_rolling_5h)
        1 -> stringResource(R.string.insights_quota_weekly)
        2 -> stringResource(R.string.insights_quota_monthly)
        else -> period.id
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("account_quota_period_${period.id}"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = periodName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    R.string.insights_quota_reset,
                    period.resetsAt?.takeIf(String::isNotBlank)
                        ?: stringResource(R.string.insights_quota_no_reset)
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(R.string.insights_quota_remaining, period.remainingPercent),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = WalletColors.success
            )
            Text(
                text = stringResource(R.string.insights_quota_used, period.usedPercent),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════
// 明细项
// ═══════════════════════════════════════════════════════════

@Composable
private fun DetailItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.Start
) {
    Column(
        modifier = modifier,
        horizontalAlignment = alignment
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
