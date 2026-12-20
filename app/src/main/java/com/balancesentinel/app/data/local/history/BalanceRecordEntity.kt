package com.balancesentinel.app.data.local.history

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.balancesentinel.app.data.local.account.AccountEntity

enum class BalanceRecordSource {
    REFRESH,
    IMPORT,
    LEGACY_MIGRATION;

    companion object {
        fun fromStorage(value: String): BalanceRecordSource = entries.firstOrNull {
            it.name == value
        } ?: throw IllegalArgumentException("Unknown BalanceRecordSource: $value")
    }
}

@Entity(
    tableName = "balance_records",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["account_id", "currency", "recorded_at", "id"]),
        Index(value = ["recorded_at", "id"]),
        Index(
            value = ["migration_operation_id", "migration_source_ordinal"],
            unique = true
        )
    ]
)
data class BalanceRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "account_id")
    val accountId: String,
    val currency: String,
    @ColumnInfo(name = "recorded_at")
    val recordedAt: Long,
    @ColumnInfo(name = "total_balance")
    val totalBalance: Double,
    @ColumnInfo(name = "granted_balance", defaultValue = "0.0")
    val grantedBalance: Double = 0.0,
    @ColumnInfo(name = "topped_up_balance", defaultValue = "0.0")
    val toppedUpBalance: Double = 0.0,
    @ColumnInfo(defaultValue = "'REFRESH'")
    val source: BalanceRecordSource = BalanceRecordSource.REFRESH,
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
