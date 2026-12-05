package com.argental.finance.perf.data

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.repository.CategorySeedData
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth

enum class DemoAccountKey {
    GTBANK,
    OPAY,
    CASH,
    CREDIT_CARD,
    LOAN
}

data class DemoAccountSpec(
    val key: DemoAccountKey,
    val name: String,
    val type: AccountType,
    val openingBalanceMinorUnits: Long
)

enum class DemoCategoryRole(
    val preferredSeedId: String,
    val fallbackParentSeedId: String?,
    val fallbackParentName: String,
    val categoryName: String,
    val flowType: FlowType,
    val economicClassification: EconomicClassification?
) {
    SALARY(
        preferredSeedId = "cat-sub-salary",
        fallbackParentSeedId = "cat-parent-employment",
        fallbackParentName = "Employment (Demo)",
        categoryName = "Salary & Wages",
        flowType = FlowType.INCOME,
        economicClassification = null
    ),
    BONUSES(
        preferredSeedId = "cat-sub-bonuses",
        fallbackParentSeedId = "cat-parent-employment",
        fallbackParentName = "Employment (Demo)",
        categoryName = "Bonuses & Allowances",
        flowType = FlowType.INCOME,
        economicClassification = null
    ),
    FREELANCE(
        preferredSeedId = "cat-sub-freelance",
        fallbackParentSeedId = "cat-parent-business",
        fallbackParentName = "Business & Other Income (Demo)",
        categoryName = "Business & Freelance",
        flowType = FlowType.INCOME,
        economicClassification = null
    ),
    GIFTS_REFUNDS(
        preferredSeedId = "cat-sub-gifts",
        fallbackParentSeedId = "cat-parent-business",
        fallbackParentName = "Business & Other Income (Demo)",
        categoryName = "Gifts & Refunds",
        flowType = FlowType.INCOME,
        economicClassification = null
    ),
    RENT(
        preferredSeedId = "cat-sub-rent",
        fallbackParentSeedId = "cat-parent-housing",
        fallbackParentName = "Housing & Utilities (Demo)",
        categoryName = "Rent / Mortgage",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    ),
    ELECTRICITY(
        preferredSeedId = "cat-sub-electricity",
        fallbackParentSeedId = "cat-parent-housing",
        fallbackParentName = "Housing & Utilities (Demo)",
        categoryName = "Electricity & Power",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    ),
    INTERNET(
        preferredSeedId = "cat-sub-internet",
        fallbackParentSeedId = "cat-parent-housing",
        fallbackParentName = "Housing & Utilities (Demo)",
        categoryName = "Internet & Data",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    ),
    TUITION(
        preferredSeedId = "cat-sub-tuition",
        fallbackParentSeedId = "cat-parent-commitments",
        fallbackParentName = "Education & Protection (Demo)",
        categoryName = "Tuition & Training",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    ),
    INSURANCE(
        preferredSeedId = "cat-sub-insurance",
        fallbackParentSeedId = "cat-parent-commitments",
        fallbackParentName = "Education & Protection (Demo)",
        categoryName = "Insurance & HMO",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    ),
    GROCERIES(
        preferredSeedId = "cat-sub-groceries",
        fallbackParentSeedId = "cat-parent-food",
        fallbackParentName = "Food & Household (Demo)",
        categoryName = "Groceries",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    ),
    COOKING_GAS_WATER(
        preferredSeedId = "cat-sub-gas-water",
        fallbackParentSeedId = "cat-parent-food",
        fallbackParentName = "Food & Household (Demo)",
        categoryName = "Cooking Gas & Water",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    ),
    HOUSEHOLD_SUPPLIES(
        preferredSeedId = "cat-sub-household",
        fallbackParentSeedId = "cat-parent-food",
        fallbackParentName = "Food & Household (Demo)",
        categoryName = "Household Supplies",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    ),
    FUEL_TRANSIT(
        preferredSeedId = "cat-sub-transit",
        fallbackParentSeedId = "cat-parent-transport",
        fallbackParentName = "Transport (Demo)",
        categoryName = "Fuel & Transit",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    ),
    VEHICLE_MAINTENANCE(
        preferredSeedId = "cat-sub-maintenance",
        fallbackParentSeedId = "cat-parent-transport",
        fallbackParentName = "Transport (Demo)",
        categoryName = "Vehicle Maintenance",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    ),
    MEDICAL(
        preferredSeedId = "cat-sub-medical",
        fallbackParentSeedId = "cat-parent-health",
        fallbackParentName = "Health (Demo)",
        categoryName = "Medical & Pharmacy",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.VARIABLE_ESSENTIAL
    ),
    DINING(
        preferredSeedId = "cat-sub-dining",
        fallbackParentSeedId = "cat-parent-lifestyle",
        fallbackParentName = "Lifestyle & Discretionary (Demo)",
        categoryName = "Dining Out & Takeout",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    ),
    ENTERTAINMENT(
        preferredSeedId = "cat-sub-entertainment",
        fallbackParentSeedId = "cat-parent-lifestyle",
        fallbackParentName = "Lifestyle & Discretionary (Demo)",
        categoryName = "Entertainment & Subscriptions",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    ),
    SHOPPING(
        preferredSeedId = "cat-sub-shopping",
        fallbackParentSeedId = "cat-parent-lifestyle",
        fallbackParentName = "Lifestyle & Discretionary (Demo)",
        categoryName = "Personal Shopping",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    ),
    TRAVEL(
        preferredSeedId = "cat-sub-travel",
        fallbackParentSeedId = "cat-parent-lifestyle",
        fallbackParentName = "Lifestyle & Discretionary (Demo)",
        categoryName = "Travel & Leisure",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.DISCRETIONARY
    ),
    LOAN_INTEREST(
        preferredSeedId = CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
        fallbackParentSeedId = CategorySeedData.SYSTEM_DEBT_INTEREST_PARENT_ID,
        fallbackParentName = "Debt & Interest",
        categoryName = "Loan / Credit Interest",
        flowType = FlowType.EXPENSE,
        economicClassification = EconomicClassification.FIXED_COMMITTED
    )
}

