package com.argental.finance.ui.screens.categories

import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.CategoryDao
import com.argental.finance.data.local.dao.RecurringScheduleDao
import com.argental.finance.data.local.dao.TransactionDao
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedData
import com.argental.finance.data.repository.CategorySeedTracker
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class CategoriesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var store: InMemoryCategoryStore
    private lateinit var repository: CategoryRepository

    @Before
    fun setup() {
        store = InMemoryCategoryStore()
        repository = CategoryRepository(
            transactionRunner = store,
            categoryDao = store.categoryDao,
            transactionDao = store.transactionDao,
            recurringScheduleDao = store.recurringScheduleDao,
            seedTracker = store.seedTracker
        )
    }

    @Test
    fun `initial load seeds default categories and preserves system loan interest`() = runTest {
        val viewModel = CategoriesViewModel(repository)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val state = viewModel.uiState.value
        assertEquals(FlowType.EXPENSE, state.selectedFlowType)
        assertTrue(state.categoryGroups.isNotEmpty())

        val debtInterestGroup = state.categoryGroups.first {
            it.parent.id == CategorySeedData.SYSTEM_DEBT_INTEREST_PARENT_ID
        }
        assertTrue(debtInterestGroup.parent.isSystem)
        assertEquals(EconomicClassification.FIXED_COMMITTED, debtInterestGroup.parent.economicClassification)
        assertTrue(
            debtInterestGroup.subcategories.any {
                it.id == CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID && it.isSystem
            }
        )

        viewModel.selectFlowType(FlowType.INCOME)
        assertEquals(FlowType.INCOME, viewModel.uiState.value.selectedFlowType)
        assertTrue(viewModel.uiState.value.categoryGroups.isNotEmpty())
        assertTrue(viewModel.uiState.value.categoryGroups.all { it.parent.economicClassification == null })

        // Unsupported flow types must not switch category tab
        viewModel.selectFlowType(FlowType.DEBT_PRINCIPAL_REPAYMENT)
        assertEquals(FlowType.INCOME, viewModel.uiState.value.selectedFlowType)

        collectJob.cancel()
    }

    @Test
    fun `creating parent and subcategory inherits economic classification and validates duplicates`() = runTest {
        val viewModel = CategoriesViewModel(repository)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.openCreateParentDialog()
        viewModel.updateCreateParentName("Pets")
        viewModel.updateCreateParentClassification(EconomicClassification.DISCRETIONARY)
        viewModel.submitCreateParent()

        assertEquals(CategoryDialogState.None, viewModel.uiState.value.dialogState)
        val petsGroup = viewModel.uiState.value.categoryGroups.first { it.parent.name == "Pets" }
        assertEquals(EconomicClassification.DISCRETIONARY, petsGroup.parent.economicClassification)

        // Subcategory strictly inherits DISCRETIONARY from Pets parent
        viewModel.openCreateSubcategoryDialog(petsGroup.parent)
        viewModel.updateCreateSubcategoryName("Vet Care")
        viewModel.submitCreateSubcategory()

        val updatedPetsGroup = viewModel.uiState.value.categoryGroups.first { it.parent.name == "Pets" }
        val vetSub = updatedPetsGroup.subcategories.first { it.name == "Vet Care" }
        assertEquals(EconomicClassification.DISCRETIONARY, vetSub.economicClassification)
        assertEquals(FlowType.EXPENSE, vetSub.flowType)

        // Duplicate subcategory under same parent shows dialog error
        viewModel.openCreateSubcategoryDialog(updatedPetsGroup.parent)
        viewModel.updateCreateSubcategoryName("vet care")
        viewModel.submitCreateSubcategory()
        val errorDialog = viewModel.uiState.value.dialogState as CategoryDialogState.CreateSubcategory
        assertTrue(errorDialog.errorMessage != null)
        viewModel.dismissDialog()

        collectJob.cancel()
    }

    @Test
    fun `rename archive system protection and history-protected delete behave safely`() = runTest {
        val viewModel = CategoriesViewModel(repository)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.openCreateParentDialog()
        viewModel.updateCreateParentName("Side Hobbies")
        viewModel.updateCreateParentClassification(EconomicClassification.DISCRETIONARY)
        viewModel.submitCreateParent()

        val parent = viewModel.uiState.value.categoryGroups.first { it.parent.name == "Side Hobbies" }.parent
        viewModel.openCreateSubcategoryDialog(parent)
        viewModel.updateCreateSubcategoryName("Photography")
        viewModel.submitCreateSubcategory()

        val sub = viewModel.uiState.value.categoryGroups
            .first { it.parent.id == parent.id }
            .subcategories.first()

        // Rename subcategory
        viewModel.openRenameDialog(sub)
        viewModel.updateRenameInput("Film Photography")
        viewModel.submitRename()
        assertEquals(
            "Film Photography",
            viewModel.uiState.value.categoryGroups.first { it.parent.id == parent.id }.subcategories.first().name
        )

        // Mark subcategory as used in transaction history -> delete must be blocked
        store.categoryUsageCounts[sub.id] = 3
        val renamedSub = viewModel.uiState.value.categoryGroups
            .first { it.parent.id == parent.id }
            .subcategories.first()
        viewModel.requestDeleteCategory(renamedSub)
        viewModel.confirmDeleteCategory()
        assertTrue(viewModel.uiState.value.feedbackMessage!!.contains("cannot be deleted", ignoreCase = true))
        assertEquals(
            1,
            viewModel.uiState.value.categoryGroups.first { it.parent.id == parent.id }.subcategories.size
        )

        // Archive hides subcategory until showArchived is enabled
        viewModel.setArchived(renamedSub, true)
        assertTrue(viewModel.uiState.value.categoryGroups.first { it.parent.id == parent.id }.subcategories.isEmpty())
        viewModel.toggleShowArchived()
        assertTrue(viewModel.uiState.value.showArchived)
        assertTrue(
            viewModel.uiState.value.categoryGroups
                .first { it.parent.id == parent.id }
                .subcategories
                .first()
                .isArchived
        )

        // System-protected Loan / Credit Interest resists archive & delete
        val systemSub = viewModel.uiState.value.categoryGroups
            .first { it.parent.id == CategorySeedData.SYSTEM_DEBT_INTEREST_PARENT_ID }
            .subcategories
            .first { it.id == CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID }

        viewModel.setArchived(systemSub, true)
        assertTrue(viewModel.uiState.value.feedbackMessage!!.contains("system-protected", ignoreCase = true))
        assertFalse(store.categories.getValue(systemSub.id).isArchived)

        viewModel.requestDeleteCategory(systemSub)
        viewModel.confirmDeleteCategory()
        assertTrue(viewModel.uiState.value.feedbackMessage!!.contains("system-protected", ignoreCase = true))
        assertTrue(store.categories.containsKey(systemSub.id))

        // Unused non-system subcategory deletes cleanly
        store.categoryUsageCounts.remove(sub.id)
        viewModel.requestDeleteCategory(renamedSub)
        viewModel.confirmDeleteCategory()
        assertNull(store.categories[sub.id])

        collectJob.cancel()
    }

    class MainDispatcherRule(
        private val dispatcher: TestDispatcher = UnconfinedTestDispatcher()
    ) : TestWatcher() {
        override fun starting(description: Description) {
            Dispatchers.setMain(dispatcher)
        }

        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }

    private class InMemoryCategoryStore : TransactionRunner {
        val categories = linkedMapOf<String, CategoryEntity>()
        val categoryUsageCounts = mutableMapOf<String, Int>()
        private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
        private var initialSeedCompleted = false

        val seedTracker = object : CategorySeedTracker {
            override fun hasCompletedInitialSeed(): Boolean = initialSeedCompleted
            override fun markInitialSeedCompleted() {
                initialSeedCompleted = true
            }
        }

        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            val snap = LinkedHashMap(categories)
            return try {
                val result = block()
                categoriesFlow.value = categories.values.toList()
                result
            } catch (t: Throwable) {
                categories.clear()
                categories.putAll(snap)
                categoriesFlow.value = categories.values.toList()
                throw t
            }
        }

        val categoryDao = object : CategoryDao {
            override fun observeActiveCategories(): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { !it.isArchived } }

            override fun observeAllCategories(): Flow<List<CategoryEntity>> = categoriesFlow

            override fun observeByFlowType(flowType: FlowType): Flow<List<CategoryEntity>> =
                categoriesFlow.map { list -> list.filter { it.flowType == flowType && !it.isArchived } }

            override suspend fun getCategoryById(categoryId: String): CategoryEntity? =
                categories[categoryId]

            override suspend fun getSubcategories(parentCategoryId: String): List<CategoryEntity> =
                categories.values.filter { it.parentCategoryId == parentCategoryId }

            override suspend fun getCategoryCount(): Int = categories.size

            override suspend fun insertCategory(category: CategoryEntity) {
                categories[category.id] = category
            }

            override suspend fun insertCategories(categories: List<CategoryEntity>) {
                categories.forEach { this@InMemoryCategoryStore.categories.putIfAbsent(it.id, it) }
            }

            override suspend fun updateCategory(category: CategoryEntity) {
                categories[category.id] = category
            }

            override suspend fun setArchived(categoryId: String, isArchived: Boolean) {
                val current = categories.getValue(categoryId)
                categories[categoryId] = current.copy(isArchived = isArchived)
            }

            override suspend fun deleteCategoryById(categoryId: String) {
                categories.remove(categoryId)
            }
        }

        val transactionDao = object : TransactionDao {
            override fun observeAllTransactions(): Flow<List<TransactionEntity>> = flowOf(emptyList())
            override fun observeLatestTransactions(limit: Int): Flow<List<TransactionEntity>> = flowOf(emptyList())
            override fun observeTransactionsInDateRange(
                startEpochDay: Long,
                endEpochDay: Long
            ): Flow<List<TransactionEntity>> = flowOf(emptyList())

            override fun observeTransactionsForAccount(accountId: String): Flow<List<TransactionEntity>> =
                flowOf(emptyList())

            override suspend fun getTransactionById(transactionId: String): TransactionEntity? = null
            override suspend fun getTransactionsByLinkedGroupId(linkedGroupId: String): List<TransactionEntity> =
                emptyList()

            override suspend fun getAllTransactions(): List<TransactionEntity> = emptyList()
            override suspend fun getTransactionsInDateRange(
                startEpochDay: Long,
                endEpochDay: Long
            ): List<TransactionEntity> = emptyList()

            override suspend fun countTransactionsForAccount(accountId: String): Int = 0
            override suspend fun countTransactionsForCategory(categoryId: String): Int =
                categoryUsageCounts[categoryId] ?: 0

            override suspend fun countTransactionsForRecurringSchedule(scheduleId: String): Int = 0
            override suspend fun insertTransaction(transaction: TransactionEntity) = Unit
            override suspend fun insertTransactions(transactions: List<TransactionEntity>) = Unit
            override suspend fun updateTransaction(transaction: TransactionEntity) = Unit
            override suspend fun deleteTransactionById(transactionId: String) = Unit
            override suspend fun deleteTransactionsByLinkedGroupId(linkedGroupId: String) = Unit
        }

        val recurringScheduleDao: RecurringScheduleDao = Proxy.newProxyInstance(
            RecurringScheduleDao::class.java.classLoader,
            arrayOf(RecurringScheduleDao::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "observeAllSchedules", "observeActiveSchedules" -> flowOf(emptyList<RecurringScheduleEntity>())
                else -> null
            }
        } as RecurringScheduleDao
    }
}
