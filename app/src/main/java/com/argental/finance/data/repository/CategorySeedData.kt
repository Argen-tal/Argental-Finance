package com.argental.finance.data.repository

import android.content.Context
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface CategorySeedTracker {
    fun hasCompletedInitialSeed(): Boolean
    fun markInitialSeedCompleted()
}

@Singleton
class SharedPrefsCategorySeedTracker @Inject constructor(
    @ApplicationContext context: Context
) : CategorySeedTracker {

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun hasCompletedInitialSeed(): Boolean =
        preferences.getBoolean(KEY_INITIAL_CATEGORY_SEED, false)

    override fun markInitialSeedCompleted() {
        preferences.edit().putBoolean(KEY_INITIAL_CATEGORY_SEED, true).apply()
    }

    private companion object {
        const val PREFS_NAME = "argental_preferences"
        const val KEY_INITIAL_CATEGORY_SEED = "initial_categories_seeded"
    }
}

object CategorySeedData {

    const val SYSTEM_DEBT_INTEREST_PARENT_ID = "cat-parent-debt-interest"
    const val SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID = "cat-sub-loan-interest"

    val systemProtectedCategories: List<CategoryEntity> = listOf(
        CategoryEntity(
            id = SYSTEM_DEBT_INTEREST_PARENT_ID,
            name = "Debt & Interest",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            isSystem = true,
            isArchived = false,
            sortOrder = 10
        ),
        CategoryEntity(
            id = SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
            name = "Loan / Credit Interest",
            parentCategoryId = SYSTEM_DEBT_INTEREST_PARENT_ID,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            isSystem = true,
            isArchived = false,
            sortOrder = 11
        )
    )

    val defaultCategories: List<CategoryEntity> = systemProtectedCategories + listOf(
        // Expense — Fixed / Committed
        CategoryEntity(
            id = "cat-parent-housing",
            name = "Housing & Utilities",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 20
        ),
        CategoryEntity(
            id = "cat-sub-rent",
            name = "Rent / Mortgage",
            parentCategoryId = "cat-parent-housing",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 21
        ),
        CategoryEntity(
            id = "cat-sub-electricity",
            name = "Electricity & Power",
            parentCategoryId = "cat-parent-housing",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 22
        ),
        CategoryEntity(
            id = "cat-sub-internet",
            name = "Internet & Data",
            parentCategoryId = "cat-parent-housing",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 23
        ),
        CategoryEntity(
            id = "cat-parent-commitments",
            name = "Education & Protection",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 30
        ),
        CategoryEntity(
            id = "cat-sub-tuition",
            name = "Tuition & Training",
            parentCategoryId = "cat-parent-commitments",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 31
        ),
        CategoryEntity(
            id = "cat-sub-insurance",
            name = "Insurance & HMO",
            parentCategoryId = "cat-parent-commitments",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.FIXED_COMMITTED,
            sortOrder = 32
        ),

        // Expense — Variable Essential
        CategoryEntity(
            id = "cat-parent-food",
            name = "Food & Household",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 40
        ),
        CategoryEntity(
            id = "cat-sub-groceries",
            name = "Groceries",
            parentCategoryId = "cat-parent-food",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 41
        ),
        CategoryEntity(
            id = "cat-sub-gas-water",
            name = "Cooking Gas & Water",
            parentCategoryId = "cat-parent-food",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 42
        ),
        CategoryEntity(
            id = "cat-sub-household",
            name = "Household Supplies",
            parentCategoryId = "cat-parent-food",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 43
        ),
        CategoryEntity(
            id = "cat-parent-transport",
            name = "Transport",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 50
        ),
        CategoryEntity(
            id = "cat-sub-transit",
            name = "Fuel & Transit",
            parentCategoryId = "cat-parent-transport",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 51
        ),
        CategoryEntity(
            id = "cat-sub-maintenance",
            name = "Vehicle Maintenance",
            parentCategoryId = "cat-parent-transport",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 52
        ),
        CategoryEntity(
            id = "cat-parent-health",
            name = "Health",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 60
        ),
        CategoryEntity(
            id = "cat-sub-medical",
            name = "Medical & Pharmacy",
            parentCategoryId = "cat-parent-health",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.VARIABLE_ESSENTIAL,
            sortOrder = 61
        ),

        // Expense — Discretionary
        CategoryEntity(
            id = "cat-parent-lifestyle",
            name = "Lifestyle & Discretionary",
            parentCategoryId = null,
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 70
        ),
        CategoryEntity(
            id = "cat-sub-dining",
            name = "Dining Out & Takeout",
            parentCategoryId = "cat-parent-lifestyle",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 71
        ),
        CategoryEntity(
            id = "cat-sub-entertainment",
            name = "Entertainment & Subscriptions",
            parentCategoryId = "cat-parent-lifestyle",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 72
        ),
        CategoryEntity(
            id = "cat-sub-shopping",
            name = "Personal Shopping",
            parentCategoryId = "cat-parent-lifestyle",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 73
        ),
        CategoryEntity(
            id = "cat-sub-travel",
            name = "Travel & Leisure",
            parentCategoryId = "cat-parent-lifestyle",
            flowType = FlowType.EXPENSE,
            economicClassification = EconomicClassification.DISCRETIONARY,
            sortOrder = 74
        ),

        // Income (no economic classification)
        CategoryEntity(
            id = "cat-parent-employment",
            name = "Employment",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 80
        ),
        CategoryEntity(
            id = "cat-sub-salary",
            name = "Salary & Wages",
            parentCategoryId = "cat-parent-employment",
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 81
        ),
        CategoryEntity(
            id = "cat-sub-bonuses",
            name = "Bonuses & Allowances",
            parentCategoryId = "cat-parent-employment",
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 82
        ),
        CategoryEntity(
            id = "cat-parent-business",
            name = "Business & Other Income",
            parentCategoryId = null,
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 90
        ),
        CategoryEntity(
            id = "cat-sub-freelance",
            name = "Business & Freelance",
            parentCategoryId = "cat-parent-business",
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 91
        ),
        CategoryEntity(
            id = "cat-sub-gifts",
            name = "Gifts & Refunds",
            parentCategoryId = "cat-parent-business",
            flowType = FlowType.INCOME,
            economicClassification = null,
            sortOrder = 92
        )
    )
}
