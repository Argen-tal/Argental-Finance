package com.argental.finance.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.domain.model.FlowType
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {

    @Query("SELECT * FROM categories WHERE isArchived = 0 ORDER BY sortOrder ASC, name ASC")
    fun observeActiveCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY isArchived ASC, sortOrder ASC, name ASC")
    fun observeAllCategories(): Flow<List<CategoryEntity>>

    @Query(
        """
        SELECT * FROM categories
        WHERE flowType = :flowType AND isArchived = 0
        ORDER BY sortOrder ASC, name ASC
        """
    )
    fun observeByFlowType(flowType: FlowType): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :categoryId")
    suspend fun getCategoryById(categoryId: String): CategoryEntity?

    @Query(
        """
        SELECT * FROM categories
        WHERE parentCategoryId = :parentCategoryId
        ORDER BY sortOrder ASC, name ASC
        """
    )
    suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun getCategoryCount(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategory(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    @Update
    suspend fun updateCategory(category: CategoryEntity)

    @Query("UPDATE categories SET isArchived = :isArchived WHERE id = :categoryId")
    suspend fun setArchived(categoryId: String, isArchived: Boolean)

    @Query("DELETE FROM categories WHERE id = :categoryId")
    suspend fun deleteCategoryById(categoryId: String)
}
