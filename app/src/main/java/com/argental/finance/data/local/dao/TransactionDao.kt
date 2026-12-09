package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.argental.finance.data.local.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {

    @Query("SELECT * FROM transactions ORDER BY occurredDateEpochDay DESC, createdAtEpochMillis DESC")
    fun observeAllTransactions(): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        ORDER BY occurredDateEpochDay DESC, createdAtEpochMillis DESC
        LIMIT :limit
        """
    )
    fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE occurredDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        ORDER BY occurredDateEpochDay DESC, createdAtEpochMillis DESC
        """
    )
    fun observeTransactionsInDateRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE sourceAccountId = :accountId OR destinationAccountId = :accountId
        ORDER BY occurredDateEpochDay DESC, createdAtEpochMillis DESC
        """
    )
    fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :transactionId")
    suspend fun getTransactionById(transactionId: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE linkedGroupId = :linkedGroupId ORDER BY createdAtEpochMillis ASC")
    suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions ORDER BY occurredDateEpochDay DESC, createdAtEpochMillis DESC")
    suspend fun getAllTransactions(): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE occurredDateEpochDay BETWEEN :startEpochDay AND :endEpochDay
        ORDER BY occurredDateEpochDay DESC, createdAtEpochMillis DESC
        """
    )
    suspend fun getTransactionsInDateRange(
        startEpochDay: Long,
        endEpochDay: Long
    ): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE sourceAccountId = :accountId OR destinationAccountId = :accountId")
    suspend fun countTransactionsForAccount(accountId: String): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE categoryId = :categoryId")
    suspend fun countTransactionsForCategory(categoryId: String): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE recurringScheduleId = :scheduleId")
    suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransactions(transactions: List<TransactionEntity>)

    @Update
    suspend fun updateTransaction(transaction: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :transactionId")
    suspend fun deleteTransactionById(transactionId: String)

    @Query("DELETE FROM transactions WHERE linkedGroupId = :linkedGroupId")
    suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String)
}
