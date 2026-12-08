package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.TransactionOrigin
import java.math.BigInteger

data class MonthlyPulseSummary(
    val income: Money,
    val consumption: Money,
    val netSavings: Money,
    val savingsRateBasisPoints: Long?,
    val fixedCommitted: Money,
    val variableEssential: Money,
    val discretionary: Money,
    val unclassifiedConsumption: Money,
    val transactionCountInMonth: Int
) {
    val classifiedConsumption: Money
        get() = fixedCommitted + variableEssential + discretionary

    val hasUnclassifiedDiscrepancy: Boolean
        get() = unclassifiedConsumption.isPositive

    val isReconciledWithBreakdown: Boolean
        get() = classifiedConsumption + unclassifiedConsumption == consumption
}

data class HomeRecentTransactionItem(
    val id: String,
    val flowType: FlowType,
    val isCombinedDebtSplit: Boolean,
    val totalAmount: Money,
    val principalAmount: Money,
    val interestAmount: Money,
    val occurredDateEpochDay: Long,
    val sortTimestampMillis: Long,
    val title: String,
    val subtitle: String,
    val hasArchivedReference: Boolean,
    val economicClassification: EconomicClassification?,
    val reconciliationSignedDeltaMinorUnits: Long? = null
)

object MonthlyPulseCalculator {

    private val BASIS_POINT_SCALE = BigInteger.valueOf(10_000L)
    private val TWO = BigInteger.valueOf(2L)

    fun calculateMonthlyPulse(
        monthTransactions: List<TransactionEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): MonthlyPulseSummary {
        var incomeMinor = 0L
        var consumptionMinor = 0L
        var fixedMinor = 0L
        var variableMinor = 0L
        var discretionaryMinor = 0L
        var unclassifiedMinor = 0L
        var ordinaryTransactionCount = 0

        for (tx in monthTransactions) {
            if (tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
                tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT
            ) {
                continue
            }
            ordinaryTransactionCount++
            when (tx.flowType) {
                FlowType.INCOME -> {
                    incomeMinor = java.lang.Math.addExact(incomeMinor, tx.amountMinorUnits)
                }

                FlowType.EXPENSE -> {
                    consumptionMinor = java.lang.Math.addExact(consumptionMinor, tx.amountMinorUnits)
                    val classification = tx.categoryId?.let { categoriesById[it]?.economicClassification }
                    when (classification) {
                        EconomicClassification.FIXED_COMMITTED -> {
                            fixedMinor = java.lang.Math.addExact(fixedMinor, tx.amountMinorUnits)
                        }

                        EconomicClassification.VARIABLE_ESSENTIAL -> {
                            variableMinor = java.lang.Math.addExact(variableMinor, tx.amountMinorUnits)
                        }

                        EconomicClassification.DISCRETIONARY -> {
                            discretionaryMinor = java.lang.Math.addExact(discretionaryMinor, tx.amountMinorUnits)
                        }

                        null -> {
                            unclassifiedMinor = java.lang.Math.addExact(unclassifiedMinor, tx.amountMinorUnits)
                        }
                    }
                }

                FlowType.INTERNAL_TRANSFER,
                FlowType.DEBT_PRINCIPAL_REPAYMENT,
                FlowType.RECONCILIATION_ADJUSTMENT -> {
                    // Transfers, debt principal repayments, and reconciliation adjustments never count as income or consumption.
                }
            }
        }

        val income = Money(incomeMinor)
        val consumption = Money(consumptionMinor)
        val netSavings = income - consumption
        val savingsRateBps = computeRateBasisPoints(
            numeratorMinor = netSavings.minorUnits,
            denominatorMinor = income.minorUnits
        )

        return MonthlyPulseSummary(
            income = income,
            consumption = consumption,
            netSavings = netSavings,
            savingsRateBasisPoints = savingsRateBps,
            fixedCommitted = Money(fixedMinor),
            variableEssential = Money(variableMinor),
            discretionary = Money(discretionaryMinor),
            unclassifiedConsumption = Money(unclassifiedMinor),
            transactionCountInMonth = ordinaryTransactionCount
        )
    }