sealed interface DemoOperation {
    val occurredDate: LocalDate

    data class StandardTransaction(
        val flowType: FlowType,
        val amountMinorUnits: Long,
        val sourceAccount: DemoAccountKey,
        val destinationAccount: DemoAccountKey? = null,
        val categoryRole: DemoCategoryRole? = null,
        override val occurredDate: LocalDate,
        val note: String
    ) : DemoOperation

    data class DebtPaymentSplit(
        val principalMinorUnits: Long,
        val interestMinorUnits: Long,
        val paymentAccount: DemoAccountKey,
        val liabilityAccount: DemoAccountKey,
        val interestCategoryRole: DemoCategoryRole?,
        override val occurredDate: LocalDate,
        val note: String
    ) : DemoOperation

    data class CashReconciliationShortfall(
        val account: DemoAccountKey,
        val shortfallMinorUnits: Long,
        override val occurredDate: LocalDate
    ) : DemoOperation
}

data class DemoDatasetPlan(
    val datasetVersion: String,
    val datasetName: String,
    val coverageLabel: String,
    val startMonth: YearMonth,
    val endMonth: YearMonth,
    val currency: SupportedCurrency,
    val accounts: List<DemoAccountSpec>,
    val categoryRoles: List<DemoCategoryRole>,
    val operations: List<DemoOperation>,
    val signature: String
) {
    val expectedPostedTransactionCount: Int
        get() = operations.sumOf { op ->
            when (op) {
                is DemoOperation.StandardTransaction -> 1
                is DemoOperation.DebtPaymentSplit -> if (op.interestMinorUnits > 0L) 2 else 1
                is DemoOperation.CashReconciliationShortfall -> 1
            }
        }

    val reconciliationCount: Int
        get() = operations.count { it is DemoOperation.CashReconciliationShortfall }
}

object DemoDatasetSpec {

    const val DATASET_VERSION = "argental-12m-synthetic-v1"
    const val DATASET_NAME = "Argental 12-Month Demo Dataset"
    const val COVERAGE_LABEL = "December 2025 – November 2026"

