package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.argental.finance.data.local.entity.LedgerEntryEntity
import kotlinx.coroutines.flow.Flow

data class AccountLedgerTotals(
    val totalDebitsMinorUnits: Long,
    val totalCreditsMinorUnits: Long
)

@Dao
interface LedgerEntryDao {

    @Query("SELECT * FROM ledger_entries WHERE transactionId = :transactionId ORDER BY entryIndex ASC")
    suspend fun getEntriesForTransaction(transactionId: String): List<LedgerEntryEntity>

    @Query(
        """
        SELECT * FROM ledger_entries
        WHERE accountId = :accountId
        ORDER BY occurredDateEpochDay DESC, entryIndex ASC
        """
    )
    suspend fun getEntriesForAccount(accountId: String): List<LedgerEntryEntity>

    @Query(
        """
        SELECT * FROM ledger_entries
        WHERE accountId = :accountId
        ORDER BY occurredDateEpochDay DESC, entryIndex ASC
        """
    )
    fun observeEntriesForAccount(accountId: String): Flow<List<LedgerEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntries(entries: List<LedgerEntryEntity>)

    @Query("DELETE FROM ledger_entries WHERE transactionId = :transactionId")
    suspend fun deleteEntriesForTransaction(transactionId: String)

    @Query(
        """
        SELECT
            COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amountMinorUnits ELSE 0 END), 0) AS totalDebitsMinorUnits,
            COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amountMinorUnits ELSE 0 END), 0) AS totalCreditsMinorUnits
        FROM ledger_entries
        WHERE accountId = :accountId
        """
    )
    suspend fun getAccountLedgerTotals(accountId: String): AccountLedgerTotals
}