    fun computeRateBasisPoints(
        numeratorMinor: Long,
        denominatorMinor: Long
    ): Long? {
        if (denominatorMinor <= 0L) return null
        if (numeratorMinor == 0L) return 0L

        val isNegative = numeratorMinor < 0L
        val absNum = BigInteger.valueOf(numeratorMinor).abs()
        val denom = BigInteger.valueOf(denominatorMinor)

        val scaled = absNum * BASIS_POINT_SCALE
        val quotient = scaled / denom
        val remainder = scaled % denom
        val roundedAbs = if (remainder * TWO >= denom) quotient + BigInteger.ONE else quotient
        val signed = if (isNegative) roundedAbs.negate() else roundedAbs
        return signed.longValueExact()
    }

    fun formatBasisPointsPercent(basisPoints: Long?): String {
        if (basisPoints == null) return "—"
        val isNegative = basisPoints < 0L
        val absBps = if (isNegative) java.lang.Math.negateExact(basisPoints) else basisPoints
        val tenthsTotal = (absBps + 5L) / 10L
        if (tenthsTotal == 0L) return "0.0%"
        val wholePercent = tenthsTotal / 10L
        val tenthDigit = tenthsTotal % 10L
        val prefix = if (isNegative) "-" else ""
        return "$prefix$wholePercent.$tenthDigit%"
    }

    fun buildLatestUnifiedTransactions(
        allTransactions: List<TransactionEntity>,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>,
        limit: Int = 5
    ): List<HomeRecentTransactionItem> {
        if (allTransactions.isEmpty() || limit <= 0) return emptyList()

        val groupedByLink = allTransactions
            .filter { it.linkedGroupId != null }
            .groupBy { it.linkedGroupId!! }

        val consumedIds = mutableSetOf<String>()
        val unified = mutableListOf<HomeRecentTransactionItem>()

        for ((groupId, groupTxs) in groupedByLink) {
            val principalTx = groupTxs.firstOrNull { it.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT }
            val interestTx = groupTxs.firstOrNull { it.flowType == FlowType.EXPENSE }
            if (principalTx != null && interestTx != null && groupTxs.size == 2) {
                consumedIds.add(principalTx.id)
                consumedIds.add(interestTx.id)

                val sourceAcc = accountsById[principalTx.sourceAccountId]
                val destAcc = principalTx.destinationAccountId?.let { accountsById[it] }
                val interestCat = interestTx.categoryId?.let { categoriesById[it] }

                val principalMoney = Money(principalTx.amountMinorUnits)
                val interestMoney = Money(interestTx.amountMinorUnits)
                val totalMoney = principalMoney + interestMoney

                val title = principalTx.note.ifBlank {
                    "Debt Payment → ${destAcc?.name ?: "Liability"}"
                }
                val subtitle = "${sourceAcc?.name ?: "Unknown"} → ${destAcc?.name ?: "Liability"} • Principal + Interest"
                val hasArchived = sourceAcc?.isArchived == true ||
                    destAcc?.isArchived == true ||
                    interestCat?.isArchived == true

                unified.add(
                    HomeRecentTransactionItem(
                        id = "split:$groupId",
                        flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                        isCombinedDebtSplit = true,
                        totalAmount = totalMoney,
                        principalAmount = principalMoney,
                        interestAmount = interestMoney,
                        occurredDateEpochDay = principalTx.occurredDateEpochDay,
                        sortTimestampMillis = maxOf(
                            principalTx.createdAtEpochMillis,
                            interestTx.createdAtEpochMillis
                        ),
                        title = title,
                        subtitle = subtitle,
                        hasArchivedReference = hasArchived,
                        economicClassification = interestCat?.economicClassification
                    )
                )
            }
        }

        for (tx in allTransactions) {
            if (tx.id in consumedIds) continue
            unified.add(buildSingleItem(tx, accountsById, categoriesById))
        }

        return unified
            .sortedWith(
                compareByDescending<HomeRecentTransactionItem> { it.occurredDateEpochDay }
                    .thenByDescending { it.sortTimestampMillis }
            )
            .take(limit)
    }

