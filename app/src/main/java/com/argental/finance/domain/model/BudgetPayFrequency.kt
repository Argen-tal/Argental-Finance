package com.argental.finance.domain.model

enum class BudgetPayFrequency(
    val displayName: String,
    val description: String
) {
    MONTHLY_CALENDAR(
        displayName = "Monthly (Calendar)",
        description = "Runs from the 1st to the last day of each calendar month."
    ),
    MONTHLY_CUSTOM_DAY(
        displayName = "Monthly (Custom Day)",
        description = "Starts on your chosen payday each month and carries across month boundaries."
    ),
    BIWEEKLY(
        displayName = "Biweekly (14 Days)",
        description = "Repeats every 14 days from your selected payday anchor."
    ),
    WEEKLY(
        displayName = "Weekly (7 Days)",
        description = "Repeats every 7 days from your selected payday anchor."
    ),
    IRREGULAR(
        displayName = "Irregular / Variable",
        description = "Uses a monthly planning horizon based on a conservative baseline income."
    );

    companion object {
        fun fromNameOrDefault(name: String?): BudgetPayFrequency {
            if (name.isNullOrBlank()) return MONTHLY_CALENDAR
            return entries.firstOrNull { it.name == name } ?: MONTHLY_CALENDAR
        }
    }
}
