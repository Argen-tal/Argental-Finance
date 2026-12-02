package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReconciliationDao {

    @Query(
        """
        SELECT * FROM reconciliation_records
        WHERE accountId = :accountId
        ORDER BY reconciledAtEpochMillis DESC
        """
    )
    fun observeReconciliationsForAccount(accountId: String): Flow<List<ReconciliationRecordEntity>>

    @Query(
        """
        SELECT * FROM reconciliation_records
        WHERE accountId = :accountId
        ORDER BY reconciledAtEpochMillis DESC
        LIMIT 1
        """
    )
    suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity)
}
