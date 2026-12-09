package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.argental.finance.data.local.entity.CsvMappingProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CsvMappingProfileDao {

    @Query("SELECT * FROM csv_mapping_profiles ORDER BY lastUsedAtEpochMillis DESC")
    fun observeAllProfiles(): Flow<List<CsvMappingProfileEntity>>

    @Query("SELECT * FROM csv_mapping_profiles ORDER BY lastUsedAtEpochMillis DESC")
    suspend fun getAllProfiles(): List<CsvMappingProfileEntity>

    @Query(
        """
        SELECT * FROM csv_mapping_profiles
        WHERE headerFingerprint = :fingerprint
        ORDER BY lastUsedAtEpochMillis DESC
        """
    )
    suspend fun getProfilesByFingerprint(fingerprint: String): List<CsvMappingProfileEntity>

    @Query("SELECT * FROM csv_mapping_profiles WHERE id = :profileId")
    suspend fun getProfileById(profileId: String): CsvMappingProfileEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProfile(profile: CsvMappingProfileEntity)

    @Update
    suspend fun updateProfile(profile: CsvMappingProfileEntity)

    @Query("DELETE FROM csv_mapping_profiles WHERE id = :profileId")
    suspend fun deleteProfileById(profileId: String)
}