    private fun buildSingleItem(
        tx: TransactionEntity,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): HomeRecentTransactionItem {
        val sourceAcc = accountsById[tx.sourceAccountId]
        val destAcc = tx.destinationAccountId?.let { accountsById[it] }
        val category = tx.categoryId?.let { categoriesById[it] }
        val parentCat = category?.parentCategoryId?.let { categoriesById[it] }

        val categoryLabel = when {
            category != null && parentCat != null && parentCat.id != category.id ->
                "${parentCat.name} • ${category.name}"
            category != null -> category.name
            else -> null
        }

        val isReconciliation = tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
            tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT

        val reconciliationSignedDelta = if (isReconciliation && sourceAcc != null &&
            tx.reconciliationAccountDirection != null
        ) {
            LedgerPostingPlanner.signedAccountDelta(
                accountType = sourceAcc.type,
                direction = tx.reconciliationAccountDirection,
                amountMinorUnits = tx.amountMinorUnits
            )
        } else {
            null
        }

        val title = when {
            isReconciliation ->
                tx.note.ifBlank { LedgerPostingPlanner.RECONCILIATION_LABEL }
            tx.flowType == FlowType.EXPENSE || tx.flowType == FlowType.INCOME ->
                tx.note.ifBlank { categoryLabel ?: flowLabel(tx.flowType) }
            tx.flowType == FlowType.INTERNAL_TRANSFER ->
                tx.note.ifBlank {
                    "Transfer: ${sourceAcc?.name ?: "Account"} → ${destAcc?.name ?: "Account"}"
                }
            tx.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT ->
                tx.note.ifBlank {
                    "Debt Payment → ${destAcc?.name ?: "Liability"}"
                }
            else -> flowLabel(tx.flowType)
        }

        val subtitle = when (tx.flowType) {
            FlowType.EXPENSE -> buildString {
                if (categoryLabel != null) {
                    append(categoryLabel)
                    append(" • ")
                }
                append(sourceAcc?.name ?: "Unknown Account")
                if (sourceAcc?.type == AccountType.CREDIT) {
                    append(" (Credit)")
                }
            }
            FlowType.INCOME -> buildString {
                if (categoryLabel != null) {
                    append(categoryLabel)
                    append(" • ")
                }
                append(sourceAcc?.name ?: "Unknown Account")
            }
            FlowType.INTERNAL_TRANSFER ->
                "${sourceAcc?.name ?: "Unknown"} → ${destAcc?.name ?: "Unknown"}"
            FlowType.DEBT_PRINCIPAL_REPAYMENT ->
                "${sourceAcc?.name ?: "Unknown"} → ${destAcc?.name ?: "Unknown"} • Principal only"
            FlowType.RECONCILIATION_ADJUSTMENT -> {
                val accountName = sourceAcc?.name ?: "Unknown Account"
                when {
                    sourceAcc == null || reconciliationSignedDelta == null ->
                        "$accountName • Balance correction"
                    sourceAcc.type.isAsset && reconciliationSignedDelta > 0L ->
                        "$accountName • Balance adjusted up"
                    sourceAcc.type.isAsset ->
                        "$accountName • Balance adjusted down"
                    reconciliationSignedDelta > 0L ->
                        "$accountName • Debt adjusted up"
                    else ->
                        "$accountName • Debt adjusted down"
                }
            }
        }

        val hasArchived = sourceAcc?.isArchived == true ||
            destAcc?.isArchived == true ||
            category?.isArchived == true

        val amount = Money(tx.amountMinorUnits)
        return HomeRecentTransactionItem(
            id = tx.id,
            flowType = tx.flowType,
            isCombinedDebtSplit = false,
            totalAmount = amount,
            principalAmount = amount,
            interestAmount = Money.ZERO,
            occurredDateEpochDay = tx.occurredDateEpochDay,
            sortTimestampMillis = tx.createdAtEpochMillis,
            title = title,
            subtitle = subtitle,
            hasArchivedReference = hasArchived,
            economicClassification = if (!isReconciliation && tx.flowType == FlowType.EXPENSE) {
                category?.economicClassification
            } else {
                null
            },
            reconciliationSignedDeltaMinorUnits = reconciliationSignedDelta
        )
    }

    private fun flowLabel(flowType: FlowType): String {
        return when (flowType) {
            FlowType.EXPENSE -> "Expense"
            FlowType.INCOME -> "Income"
            FlowType.INTERNAL_TRANSFER -> "Transfer"
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Debt Payment"
            FlowType.RECONCILIATION_ADJUSTMENT -> "Reconciliation Adjustment"
        }
    }
}
