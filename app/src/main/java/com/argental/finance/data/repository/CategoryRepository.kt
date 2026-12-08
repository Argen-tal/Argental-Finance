package com.argental.finance.data.repository

import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CategoryGroup(
    val parent: CategoryEntity,
    val subcategories: List<CategoryEntity>
)

sealed interface CategoryActionError {
    val message: String

    data object BlankName : CategoryActionError {
        override val message: String = "Category name cannot be blank."
    }

    data class DuplicateName(val name: String) : CategoryActionError {
        override val message: String = "A category named \"$name\" already exists at this level."
    }

    data class CategoryNotFound(val categoryId: String) : CategoryActionError {
        override val message: String = "Category not found."
    }

    data object UnsupportedFlowType : CategoryActionError {
        override val message: String = "Categories only apply to Income and Expense transactions."
    }

    data object ClassificationRequiredForExpense : CategoryActionError {
        override val message: String = "Expense categories require an economic classification."
    }

    data object ClassificationNotAllowedForIncome : CategoryActionError {
        override val message: String = "Income categories do not use expense economic classifications."
    }

    data object MaxHierarchyDepthExceeded : CategoryActionError {
        override val message: String = "Categories support two levels only (Parent -> Subcategory)."
    }

    data class ParentCategoryArchived(val parentName: String) : CategoryActionError {
        override val message: String = "Unarchive parent category \"$parentName\" first."
    }

    data class SystemCategoryProtected(val categoryName: String) : CategoryActionError {
        override val message: String = "\"$categoryName\" is system-protected and cannot be archived or deleted."
    }

    data class CategoryHasSubcategories(val categoryName: String) : CategoryActionError {
        override val message: String =
            "\"$categoryName\" has subcategories and cannot be deleted. Archive it instead."
    }

    data class CategoryHasHistory(val categoryName: String) : CategoryActionError {
        override val message: String =
            "\"$categoryName\" is referenced by transactions or schedules and cannot be deleted. Archive it instead."
    }
}

sealed interface CategoryActionResult<out T> {
    data class Success<T>(val value: T) : CategoryActionResult<T>
    data class Failure(val error: CategoryActionError) : CategoryActionResult<Nothing>
}

