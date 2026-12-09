package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.argental.finance.data.local.entity.ImportBatchEntity
import com.argental.finance.data.local.entity.ImportBatchItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ImportBatchDao {

    @Query("SELECT * FROM import_batches ORDER BY committedAtEpochMillis DESC")
    fun observeAllBatches(): Flow<List<ImportBatchEntity>>

    @Query("SELECT * FROM import_batches WHERE id = :batchId")
    suspend fun getBatchById(batchId: String): ImportBatchEntity?

    @Query("SELECT * FROM import_batch_items WHERE batchId = :batchId ORDER BY rowid ASC")
    suspend fun getItemsForBatch(batchId: String): List<ImportBatchItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBatch(batch: ImportBatchEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(items: List<ImportBatchItemEntity>)

    @Query(
        """
        UPDATE import_batches
        SET status = 'UNDONE',
            undoneAtEpochMillis = :undoneAtEpochMillis
        WHERE id = :batchId AND status = 'COMMITTED'
        """
    )
    suspend fun markBatchUndone(
        batchId: String,
        undoneAtEpochMillis: Long
    ): Int
}
