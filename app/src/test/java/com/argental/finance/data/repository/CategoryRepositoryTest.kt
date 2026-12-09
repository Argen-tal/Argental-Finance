package com.argental.finance.data.repository

import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CategoryRepositoryTest {

    private lateinit var store: InMemoryCategoryStore
    private lateinit var seedTracker: FakeSeedTracker
    private lateinit var repository: CategoryRepository

    @Before
    fun setup() {
        store = InMemoryCategoryStore()
        seedTracker = FakeSeedTracker()
        repository = CategoryRepository(
            transactionRunner = store,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            recurringScheduleDao = store.recurringScheduleDao,
            seedTracker = seedTracker
        )
    }

    @Test
    fun `idempotent seeding preserves user renames archives and deletions across restarts`() = runTest {
        repository.ensureDefaultCategoriesSeeded()
        val initialCount = store.categories.size
        assertTrue(initialCount > 0)
        assertTrue(seedTracker.hasCompletedInitialSeed())

        // Rename Groceries, archive Travel, and delete unused Entertainment
        assertTrue(repository.renameCategory("cat-sub-groceries", "Supermarket") is CategoryActionResult.Success)
        assertTrue(repository.setArchived("cat-sub-travel", true) is CategoryActionResult.Success)
        assertTrue(repository.deleteUnusedCategory("cat-sub-entertainment") is CategoryActionResult.Success)

        // Simulate app restart
        repository.ensureDefaultCategoriesSeeded()

        assertEquals("Supermarket", store.categories.getValue("cat-sub-groceries").name)
        assertTrue(store.categories.getValue("cat-sub-travel").isArchived)
        assertNull(store.categories["cat-sub-entertainment"])
        assertEquals(initialCount - 1, store.categories.size)
    }

    @Test
    fun `loan credit interest is system protected against archiving and deletion`() = runTest {
        repository.ensureDefaultCategoriesSeeded()

        val interest = store.categories.getValue(CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID)
        assertTrue(interest.isSystem)
        assertEquals(FlowType.EXPENSE, interest.flowType)
        assertEquals(EconomicClassification.FIXED_COMMITTED, interest.economicClassification)

        val archiveRes = repository.setArchived(interest.id, true)
        assertTrue((archiveRes as CategoryActionResult.Failure).error is CategoryActionError.SystemCategoryProtected)

        val deleteRes = repository.deleteUnusedCategory(interest.id)
        assertTrue((deleteRes as CategoryActionResult.Failure).error is CategoryActionError.SystemCategoryProtected)
    }

    @Test
    fun `subcategory strictly inherits parent flowType and economic classification`() = runTest {
        val parentRes = repository.createParentCategory(
            name = "Side Hustle",
            flowType = FlowType.INCOME,
            economicClassification = null
        )
        val incomeParent = (parentRes as CategoryActionResult.Success).value
        val incomeChildRes = repository.createSubcategory(incomeParent.id, "Consulting")
        val incomeChild = (incomeChildRes as CategoryActionResult.Success).value
        assertEquals(FlowType.INCOME, incomeChild.flowType)
        assertNull(incomeChild.economicClassification)

        val expParentRes = repository.createParentCategory(
            name = "Subscriptions",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY
        )
        val expParent = (expParentRes as CategoryActionResult.Success).value
        val expChildRes = repository.createSubcategory(expParent.id, "Cloud Storage")
        val expChild = (expChildRes as CategoryActionResult.Success).value
        assertEquals(FlowType.EXPENSE, expChild.flowType)
        assertEquals(EconomicClassification.DISCRETIONARY, expChild.economicClassification)

        // Reject 3rd level nesting
        val thirdLevel = repository.createSubcategory(expChild.id, "Nested Too Deep")
        assertEquals(
            CategoryActionError.MaxHierarchyDepthExceeded,
            (thirdLevel as CategoryActionResult.Failure).error
        )
    }

    @Test
    fun `validates flow rules and blocks deletion when referenced by transactions`() = runTest {
        val invalidIncome = repository.createParentCategory(
            name = "Bad Income",
            flowType = FlowType.INCOME,
            economicClassification = EconomicClassification.FIXED_COMMITTED
        )
        assertEquals(
            CategoryActionError.ClassificationNotAllowedForIncome,
            (invalidIncome as CategoryActionResult.Failure).error
        )

        val invalidExpense = repository.createParentCategory(
            name = "Bad Expense",
            flowType = FlowType.EXPENSE,
            economicClassification = null
        )
        assertEquals(
            CategoryActionError.ClassificationRequiredForExpense,
            (invalidExpense as CategoryActionResult.Failure).error
        )

        val transferAttempt = repository.createParentCategory(
            name = "Transfer Cat",
            flowType = FlowType.INTERNAL_TRANSFER,
            economicClassification = null
        )
        assertEquals(
            CategoryActionError.UnsupportedFlowType,
            (transferAttempt as CategoryActionResult.Failure).error
        )

        val parent = (repository.createParentCategory(
            name = "Utilities",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED
        ) as CategoryActionResult.Success).value
        val child = (repository.createSubcategory(parent.id, "Water") as CategoryActionResult.Success).value

        store.transactions["tx-1"] = TransactionEntity(
            id = "tx-1",
            flowType = FlowType.EXPENSE,
            amountMinorUnits = 5_000L,
            sourceAccountId = "acc-1",
            categoryId = child.id,
            occurredDateEpochDay = 20_000L,
            createdAtEpochMillis = 1L,
            updatedAtEpochMillis = 1L
        )

        val deleteUsed = repository.deleteUnusedCategory(child.id)
        assertTrue((deleteUsed as CategoryActionResult.Failure).error is CategoryActionError.CategoryHasHistory)

        // Archiving works safely while preserving transaction reference
        assertTrue(repository.setArchived(child.id, true) is CategoryActionResult.Success)
        val activeGroups = repository.observeCategoryGroups(FlowType.EXPENSE, includeArchived = false).first()
        val utilityGroup = activeGroups.first { it.parent.id == parent.id }
        assertTrue(utilityGroup.subcategories.isEmpty())
    }

    private class FakeSeedTracker : CategorySeedTracker {
        private var seeded = false
        override fun hasCompletedInitialSeed(): Boolean = seeded
        override fun markInitialSeedCompleted() { seeded = true }
    }

    private class InMemoryCategoryStore : TransactionRunner {
        val categories = linkedMapOf<String, CategoryEntity>()
        val transactions = linkedMapOf<String, TransactionEntity>()
        val schedules = linkedMapOf<String, RecurringScheduleEntity>()

        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private val schedulesFlow = MutableStateFlow<List<RecurringScheduleEntity>>(emptyList())

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val result = block()
            categoriesFlow.value = categories.values.toList()
            schedulesFlow.value = schedules.values.toList()
            return result
        }

        val categoryDao = object : CategoryDao {
            override fun observeActiveCategories(): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { !it.isArchived } }
            override fun observeAllCategories(): Flow<List<CategoryEntity>> = categoriesFlow
            override fun observeByFlowType(flowType: FlowType): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { it.flowType == flowType && !it.isArchived } }
            override suspend fun getCategoryById(categoryId: String): CategoryEntity? = categories[categoryId]
            override suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity> =
                categories.values.filter { it.parentCategoryId == parentCategoryId }
            override suspend fun getCategoryCount(): Int = categories.size
            override suspend fun insertCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun insertCategories(categories: List<CategoryEntity>) {
                categories.forEach { this@InMemoryCategoryStore.categories.putIfAbsent(it.id, it) }
            }
            override suspend fun updateCategory(category: CategoryEntity) { categories[category.id] = category }
            override suspend fun setArchived(categoryId: String, isArchived: Boolean) {
                val cur = categories.getValue(categoryId)
                categories[categoryId] = cur.copy(isArchived = isArchived)
            }
            override suspend fun deleteCategoryById(categoryId: String) {
                categories.remove(categoryId)
            }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> = MutableStateFlow(emptyList())
            override suspend fun getTransactionById(transactionId: String): TransactionEntity? = transactions[transactionId]
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> = emptyList()
            override suspend fun getAllTransactions(): List<TransactionEntity> = transactions.values.toList()
            override suspend fun getTransactionsInDateRange(startEpochDay: Long, endEpochDay: Long): List<TransactionEntity> = emptyList()
            override suspend fun countTransactionsForAccount(accountId: String): Int = 0
            override suspend fun countTransactionsForCategory(categoryId: String): Int =
                transactions.values.count { it.categoryId == categoryId }
            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int =
                transactions.values.count { it.recurringScheduleId == scheduleId }
            override suspend fun insertTransaction(transaction: TransactionEntity) {}
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) {}
            override suspend fun updateTransaction(transaction: TransactionEntity) {}
            override suspend fun deleteTransactionById(transactionId: String) {}
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) {}
        }

        val recurringScheduleDao = object : RecurringScheduleDao {
            override fun observeActiveSchedules(): Flow<List<RecurringScheduleEntity>> = schedulesFlow
            override fun observeAllSchedules(): Flow<List<RecurringScheduleEntity>> = schedulesFlow
            override suspend fun getScheduleById(scheduleId: String): RecurringScheduleEntity? = schedules[scheduleId]
            override suspend fun getDueSchedulesUpTo(epochDay: Long): List<RecurringScheduleEntity> = emptyList()
            override suspend fun insertSchedule(schedule: RecurringScheduleEntity) {}
            override suspend fun updateSchedule(schedule: RecurringScheduleEntity) {}
            override suspend fun setActive(scheduleId: String, isActive: Boolean) {}
            override suspend fun deleteScheduleById(scheduleId: String) {
                schedules.remove(scheduleId)
            }
        }
    }
}
