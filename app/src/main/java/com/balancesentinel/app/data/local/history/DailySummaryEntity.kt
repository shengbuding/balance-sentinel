package com.balancesentinel.app.data.local.history

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import com.balancesentinel.app.data.local.account.AccountEntity

@Entity(
    tableName = "daily_summaries",
    primaryKeys = ["date", "account_id", "currency", "identity_discriminator"],
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["account_id", "currency", "date"]),
        Index(
            value = ["migration_operation_id", "migration_source_ordinal"],
            unique = true
        )
    ]
)
data class DailySummaryEntity(
    val date: String,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    val currency: String,
    @ColumnInfo(name = "open_balance")
    val openBalance: Double,
    @ColumnInfo(name = "close_balance")
    val closeBalance: Double,
    @ColumnInfo(name = "consumed_balance")
    val consumedBalance: Double,
    @ColumnInfo(name = "topped_up_balance")
    val toppedUpBalance: Double,
    @ColumnInfo(name = "granted_balance", defaultValue = "0.0")
    val grantedBalance: Double = 0.0,
    @ColumnInfo(name = "average_balance")
    val averageBalance: Double,
    @ColumnInfo(name = "sample_count")
    val sampleCount: Int,
    @ColumnInfo(name = "topped_up_balance_close", defaultValue = "0.0")
    val toppedUpBalanceClose: Double = 0.0,
    @ColumnInfo(name = "granted_balance_close", defaultValue = "0.0")
    val grantedBalanceClose: Double = 0.0,
    @ColumnInfo(name = "generated_at")
    val generatedAt: Long,
    @ColumnInfo(name = "identity_discriminator", defaultValue = "''")
    val identityDiscriminator: String = "",
    @ColumnInfo(name = "migration_operation_id", defaultValue = "NULL")
    val migrationOperationId: String? = null,
    @ColumnInfo(name = "migration_source_ordinal", defaultValue = "NULL")
    val migrationSourceOrdinal: Int? = null,
    /** 折算前的源金额（仅重定基账户有值），用于按原币计算充值/消耗。 */
    @ColumnInfo(name = "source_amount", defaultValue = "NULL")
    val sourceAmount: Double? = null,
    @ColumnInfo(name = "source_currency", defaultValue = "NULL")
    val sourceCurrency: String? = null,
    /** 折算所用汇率（1 source = fxRate target）与业务日期。 */
    @ColumnInfo(name = "fx_rate", defaultValue = "NULL")
    val fxRate: Double? = null,
    @ColumnInfo(name = "fx_date", defaultValue = "NULL")
    val fxDate: String? = null
)
