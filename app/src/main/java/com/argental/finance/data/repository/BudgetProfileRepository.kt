package com.argental.finance.data.repository

import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.TransactionRunner
import com.argental.finance.data.local.dao.BudgetProfileDao
import com.argental.finance.data.local.entity.BudgetProfileEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BudgetProfileError {
    val message: String

    data class NegativeAmount(val fieldName: String) : BudgetProfileError {
        override val message: String = "$fieldName cannot be negative."
    }
}

sealed interface BudgetProfileResult<out T> {
    data class Success<T>(val value: T) : BudgetProfileResult<T>
    data class Failure(val error: BudgetProfileError) : BudgetProfileResult<Nothing>
}

@Singleton
class BudgetProfileRepository @Inject constructor(
    private val transactionRunner: TransactionRunner,
    private val budgetProfileDao: BudgetProfileDao,
    private val timeProvider: TimeProvider
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeEffectiveBudgetProfile(yearMonth: YearMonth): Flow<BudgetProfileEntity?> {
        val key = yearMonth.toString()
        return budgetProfileDao.observeBudgetProfile(key).mapLatest { exactProfile ->
            exactProfile ?: budgetProfileDao.getLatestBudgetProfileUpTo(key)
        }
    }

    suspend fun getEffectiveBudgetProfile(yearMonth: YearMonth): BudgetProfileEntity? {
        val key = yearMonth.toString()
        return budgetProfileDao.getBudgetProfile(key)
            ?: budgetProfileDao.getLatestBudgetProfileUpTo(key)
    }

    suspend fun saveBudgetProfile(
        yearMonth: YearMonth,
        expectedMonthlyIncomeMinorUnits: Long,
        committedFixedBillsMinorUnits: Long,
        monthlySavingsTargetMinorUnits: Long
    ): BudgetProfileResult<BudgetProfileEntity> {
        if (expectedMonthlyIncomeMinorUnits < 0L) {
            return BudgetProfileResult.Failure(
                BudgetProfileError.NegativeAmount("Expected income")
            )
        }
        if (committedFixedBillsMinorUnits < 0L) {
            return BudgetProfileResult.Failure(
                BudgetProfileError.NegativeAmount("Fixed commitments")
            )
        }
        if (monthlySavingsTargetMinorUnits < 0L) {
            return BudgetProfileResult.Failure(
                BudgetProfileError.NegativeAmount("Savings target")
            )
        }

        val entity = BudgetProfileEntity(
            yearMonth = yearMonth.toString(),
            expectedMonthlyIncomeMinorUnits = expectedMonthlyIncomeMinorUnits,
            committedFixedBillsMinorUnits = committedFixedBillsMinorUnits,
            monthlySavingsTargetMinorUnits = monthlySavingsTargetMinorUnits,
            updatedAtEpochMillis = timeProvider.currentTimeMillis()
        )
        transactionRunner.runInTransaction {
            budgetProfileDao.upsertBudgetProfile(entity)
        }
        return BudgetProfileResult.Success(entity)
    }
}
