package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.argental.finance.data.local.entity.CsvImportStagingBatchEntity
import com.argental.finance.data.local.entity.CsvImportStagingRowEntity
import com.argental.finance.domain.model.ImportStagingBatchStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface CsvImportStagingDao {

    @Query(
        """
        SELECT * FROM csv_import_staging_batches
        WHERE status = 'STAGING'
        ORDER BY updatedAtEpochMillis DESC
        """
    )
    fun observeActiveStagingBatches(): Flow<List<CsvImportStagingBatchEntity>>

    @Query(
        """
        SELECT * FROM csv_import_staging_rows
        WHERE stagingBatchId = :stagingBatchId
        ORDER BY rowIndex ASC
        """
    )
    fun observeRowsForBatch(stagingBatchId: String): Flow<List<CsvImportStagingRowEntity>>

    @Query("SELECT * FROM csv_import_staging_batches WHERE id = :stagingBatchId")
    suspend fun getBatchById(stagingBatchId: String): CsvImportStagingBatchEntity?

    @Query(
        """
        SELECT * FROM csv_import_staging_rows
        WHERE stagingBatchId = :stagingBatchId
        ORDER BY rowIndex ASC
        """
    )
    suspend fun getRowsForBatch(stagingBatchId: String): List<CsvImportStagingRowEntity>

    @Query("SELECT * FROM csv_import_staging_rows WHERE id = :rowId")
    suspend fun getRowById(rowId: String): CsvImportStagingRowEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertBatch(batch: CsvImportStagingBatchEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRows(rows: List<CsvImportStagingRowEntity>)

    @Update
    suspend fun updateBatch(batch: CsvImportStagingBatchEntity)

    @Update
    suspend fun updateRow(row: CsvImportStagingRowEntity)

    @Update
    suspend fun updateRows(rows: List<CsvImportStagingRowEntity>)

    @Query("DELETE FROM csv_import_staging_rows WHERE stagingBatchId = :stagingBatchId")
    suspend fun deleteRowsForBatch(stagingBatchId: String)

    @Query(
        """
        UPDATE csv_import_staging_batches
        SET status = :status,
            committedBatchId = :committedBatchId,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :stagingBatchId
        """
    )
    suspend fun updateBatchStatus(
        stagingBatchId: String,
        status: ImportStagingBatchStatus,
        committedBatchId: String?,
        updatedAtEpochMillis: Long
    )
}
