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
        ORDER BY reconciledAtEpochMillis DESC
        """
    )
    fun observeAllReconciliations(): Flow<List<ReconciliationRecordEntity>>

    @Query("SELECT * FROM reconciliation_records WHERE id = :recordId")
    suspend fun getReconciliationById(recordId: String): ReconciliationRecordEntity?

    @Query(
        """
        SELECT * FROM reconciliation_records
        WHERE adjustmentTransactionId = :transactionId
        LIMIT 1
        """
    )
    suspend fun getReconciliationByAdjustmentTransactionId(
        transactionId: String
    ): ReconciliationRecordEntity?

    @Query(
        """
        SELECT * FROM reconciliation_records
        WHERE accountId = :accountId
        ORDER BY reconciledAtEpochMillis DESC
        LIMIT 1
        """
    )
    suspend fun getLatestReconciliationForAccount(accountId: String): ReconciliationRecordEntity?

    @Query(
        """
        SELECT * FROM reconciliation_records
        WHERE accountId = :accountId
          AND status != 'REVERSED'
        ORDER BY reconciledAtEpochMillis DESC
        LIMIT 1
        """
    )
    suspend fun getLatestActiveReconciliationForAccount(
        accountId: String
    ): ReconciliationRecordEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReconciliationRecord(record: ReconciliationRecordEntity)

    @Query(
        """
        UPDATE reconciliation_records
        SET status = 'REVERSED',
            reversedAtEpochMillis = :reversedAtEpochMillis,
            reversalTransactionId = :reversalTransactionId
        WHERE id = :recordId
          AND status = 'ADJUSTMENT_POSTED'
          AND reversalTransactionId IS NULL
        """
    )
    suspend fun markReconciliationReversed(
        recordId: String,
        reversedAtEpochMillis: Long,
        reversalTransactionId: String
    ): Int
}