    val START_MONTH: YearMonth = YearMonth.of(2025, 12)
    val END_MONTH: YearMonth = YearMonth.of(2026, 11)

    fun build(): DemoDatasetPlan {
        val accounts = listOf(
            DemoAccountSpec(
                key = DemoAccountKey.GTBANK,
                name = "GTBank Salary (Demo)",
                type = AccountType.BANK,
                openingBalanceMinorUnits = ngn(750_000L)
            ),
            DemoAccountSpec(
                key = DemoAccountKey.OPAY,
                name = "Opay Mobile (Demo)",
                type = AccountType.MOBILE_MONEY,
                openingBalanceMinorUnits = ngn(115_000L)
            ),
            DemoAccountSpec(
                key = DemoAccountKey.CASH,
                name = "Wallet Cash (Demo)",
                type = AccountType.CASH,
                openingBalanceMinorUnits = ngn(35_000L)
            ),
            DemoAccountSpec(
                key = DemoAccountKey.CREDIT_CARD,
                name = "Stanbic Credit Card (Demo)",
                type = AccountType.CREDIT,
                openingBalanceMinorUnits = ngn(75_000L)
            ),
            DemoAccountSpec(
                key = DemoAccountKey.LOAN,
                name = "Auto & Education Loan (Demo)",
                type = AccountType.DEBT_LIABILITY,
                openingBalanceMinorUnits = ngn(600_000L)
            )
        )

        val operations = buildOperations().sortedBy { it.occurredDate }
        val roles = DemoCategoryRole.entries.toList()
        val signature = computeSignature(accounts, operations)

        return DemoDatasetPlan(
            datasetVersion = DATASET_VERSION,
            datasetName = DATASET_NAME,
            coverageLabel = COVERAGE_LABEL,
            startMonth = START_MONTH,
            endMonth = END_MONTH,
            currency = SupportedCurrency.NGN,
            accounts = accounts,
            categoryRoles = roles,
            operations = operations,
            signature = signature
        )
    }