@Singleton
class CategoryRepository @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val recurringScheduleDao: RecurringScheduleDao,
    private val seedTracker: CategorySeedTracker
) {

    fun observeAllCategories(): Flow<List<CategoryEntity>> =
        categoryDao.observeAllCategories()

    fun observeCategoryGroups(
        flowType: FlowType,
        includeArchived: Boolean = false
    ): Flow<List<CategoryGroup>> {
        return categoryDao.observeAllCategories().map { all ->
            val byFlow = all.filter { it.flowType == flowType }
            val parents = byFlow
                .filter { it.parentCategoryId == null && (includeArchived || !it.isArchived) }
                .sortedWith(compareBy<CategoryEntity> { it.isArchived }.thenBy { it.sortOrder }.thenBy { it.name })
            val childrenByParent = byFlow
                .filter { it.parentCategoryId != null && (includeArchived || !it.isArchived) }
                .groupBy { it.parentCategoryId!! }

            parents.map { parent ->
                val children = (childrenByParent[parent.id] ?: emptyList())
                    .sortedWith(compareBy<CategoryEntity> { it.isArchived }.thenBy { it.sortOrder }.thenBy { it.name })
                CategoryGroup(parent = parent, subcategories = children)
            }
        }
    }

    suspend fun ensureDefaultCategoriesSeeded() {
        transactionRunner.runInTransaction {
            val existingCount = categoryDao.getCategoryCount()
            if (!seedTracker.hasCompletedInitialSeed() && existingCount == 0) {
                categoryDao.insertCategories(CategorySeedData.defaultCategories)
                seedTracker.markInitialSeedCompleted()
            } else {
                if (!seedTracker.hasCompletedInitialSeed() && existingCount > 0) {
                    seedTracker.markInitialSeedCompleted()
                }
                // Always guarantee system-protected Loan / Credit Interest hierarchy exists without overwriting renames/archives.
                val missingSystem = CategorySeedData.systemProtectedCategories.filter {
                    categoryDao.getCategoryById(it.id) == null
                }
                if (missingSystem.isNotEmpty()) {
                    categoryDao.insertCategories(missingSystem)
                }
            }
        }
    }

    suspend fun createParentCategory(
        name: String,
        flowType: FlowType,
        economicClassification: EconomicClassification?
    ): CategoryActionResult<CategoryEntity> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return CategoryActionResult.Failure(CategoryActionError.BlankName)
        }

        when (flowType) {
            FlowType.EXPENSE -> if (economicClassification == null) {
                return CategoryActionResult.Failure(CategoryActionError.ClassificationRequiredForExpense)
            }

            FlowType.INCOME -> if (economicClassification != null) {
                return CategoryActionResult.Failure(CategoryActionError.ClassificationNotAllowedForIncome)
            }

            FlowType.INTERNAL_TRANSFER,
            FlowType.DEBT_PRINCIPAL_REPAYMENT,
            FlowType.RECONCILIATION_ADJUSTMENT -> {
                return CategoryActionResult.Failure(CategoryActionError.UnsupportedFlowType)
            }
        }

        return executeAtomic {
            val allExisting = categoryDao.observeAllCategories().first()
            val duplicate = allExisting.any {
                it.parentCategoryId == null &&
                    it.flowType == flowType &&
                    it.name.trim().equals(trimmed, ignoreCase = true)
            }
            if (duplicate) {
                abort(CategoryActionError.DuplicateName(trimmed))
            }

            val nextOrder = (allExisting.maxOfOrNull { it.sortOrder } ?: 100) + 10
            val created = CategoryEntity(
                id = UUID.randomUUID().toString(),
                name = trimmed,
                parentCategoryId = null,
                flowType = flowType,
                economicClassification = economicClassification,
                isSystem = false,
                isArchived = false,
                sortOrder = nextOrder
            )
            categoryDao.insertCategory(created)
            created
        }
    }

    suspend fun createSubcategory(
        parentCategoryId: String,
        name: String
    ): CategoryActionResult<CategoryEntity> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return CategoryActionResult.Failure(CategoryActionError.BlankName)
        }

        return executeAtomic {
            val parent = categoryDao.getCategoryById(parentCategoryId)
                ?: abort(CategoryActionError.CategoryNotFound(parentCategoryId))

            if (parent.parentCategoryId != null) {
                abort(CategoryActionError.MaxHierarchyDepthExceeded)
            }
            if (parent.isArchived) {
                abort(CategoryActionError.ParentCategoryArchived(parent.name))
            }

            val siblings = categoryDao.getSubcategories(parentCategoryId)
            if (siblings.any { it.name.trim().equals(trimmed, ignoreCase = true) }) {
                abort(CategoryActionError.DuplicateName(trimmed))
            }

            val nextOrder = (siblings.maxOfOrNull { it.sortOrder } ?: parent.sortOrder) + 1
            // Subcategories strictly inherit flowType and economicClassification from their parent.
            val created = CategoryEntity(
                id = UUID.randomUUID().toString(),
                name = trimmed,
                parentCategoryId = parent.id,
                flowType = parent.flowType,
                economicClassification = parent.economicClassification,
                isSystem = false,
                isArchived = false,
                sortOrder = nextOrder
            )
            categoryDao.insertCategory(created)
            created
        }
    }

    suspend fun renameCategory(
        categoryId: String,
        newName: String
    ): CategoryActionResult<CategoryEntity> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            return CategoryActionResult.Failure(CategoryActionError.BlankName)
        }

        return executeAtomic {
            val existing = categoryDao.getCategoryById(categoryId)
                ?: abort(CategoryActionError.CategoryNotFound(categoryId))

            val allExisting = categoryDao.observeAllCategories().first()
            val duplicate = allExisting.any {
                it.id != categoryId &&
                    it.parentCategoryId == existing.parentCategoryId &&
                    it.flowType == existing.flowType &&
                    it.name.trim().equals(trimmed, ignoreCase = true)
            }
            if (duplicate) {
                abort(CategoryActionError.DuplicateName(trimmed))
            }

            val updated = existing.copy(name = trimmed)
            categoryDao.updateCategory(updated)
            updated
        }
    }

    suspend fun setArchived(
        categoryId: String,
        isArchived: Boolean
    ): CategoryActionResult<Unit> {
        return executeAtomic {
            val existing = categoryDao.getCategoryById(categoryId)
                ?: abort(CategoryActionError.CategoryNotFound(categoryId))

            if (isArchived && existing.isSystem) {
                abort(CategoryActionError.SystemCategoryProtected(existing.name))
            }

            if (existing.parentCategoryId == null) {
                categoryDao.setArchived(existing.id, isArchived)
                if (isArchived) {
                    val children = categoryDao.getSubcategories(existing.id)
                    for (child in children) {
                        if (!child.isSystem && !child.isArchived) {
                            categoryDao.setArchived(child.id, true)
                        }
                    }
                }
            } else {
                if (!isArchived) {
                    val parent = categoryDao.getCategoryById(existing.parentCategoryId)
                        ?: abort(CategoryActionError.CategoryNotFound(existing.parentCategoryId))
                    if (parent.isArchived) {
                        abort(CategoryActionError.ParentCategoryArchived(parent.name))
                    }
                }
                categoryDao.setArchived(existing.id, isArchived)
            }
        }
    }

    suspend fun deleteUnusedCategory(categoryId: String): CategoryActionResult<Unit> {
        return executeAtomic {
            val existing = categoryDao.getCategoryById(categoryId)
                ?: abort(CategoryActionError.CategoryNotFound(categoryId))

            if (existing.isSystem) {
                abort(CategoryActionError.SystemCategoryProtected(existing.name))
            }
            if (categoryDao.getSubcategories(categoryId).isNotEmpty()) {
                abort(CategoryActionError.CategoryHasSubcategories(existing.name))
            }
            if (transactionDao.countTransactionsForCategory(categoryId) > 0) {
                abort(CategoryActionError.CategoryHasHistory(existing.name))
            }
            val usedInSchedule = recurringScheduleDao.observeAllSchedules().first()
                .any { it.categoryId == categoryId }
            if (usedInSchedule) {
                abort(CategoryActionError.CategoryHasHistory(existing.name))
            }

            categoryDao.deleteCategoryById(categoryId)
        }
    }

    private suspend inline fun <T> executeAtomic(
        crossinline block: suspend () -> T
    ): CategoryActionResult<T> {
        return try {
            CategoryActionResult.Success(transactionRunner.runInTransaction { block() })
        } catch (e: CategoryAbortException) {
            CategoryActionResult.Failure(e.error)
        }
    }

    private fun abort(error: CategoryActionError): Nothing {
        throw CategoryAbortException(error)
    }

    private class CategoryAbortException(val error: CategoryActionError) :
        RuntimeException(error.message)
}
                abort(CategoryActionError.DuplicateName(trimmed))
            }

            val updated = existing.copy(name = trimmed)
            categoryDao.updateCategory(updated)
            updated
        }
    }

    suspend fun setArchived(
        categoryId: String,
        isArchived: Boolean
    ): CategoryActionResult<Unit> {
        return executeAtomic {
            val existing = categoryDao.getCategoryById(categoryId)
                ?: abort(CategoryActionError.CategoryNotFound(categoryId))

            if (isArchived && existing.isSystem) {
                abort(CategoryActionError.SystemCategoryProtected(existing.name))
            }

            if (existing.parentCategoryId == null) {
                categoryDao.setArchived(existing.id, isArchived)
                if (isArchived) {
                    val children = categoryDao.getSubcategories(existing.id)
                    for (child in children) {
                        if (!child.isSystem && !child.isArchived) {
                            categoryDao.setArchived(child.id, true)
                        }
                    }
                }
            } else {
                if (!isArchived) {
                    val parent = categoryDao.getCategoryById(existing.parentCategoryId)
                        ?: abort(CategoryActionError.CategoryNotFound(existing.parentCategoryId))
                    if (parent.isArchived) {
                        abort(CategoryActionError.ParentCategoryArchived(parent.name))
                    }
                }
                categoryDao.setArchived(existing.id, isArchived)
            }
        }
    }

    suspend fun deleteUnusedCategory(categoryId: String): CategoryActionResult<Unit> {
        return executeAtomic {
            val existing = categoryDao.getCategoryById(categoryId)
                ?: abort(CategoryActionError.CategoryNotFound(categoryId))

            if (existing.isSystem) {
                abort(CategoryActionError.SystemCategoryProtected(existing.name))
            }
            if (categoryDao.getSubcategories(categoryId).isNotEmpty()) {
                abort(CategoryActionError.CategoryHasSubcategories(existing.name))
            }
            if (transactionDao.countTransactionsForCategory(categoryId) > 0) {
                abort(CategoryActionError.CategoryHasHistory(existing.name))
            }
            val usedInSchedule = recurringScheduleDao.observeAllSchedules().first()
                .any { it.categoryId == categoryId }
            if (usedInSchedule) {
                abort(CategoryActionError.CategoryHasHistory(existing.name))
            }

            categoryDao.deleteCategoryById(categoryId)
        }
    }

    private suspend inline fun <T> executeAtomic(
        crossinline block: suspend () -> T
    ): CategoryActionResult<T> {
        return try {
            CategoryActionResult.Success(transactionRunner.runInTransaction { block() })
        } catch (e: CategoryAbortException) {
            CategoryActionResult.Failure(e.error)
        }
    }

    private fun abort(error: CategoryActionError): Nothing {
        throw CategoryAbortException(error)
    }

    private class CategoryAbortException(val error: CategoryActionError) :
        RuntimeException(error.message)
}
