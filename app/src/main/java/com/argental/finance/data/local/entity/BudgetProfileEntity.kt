package com.argental.finance.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "budget_profiles")
data class BudgetProfileEntity(
    @PrimaryKey
    val yearMonth: String,
    val expectedMonthlyIncomeMinorUnits: Long,
    val committedFixedBillsMinorUnits: Long,
    val monthlySavingsTargetMinorUnits: Long,
    val updatedAtEpochMillis: Long
)
