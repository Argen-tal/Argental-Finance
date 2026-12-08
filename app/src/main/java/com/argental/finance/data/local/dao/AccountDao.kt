package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.argental.finance.data.local.entity.AccountEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {

    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY name ASC")
    fun observeActiveAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY isArchived ASC, name ASC")
    fun observeAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE id = :accountId")
    fun observeAccountById(accountId: String): Flow<AccountEntity?>

    @Query("SELECT * FROM accounts WHERE id = :accountId")
    suspend fun getAccountById(accountId: String): AccountEntity?

    @Query("SELECT * FROM accounts ORDER BY isArchived ASC, name ASC")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAccount(account: AccountEntity)

    @Update
    suspend fun updateAccount(account: AccountEntity)

    @Query(
        """
        UPDATE accounts
        SET currentBalanceMinorUnits = :newBalanceMinorUnits,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :accountId
        """
    )
    suspend fun updateBalance(
        accountId: String,
        newBalanceMinorUnits: Long,
        updatedAtEpochMillis: Long
    )

    @Query(
        """
        UPDATE accounts
        SET currentBalanceMinorUnits = currentBalanceMinorUnits + :deltaMinorUnits,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :accountId
        """
    )
    suspend fun applyBalanceDelta(
        accountId: String,
        deltaMinorUnits: Long,
        updatedAtEpochMillis: Long
    )

    @Query(
        """
        UPDATE accounts
        SET lastReconciledAtEpochMillis = :reconciledAtEpochMillis,
            lastReconciledBalanceMinorUnits = :reconciledBalanceMinorUnits,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :accountId
        """
    )
    suspend fun updateReconciliationMetadata(
        accountId: String,
        reconciledAtEpochMillis: Long?,
        reconciledBalanceMinorUnits: Long?,
        updatedAtEpochMillis: Long
    )

    @Query(
        """
        UPDATE accounts
        SET isArchived = :isArchived,
            updatedAtEpochMillis = :updatedAtEpochMillis
        WHERE id = :accountId
        """
    )
    suspend fun setArchived(
        accountId: String,
        isArchived: Boolean,
        updatedAtEpochMillis: Long
    )

    @Query("DELETE FROM accounts WHERE id = :accountId")
    suspend fun deleteAccountById(accountId: String)
}
