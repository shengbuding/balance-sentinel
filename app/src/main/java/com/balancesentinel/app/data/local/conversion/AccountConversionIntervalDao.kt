package com.balancesentinel.app.data.local.conversion

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AccountConversionIntervalDao {

    @Query(
        "SELECT * FROM account_conversion_intervals " +
            "WHERE account_id = :accountId ORDER BY seq"
    )
    suspend fun forAccount(accountId: String): List<AccountConversionIntervalEntity>

    @Query(
        "SELECT * FROM account_conversion_intervals " +
            "WHERE account_id = :accountId AND frozen_at IS NULL LIMIT 1"
    )
    suspend fun activeForAccount(accountId: String): AccountConversionIntervalEntity?

    @Query(
        "SELECT MAX(seq) FROM account_conversion_intervals WHERE account_id = :accountId"
    )
    suspend fun maxSeq(accountId: String): Int?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(interval: AccountConversionIntervalEntity)

    @Query("DELETE FROM account_conversion_intervals WHERE account_id = :accountId")
    suspend fun deleteForAccount(accountId: String)
}