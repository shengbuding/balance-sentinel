package com.balancesentinel.app.data.local.conversion

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.balancesentinel.app.data.local.account.AccountEntity

/**
 * 账户币种重定基（rebasing）区间。
 *
 * 每次打开/关闭折算开关都会产生一个新区间：
 *  - [frozenAt] == null 的行为当前活动区间（账户真实币种 = [targetCurrency]）；
 *  - 关闭开关后该行被写入 [frozenAt]，成为可查看的冻结区间，账户回到 [sourceCurrency] 并开启新区间。
 *
 * 历史数据按区间归属：当前区间的记录写入 target 币种，冻结区间的记录保持原样不再更新。
 */
@Entity(
    tableName = "account_conversion_intervals",
    primaryKeys = ["account_id", "seq"],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["account_id"])]
)
data class AccountConversionIntervalEntity(
    @ColumnInfo(name = "account_id")
    val accountId: String,
    /** 账户内自增的区间序号，从 0 开始。 */
    val seq: Int,
    /** 重定基前的原币种（如 USD）。 */
    @ColumnInfo(name = "source_currency")
    val sourceCurrency: String,
    /** 重定基后的真实币种（如 CNY）。 */
    @ColumnInfo(name = "target_currency")
    val targetCurrency: String,
    @ColumnInfo(name = "started_at")
    val startedAt: Long,
    /** 为空表示当前活动区间；非空表示该区间已被冻结。 */
    @ColumnInfo(name = "frozen_at", defaultValue = "NULL")
    val frozenAt: Long? = null
)