    private fun buildOperations(): List<DemoOperation> {
        return buildList {
            // =========================================================================
            // DECEMBER 2025 — Festive peak, year-end bonus, credit spend, holiday trip
            // =========================================================================
            add(income(2025, 12, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 420_000L, "December salary"))
            add(transfer(2025, 12, 3, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 90_000L, "Top-up Opay wallet"))
            add(transfer(2025, 12, 4, DemoAccountKey.GTBANK, DemoAccountKey.CASH, 40_000L, "ATM cash withdrawal"))
            add(expense(2025, 12, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2025, 12, 6, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 24_000L, "Prepaid meter recharge"))
            add(expense(2025, 12, 7, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Fibre & mobile data"))
            add(expense(2025, 12, 10, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 68_000L, "December market groceries"))
            add(expense(2025, 12, 12, DemoAccountKey.CASH, DemoCategoryRole.FUEL_TRANSIT, 34_000L, "Fuel & interstate commute"))
            add(income(2025, 12, 15, DemoAccountKey.GTBANK, DemoCategoryRole.BONUSES, 150_000L, "Year-end performance bonus"))
            add(debtSplit(2025, 12, 18, DemoAccountKey.GTBANK, DemoAccountKey.LOAN, 35_000L, 5_500L, "Loan installment — Dec"))
            add(expense(2025, 12, 20, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.DINING, 28_000L, "Festive dinner outings"))
            add(expense(2025, 12, 22, DemoAccountKey.GTBANK, DemoCategoryRole.SHOPPING, 58_000L, "December clothing & gifts"))
            add(expense(2025, 12, 26, DemoAccountKey.GTBANK, DemoCategoryRole.TRAVEL, 65_000L, "Holiday family travel"))

            // =========================================================================
            // JANUARY 2026 — Post-holiday reset, freelance gig, credit card paydown
            // =========================================================================
            add(income(2026, 1, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 420_000L, "January salary"))
            add(transfer(2026, 1, 4, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 85_000L, "Monthly Opay funding"))
            add(expense(2026, 1, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 1, 6, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 19_500L, "Prepaid power units"))
            add(expense(2026, 1, 7, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 15_000L, "Home internet plan"))
            add(expense(2026, 1, 11, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 52_000L, "Monthly food restock"))
            add(expense(2026, 1, 14, DemoAccountKey.CASH, DemoCategoryRole.COOKING_GAS_WATER, 13_500L, "12.5kg gas & water"))
            add(expense(2026, 1, 16, DemoAccountKey.OPAY, DemoCategoryRole.FUEL_TRANSIT, 29_000L, "Fuel & ride-share"))
            add(debtSplit(2026, 1, 18, DemoAccountKey.GTBANK, DemoAccountKey.LOAN, 35_000L, 5_200L, "Loan installment — Jan"))
            add(income(2026, 1, 22, DemoAccountKey.GTBANK, DemoCategoryRole.FREELANCE, 85_000L, "UI audit consulting"))
            add(debtSplit(2026, 1, 25, DemoAccountKey.GTBANK, DemoAccountKey.CREDIT_CARD, 40_000L, 2_400L, "Credit card paydown — Jan"))
            add(expense(2026, 1, 28, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.ENTERTAINMENT, 14_500L, "Streaming & cloud apps"))

            // =========================================================================
            // FEBRUARY 2026 — Tuition & maintenance spike -> genuine negative savings rate
            // =========================================================================
            add(income(2026, 2, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 420_000L, "February salary"))
            add(transfer(2026, 2, 3, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 80_000L, "Opay transfer"))
            add(transfer(2026, 2, 4, DemoAccountKey.GTBANK, DemoAccountKey.CASH, 25_000L, "Cash withdrawal"))
            add(expense(2026, 2, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 2, 6, DemoAccountKey.GTBANK, DemoCategoryRole.TUITION, 245_000L, "Annual certification & tuition"))
            add(expense(2026, 2, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 20_000L, "Prepaid electricity"))
            add(expense(2026, 2, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 15_000L, "Monthly internet"))
            add(expense(2026, 2, 11, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 50_000L, "Groceries & staples"))
            add(expense(2026, 2, 14, DemoAccountKey.GTBANK, DemoCategoryRole.VEHICLE_MAINTENANCE, 48_000L, "Brake service & oil change"))
            add(expense(2026, 2, 16, DemoAccountKey.OPAY, DemoCategoryRole.MEDICAL, 16_500L, "Dental check & pharmacy"))
            add(debtSplit(2026, 2, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 4_900L, "Loan installment — Feb"))
            add(expense(2026, 2, 21, DemoAccountKey.CASH, DemoCategoryRole.FUEL_TRANSIT, 26_000L, "Fuel refill"))

            // =========================================================================
            // MARCH 2026 — Steady recovery, HMO protection, consulting project
            // =========================================================================
            add(income(2026, 3, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 420_000L, "March salary"))
            add(transfer(2026, 3, 4, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 90_000L, "Opay funding"))
            add(expense(2026, 3, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 3, 6, DemoAccountKey.GTBANK, DemoCategoryRole.INSURANCE, 24_000L, "Quarterly HMO health plan"))
            add(expense(2026, 3, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 21_000L, "Electricity top-up"))
            add(expense(2026, 3, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Data & fibre"))
            add(expense(2026, 3, 12, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 55_000L, "Foodstuff & provisions"))
            add(income(2026, 3, 15, DemoAccountKey.GTBANK, DemoCategoryRole.FREELANCE, 110_000L, "Product design retainer"))
            add(debtSplit(2026, 3, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 4_600L, "Loan installment — Mar"))
            add(expense(2026, 3, 20, DemoAccountKey.OPAY, DemoCategoryRole.FUEL_TRANSIT, 31_000L, "Fuel & city transit"))
            add(expense(2026, 3, 24, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.DINING, 19_500L, "Client & weekend dining"))
            add(expense(2026, 3, 27, DemoAccountKey.CASH, DemoCategoryRole.HOUSEHOLD_SUPPLIES, 12_000L, "Cleaning & toiletries"))

            // =========================================================================
            // APRIL 2026 — Salary raise to ₦460k, refund inflow, lower discretionary
            // =========================================================================
            add(income(2026, 4, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "April salary (revised)"))
            add(transfer(2026, 4, 3, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 80_000L, "Opay transfer"))
            add(transfer(2026, 4, 4, DemoAccountKey.GTBANK, DemoAccountKey.CASH, 30_000L, "Cash withdrawal"))
            add(expense(2026, 4, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 4, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 18_500L, "Electricity top-up"))
            add(expense(2026, 4, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Home fibre & mobile"))
            add(expense(2026, 4, 12, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 49_000L, "Groceries"))
            add(income(2026, 4, 15, DemoAccountKey.OPAY, DemoCategoryRole.GIFTS_REFUNDS, 30_000L, "Travel expense reimbursement"))
            add(debtSplit(2026, 4, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 4_300L, "Loan installment — Apr"))
            add(expense(2026, 4, 20, DemoAccountKey.CASH, DemoCategoryRole.FUEL_TRANSIT, 27_000L, "Fuel refill"))
            add(debtSplit(2026, 4, 25, DemoAccountKey.GTBANK, DemoAccountKey.CREDIT_CARD, 35_000L, 1_800L, "Credit card paydown — Apr"))

            // =========================================================================
            // MAY 2026 — Disciplined low-spend month + freelance milestone
            // =========================================================================
            add(income(2026, 5, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "May salary"))
            add(transfer(2026, 5, 4, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 80_000L, "Monthly Opay allocation"))
            add(expense(2026, 5, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 5, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 17_500L, "Prepaid power"))
            add(expense(2026, 5, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Internet bundle"))
            add(expense(2026, 5, 11, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 46_000L, "Food essentials"))
            add(expense(2026, 5, 14, DemoAccountKey.CASH, DemoCategoryRole.COOKING_GAS_WATER, 14_000L, "Cooking gas refill"))
            add(debtSplit(2026, 5, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 4_000L, "Loan installment — May"))
            add(income(2026, 5, 20, DemoAccountKey.GTBANK, DemoCategoryRole.FREELANCE, 70_000L, "Prototype sprint"))
            add(expense(2026, 5, 24, DemoAccountKey.OPAY, DemoCategoryRole.FUEL_TRANSIT, 25_500L, "Fuel & BRT"))
            add(expense(2026, 5, 27, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.ENTERTAINMENT, 12_000L, "Digital subscriptions"))

            // =========================================================================
            // JUNE 2026 — Mid-year bonus, HMO, pharmacy, shopping (6M Horizon start)
            // =========================================================================
            add(income(2026, 6, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "June salary"))
            add(transfer(2026, 6, 3, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 130_000L, "Opay transfer"))
            add(transfer(2026, 6, 4, DemoAccountKey.GTBANK, DemoAccountKey.CASH, 35_000L, "Cash reserve top-up"))
            add(expense(2026, 6, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 6, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 22_000L, "Electricity recharge"))
            add(expense(2026, 6, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Home fibre & data"))
            add(expense(2026, 6, 10, DemoAccountKey.GTBANK, DemoCategoryRole.INSURANCE, 24_000L, "Quarterly HMO health plan"))
            add(expense(2026, 6, 12, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 56_000L, "Monthly groceries"))
            add(income(2026, 6, 15, DemoAccountKey.GTBANK, DemoCategoryRole.BONUSES, 95_000L, "Mid-year bonus"))
            add(debtSplit(2026, 6, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 3_700L, "Loan installment — Jun"))
            add(expense(2026, 6, 21, DemoAccountKey.GTBANK, DemoCategoryRole.MEDICAL, 22_500L, "Lab tests & vitamins"))
            add(expense(2026, 6, 24, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.SHOPPING, 34_000L, "Work shoes & electronics"))
            add(expense(2026, 6, 26, DemoAccountKey.OPAY, DemoCategoryRole.FUEL_TRANSIT, 30_000L, "Fuel refill"))

            // =========================================================================
            // JULY 2026 — Freelance payout, weekend travel, credit card paydown
            // =========================================================================
            add(income(2026, 7, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "July salary"))
            add(transfer(2026, 7, 4, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 95_000L, "Opay transfer"))
            add(expense(2026, 7, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 7, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 21_500L, "Prepaid electricity"))
            add(expense(2026, 7, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Internet plan"))
            add(expense(2026, 7, 12, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 54_000L, "Market groceries"))
            add(income(2026, 7, 15, DemoAccountKey.GTBANK, DemoCategoryRole.FREELANCE, 125_000L, "Mobile app architecture gig"))
            add(debtSplit(2026, 7, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 3_400L, "Loan installment — Jul"))
            add(expense(2026, 7, 21, DemoAccountKey.GTBANK, DemoCategoryRole.TRAVEL, 52_000L, "Abuja weekend trip"))
            add(expense(2026, 7, 24, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.DINING, 21_000L, "Restaurants & coffee"))
            add(debtSplit(2026, 7, 27, DemoAccountKey.GTBANK, DemoAccountKey.CREDIT_CARD, 45_000L, 1_500L, "Credit card paydown — Jul"))
            add(expense(2026, 7, 28, DemoAccountKey.CASH, DemoCategoryRole.FUEL_TRANSIT, 28_500L, "Fuel & airport drop-off"))

            // =========================================================================
            // AUGUST 2026 — Vehicle maintenance, cash gift/refund, Opay sweep to Bank
            // =========================================================================
            add(income(2026, 8, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "August salary"))
            add(transfer(2026, 8, 3, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 95_000L, "Opay transfer"))
            add(transfer(2026, 8, 4, DemoAccountKey.GTBANK, DemoAccountKey.CASH, 35_000L, "Cash withdrawal"))
            add(expense(2026, 8, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 8, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 23_000L, "Prepaid power"))
            add(expense(2026, 8, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Fibre & mobile data"))
            add(expense(2026, 8, 11, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 58_000L, "Groceries & staples"))
            add(expense(2026, 8, 14, DemoAccountKey.CASH, DemoCategoryRole.HOUSEHOLD_SUPPLIES, 16_000L, "Home supplies"))
            add(income(2026, 8, 16, DemoAccountKey.OPAY, DemoCategoryRole.GIFTS_REFUNDS, 40_000L, "Cashback & family gift"))
            add(debtSplit(2026, 8, 18, DemoAccountKey.GTBANK, DemoCategoryRole.LOAN, 35_000L, 3_100L, "Loan installment — Aug"))
            add(expense(2026, 8, 20, DemoAccountKey.GTBANK, DemoCategoryRole.VEHICLE_MAINTENANCE, 38_000L, "Tyre replacement & alignment"))
            add(transfer(2026, 8, 24, DemoAccountKey.OPAY, DemoAccountKey.GTBANK, 20_000L, "Sweep surplus to bank"))
            add(expense(2026, 8, 27, DemoAccountKey.OPAY, DemoCategoryRole.FUEL_TRANSIT, 32_000L, "Fuel refill"))

            // =========================================================================
            // SEPTEMBER 2026 — GENUINE ZERO-CONSUMPTION MONTH INSIDE 3M RUNWAY WINDOW
            // Includes income, an internal transfer, and principal-only debt payment,
            // with ZERO consumption expenses (0 FlowType.EXPENSE entries).
            // =========================================================================
            add(income(2026, 9, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "September salary"))
            add(transfer(2026, 9, 6, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 50_000L, "Liquidity buffer transfer"))
            add(income(2026, 9, 15, DemoAccountKey.GTBANK, DemoCategoryRole.FREELANCE, 75_000L, "Remote advisory fee"))
            add(debtSplit(2026, 9, 18, DemoAccountKey.GTBANK, DemoAccountKey.LOAN, 35_000L, 0L, "Principal-only loan payment — Sep"))

            // =========================================================================
            // OCTOBER 2026 — Normal expenses + Wallet Cash reconciliation adjustment
            // =========================================================================
            add(income(2026, 10, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "October salary"))
            add(transfer(2026, 10, 3, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 85_000L, "Opay transfer"))
            add(transfer(2026, 10, 4, DemoAccountKey.GTBANK, DemoAccountKey.CASH, 35_000L, "Cash withdrawal"))
            add(expense(2026, 10, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 10, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 20_500L, "Electricity top-up"))
            add(expense(2026, 10, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Internet renewal"))
            add(expense(2026, 10, 11, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 57_000L, "Groceries"))
            add(expense(2026, 10, 14, DemoAccountKey.CASH, DemoCategoryRole.COOKING_GAS_WATER, 15_000L, "Gas & dispenser water"))
            add(debtSplit(2026, 10, 18, DemoAccountKey.GTBANK, DemoAccountKey.LOAN, 35_000L, 2_600L, "Loan installment — Oct"))
            add(expense(2026, 10, 21, DemoAccountKey.OPAY, DemoCategoryRole.MEDICAL, 14_000L, "Pharmacy prescription"))
            add(expense(2026, 10, 24, DemoAccountKey.CASH, DemoCategoryRole.FUEL_TRANSIT, 29_000L, "Fuel refill"))
            add(expense(2026, 10, 26, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.DINING, 22_500L, "Team lunch & dinner"))
            add(
                DemoOperation.CashReconciliationShortfall(
                    account = DemoAccountKey.CASH,
                    shortfallMinorUnits = ngn(3_500L),
                    occurredDate = LocalDate.of(2026, 10, 28)
                )
            )

            // =========================================================================
            // NOVEMBER 2026 — Most recent completed month, freelance + card paydown
            // =========================================================================
            add(income(2026, 11, 2, DemoAccountKey.GTBANK, DemoCategoryRole.SALARY, 460_000L, "November salary"))
            add(transfer(2026, 11, 4, DemoAccountKey.GTBANK, DemoAccountKey.OPAY, 95_000L, "Opay funding"))
            add(expense(2026, 11, 5, DemoAccountKey.GTBANK, DemoCategoryRole.RENT, 110_000L, "Monthly rent"))
            add(expense(2026, 11, 7, DemoAccountKey.OPAY, DemoCategoryRole.ELECTRICITY, 22_500L, "Prepaid power"))
            add(expense(2026, 11, 8, DemoAccountKey.OPAY, DemoCategoryRole.INTERNET, 16_500L, "Fibre & mobile data"))
            add(expense(2026, 11, 10, DemoAccountKey.GTBANK, DemoCategoryRole.INSURANCE, 24_000L, "Quarterly HMO health plan"))
            add(expense(2026, 11, 12, DemoAccountKey.OPAY, DemoCategoryRole.GROCERIES, 60_000L, "Monthly food & provisions"))
            add(income(2026, 11, 15, DemoAccountKey.GTBANK, DemoCategoryRole.FREELANCE, 140_000L, "Q4 systems consulting"))
            add(debtSplit(2026, 11, 18, DemoAccountKey.GTBANK, DemoAccountKey.LOAN, 35_000L, 2_300L, "Loan installment — Nov"))
            add(expense(2026, 11, 21, DemoAccountKey.OPAY, DemoCategoryRole.FUEL_TRANSIT, 31_500L, "Fuel & city transit"))
            add(expense(2026, 11, 24, DemoAccountKey.CREDIT_CARD, DemoCategoryRole.ENTERTAINMENT, 15_500L, "Cinema & subscriptions"))
            add(expense(2026, 11, 26, DemoAccountKey.GTBANK, DemoCategoryRole.SHOPPING, 42_000L, "Clothing & home gadgets"))
            add(debtSplit(2026, 11, 28, DemoAccountKey.GTBANK, DemoAccountKey.CREDIT_CARD, 40_000L, 1_200L, "Credit card paydown — Nov"))
        }
    }

    private fun income(
        year: Int,
        month: Int,
        day: Int,
        account: DemoAccountKey,
        category: DemoCategoryRole,
        majorNgn: Long,
        note: String
    ): DemoOperation.StandardTransaction = DemoOperation.StandardTransaction(
        flowType = FlowType.INCOME,
        amountMinorUnits = ngn(majorNgn),
        sourceAccount = account,
        destinationAccount = null,
        categoryRole = category,
        occurredDate = LocalDate.of(year, month, day),
        note = note
    )

    private fun expense(
        year: Int,
        month: Int,
        day: Int,
        account: DemoAccountKey,
        category: DemoCategoryRole,
        majorNgn: Long,
        note: String
    ): DemoOperation.StandardTransaction = DemoOperation.StandardTransaction(
        flowType = FlowType.EXPENSE,
        amountMinorUnits = ngn(majorNgn),
        sourceAccount = account,
        destinationAccount = null,
        categoryRole = category,
        occurredDate = LocalDate.of(year, month, day),
        note = note
    )

    private fun transfer(
        year: Int,
        month: Int,
        day: Int,
        from: DemoAccountKey,
        to: DemoAccountKey,
        majorNgn: Long,
        note: String
    ): DemoOperation.StandardTransaction = DemoOperation.StandardTransaction(
        flowType = FlowType.INTERNAL_TRANSFER,
        amountMinorUnits = ngn(majorNgn),
        sourceAccount = from,
        destinationAccount = to,
        categoryRole = null,
        occurredDate = LocalDate.of(year, month, day),
        note = note
    )

    private fun debtSplit(
        year: Int,
        month: Int,
        day: Int,
        paymentAccount: DemoAccountKey,
        liabilityAccount: DemoAccountKey,
        principalMajorNgn: Long,
        interestMajorNgn: Long,
        note: String
    ): DemoOperation.DebtPaymentSplit = DemoOperation.DebtPaymentSplit(
        principalMinorUnits = ngn(principalMajorNgn),
        interestMinorUnits = ngn(interestMajorNgn),
        paymentAccount = paymentAccount,
        liabilityAccount = liabilityAccount,
        interestCategoryRole = if (interestMajorNgn > 0L) DemoCategoryRole.LOAN_INTEREST else null,
        occurredDate = LocalDate.of(year, month, day),
        note = note
    )

    private fun ngn(majorUnits: Long): Long =
        java.lang.Math.multiplyExact(majorUnits, SupportedCurrency.NGN.minorUnitsPerMajor)

    private fun computeSignature(
        accounts: List<DemoAccountSpec>,
        operations: List<DemoOperation>
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val sb = StringBuilder()
        sb.append(DATASET_VERSION).append('|')
        for (acc in accounts) {
            sb.append(acc.key.name).append(':')
                .append(acc.name).append(':')
                .append(acc.type.name).append(':')
                .append(acc.openingBalanceMinorUnits).append(';')
        }
        for (op in operations) {
            sb.append(op.occurredDate.toEpochDay()).append(':')
            when (op) {
                is DemoOperation.StandardTransaction -> {
                    sb.append("STD:")
                        .append(op.flowType.name).append(':')
                        .append(op.amountMinorUnits).append(':')
                        .append(op.sourceAccount.name).append(':')
                        .append(op.destinationAccount?.name ?: "").append(':')
                        .append(op.categoryRole?.name ?: "").append(':')
                        .append(op.note).append(';')
                }
                is DemoOperation.DebtPaymentSplit -> {
                    sb.append("DEBT:")
                        .append(op.principalMinorUnits).append(':')
                        .append(op.interestMinorUnits).append(':')
                        .append(op.paymentAccount.name).append(':')
                        .append(op.liabilityAccount.name).append(':')
                        .append(op.interestCategoryRole?.name ?: "").append(':')
                        .append(op.note).append(';')
                }
                is DemoOperation.CashReconciliationShortfall -> {
                    sb.append("RECON:")
                        .append(op.account.name).append(':')
                        .append(op.shortfallMinorUnits).append(';')
                }
            }
        }
        val hashBytes = digest.digest(sb.toString().toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { byte -> "%02x".format(byte) }
    }
}
