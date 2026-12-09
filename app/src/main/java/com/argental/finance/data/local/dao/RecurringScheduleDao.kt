package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RecurringScheduleDao {

    @Query(
        """
        SELECT * FROM recurring_schedules
        WHERE isActive = 1
        ORDER BY nextDueEpochDay ASC, title ASC
        """
    )
    fun observeActiveSchedules(): Flow<List<RecurringScheduleEntity>>

    @Query(
        """
        SELECT * FROM recurring_schedules
        ORDER BY isActive DESC, nextDueEpochDay ASC, title ASC
        """
    )
    fun observeAllSchedules(): Flow<List<RecurringScheduleEntity>>

    @Query("SELECT * FROM recurring_schedules WHERE id = :scheduleId")
    suspend fun getScheduleById(scheduleId: String): RecurringScheduleEntity?

    @Query(
        """
        SELECT * FROM recurring_schedules
        WHERE isActive = 1 AND nextDueEpochDay <= :epochDay
        ORDER BY nextDueEpochDay ASC
        """
    )
    suspend fun getDueSchedulesUpTo(epochDay: Long): List<RecurringScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSchedule(schedule: RecurringScheduleEntity)

    @Update
    suspend fun updateSchedule(schedule: RecurringScheduleEntity)

    @Query("UPDATE recurring_schedules SET isActive = :isActive WHERE id = :scheduleId")
    suspend fun setActive(scheduleId: String, isActive: Boolean)

    @Query("DELETE FROM recurring_schedules WHERE id = :scheduleId")
    suspend fun deleteScheduleById(scheduleId: String)
}
