package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.argental.finance.data.local.entity.BudgetProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetProfileDao {

    @Query("SELECT * FROM budget_profiles WHERE yearMonth = :yearMonth")
    fun observeBudgetProfile(yearMonth: String): Flow<BudgetProfileEntity?>

    @Query("SELECT * FROM budget_profiles WHERE yearMonth = :yearMonth")
    suspend fun getBudgetProfile(yearMonth: String): BudgetProfileEntity?

    @Query("SELECT * FROM budget_profiles WHERE yearMonth <= :yearMonth ORDER BY yearMonth DESC LIMIT 1")
    suspend fun getLatestBudgetProfileUpTo(yearMonth: String): BudgetProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBudgetProfile(profile: BudgetProfileEntity)
}
