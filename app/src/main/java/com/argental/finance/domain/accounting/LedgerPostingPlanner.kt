package com.argental.finance.domain.accounting

import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerAccountKind
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.TransactionOrigin
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

object LedgerPostingPlanner {

    const val RECONCILIATION_LABEL = "Unreconciled Cash Leak"

    fun epochDayFromMillis(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .toLocalDate()
            .toEpochDay()
    }

    fun signedAccountDelta(
        accountType: AccountType,
        direction: LedgerDirection,
        amountMinorUnits: Long
    ): Long {
        require(amountMinorUnits > 0L) { "Ledger entry amount must be strictly positive." }
        return if (accountType.isAsset) {
            when (direction) {
                LedgerDirection.DEBIT -> amountMinorUnits
                LedgerDirection.CREDIT -> java.lang.Math.negateExact(amountMinorUnits)
            }
        } else {
            // Liabilities are stored as positive amounts owed; CREDIT increases liability, DEBIT reduces it.
            when (direction) {
                LedgerDirection.CREDIT -> amountMinorUnits
                LedgerDirection.DEBIT -> java.lang.Math.negateExact(amountMinorUnits)
            }
        }
    }

    fun reconstructBalance(
        accountType: AccountType,
        openingBalanceMinorUnits: Long,
        totalDebitsMinorUnits: Long,
        totalCreditsMinorUnits: Long
    ): Long {
        val netMovement = if (accountType.isAsset) {
            java.lang.Math.subtractExact(totalDebitsMinorUnits, totalCreditsMinorUnits)
        } else {
            java.lang.Math.subtractExact(totalCreditsMinorUnits, totalDebitsMinorUnits)
        }
        return java.lang.Math.addExact(openingBalanceMinorUnits, netMovement)
    }

    fun verifyTransactionBalanced(entries: List<LedgerEntryEntity>): Boolean {
        if (entries.size < 2) return false
        var debits = 0L
        var credits = 0L
        for (entry in entries) {
            if (entry.amountMinorUnits <= 0L) return false
            when (entry.direction) {
                LedgerDirection.DEBIT -> debits = java.lang.Math.addExact(debits, entry.amountMinorUnits)
                LedgerDirection.CREDIT -> credits = java.lang.Math.addExact(credits, entry.amountMinorUnits)
            }
        }
        return debits == credits
    }

    fun computeReversalDeltas(
        entries: List<LedgerEntryEntity>,
        accountsById: Map<String, AccountEntity>
    ): AccountingResult<Map<String, Long>> {
        val reversalDeltas = linkedMapOf<String, Long>()
        for (entry in entries) {
            if (entry.ledgerAccountKind != LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT) continue
            val accountId = entry.accountId ?: continue
            val account = accountsById[accountId]
                ?: return AccountingResult.Failure(AccountingError.AccountNotFound(accountId))
            val appliedDelta = signedAccountDelta(account.type, entry.direction, entry.amountMinorUnits)
            val reversal = java.lang.Math.negateExact(appliedDelta)
            val accumulated = reversalDeltas[accountId] ?: 0L
            reversalDeltas[accountId] = java.lang.Math.addExact(accumulated, reversal)
        }
        return AccountingResult.Success(reversalDeltas)
    }

    fun planSingleTransaction(
        transactionId: String,
        draft: TransactionDraft,
        sourceAccount: AccountEntity,
        destinationAccount: AccountEntity?,
        category: CategoryEntity?,
        nowEpochMillis: Long,
        createdAtEpochMillis: Long = nowEpochMillis,
        maxOccurredDateEpochDay: Long = epochDayFromMillis(nowEpochMillis)
    ): AccountingResult<PlannedTransaction> {
        if (draft.amountMinorUnits <= 0L) {
            return AccountingResult.Failure(AccountingError.NonPositiveAmount)
        }
        if (draft.occurredDateEpochDay > maxOccurredDateEpochDay) {
            return AccountingResult.Failure(AccountingError.FutureDateNotAllowed)
        }
        if (sourceAccount.isArchived) {
            return AccountingResult.Failure(AccountingError.ArchivedAccount(sourceAccount.name))
        }
        if (destinationAccount != null && destinationAccount.isArchived) {
            return AccountingResult.Failure(AccountingError.ArchivedAccount(destinationAccount.name))
        }

        val entries = when (draft.flowType) {
            FlowType.INCOME -> {
                if (draft.destinationAccountId != null) {
                    return AccountingResult.Failure(AccountingError.UnexpectedDestinationAccount)
                }
                if (!sourceAccount.type.isAsset) {
                    return AccountingResult.Failure(
                        AccountingError.InvalidAccountForFlowType(
                            "Income must be received into an asset account (Cash, Bank, or Mobile Money)."
                        )
                    )
                }
                val validCategory = validateCategory(category, FlowType.INCOME)
                    ?: return AccountingResult.Failure(AccountingError.CategoryRequired)
                if (validCategory is AccountingResult.Failure) return validCategory
                val cat = (validCategory as AccountingResult.Success).value

                listOf(
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 0,
                        ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                        accountId = sourceAccount.id,
                        categoryId = null,
                        direction = LedgerDirection.DEBIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    ),
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 1,
                        ledgerAccountKind = LedgerAccountKind.CATEGORY,
                        accountId = null,
                        categoryId = cat.id,
                        direction = LedgerDirection.CREDIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    )
                )
            }

            FlowType.EXPENSE -> {
                if (draft.destinationAccountId != null) {
                    return AccountingResult.Failure(AccountingError.UnexpectedDestinationAccount)
                }
                if (sourceAccount.type == AccountType.DEBT_LIABILITY) {
                    return AccountingResult.Failure(
                        AccountingError.InvalidAccountForFlowType(
                            "Expenses can be paid from Cash, Bank, Mobile Money, or Credit accounts."
                        )
                    )
                }
                val validCategory = validateCategory(category, FlowType.EXPENSE)
                    ?: return AccountingResult.Failure(AccountingError.CategoryRequired)
                if (validCategory is AccountingResult.Failure) return validCategory
                val cat = (validCategory as AccountingResult.Success).value

                listOf(
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 0,
                        ledgerAccountKind = LedgerAccountKind.CATEGORY,
                        accountId = null,
                        categoryId = cat.id,
                        direction = LedgerDirection.DEBIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    ),
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 1,
                        ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                        accountId = sourceAccount.id,
                        categoryId = null,
                        direction = LedgerDirection.CREDIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    )
                )
            }

            FlowType.INTERNAL_TRANSFER -> {
                if (draft.categoryId != null) {
                    return AccountingResult.Failure(AccountingError.UnexpectedCategory)
                }
                val dest = destinationAccount
                    ?: return AccountingResult.Failure(AccountingError.DestinationAccountRequired)
                if (sourceAccount.id == dest.id) {
                    return AccountingResult.Failure(AccountingError.SameTransferAccounts)
                }
                if (!sourceAccount.type.isLiquidCash || !dest.type.isLiquidCash) {
                    return AccountingResult.Failure(
                        AccountingError.InvalidAccountForFlowType(
                            "Internal transfers only move money between liquid accounts. Use Debt Principal Repayment to pay liabilities."
                        )
                    )
                }

                listOf(
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 0,
                        ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                        accountId = dest.id,
                        categoryId = null,
                        direction = LedgerDirection.DEBIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    ),
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 1,
                        ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                        accountId = sourceAccount.id,
                        categoryId = null,
                        direction = LedgerDirection.CREDIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    )
                )
            }

            FlowType.DEBT_PRINCIPAL_REPAYMENT -> {
                if (draft.categoryId != null) {
                    return AccountingResult.Failure(AccountingError.UnexpectedCategory)
                }
                val liability = destinationAccount
                    ?: return AccountingResult.Failure(AccountingError.DestinationAccountRequired)
                if (sourceAccount.id == liability.id) {
                    return AccountingResult.Failure(AccountingError.SameTransferAccounts)
                }
                if (!sourceAccount.type.isAsset) {
                    return AccountingResult.Failure(
                        AccountingError.InvalidAccountForFlowType(
                            "Debt principal repayment must be paid from an asset account."
                        )
                    )
                }
                if (!liability.type.isLiability) {
                    return AccountingResult.Failure(
                        AccountingError.InvalidAccountForFlowType(
                            "Debt principal repayment destination must be a Credit or Debt/Liability account."
                        )
                    )
                }

                listOf(
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 0,
                        ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                        accountId = liability.id,
                        categoryId = null,
                        direction = LedgerDirection.DEBIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    ),
                    LedgerEntryEntity(
                        id = newId(),
                        transactionId = transactionId,
                        entryIndex = 1,
                        ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                        accountId = sourceAccount.id,
                        categoryId = null,
                        direction = LedgerDirection.CREDIT,
                        amountMinorUnits = draft.amountMinorUnits,
                        occurredDateEpochDay = draft.occurredDateEpochDay
                    )
                )
            }
        }

        if (!verifyTransactionBalanced(entries)) {
            return AccountingResult.Failure(AccountingError.LedgerImbalance(transactionId))
        }

        val accountsById = buildMap {
            put(sourceAccount.id, sourceAccount)
            if (destinationAccount != null) put(destinationAccount.id, destinationAccount)
        }
        val deltas = aggregateAccountDeltas(entries, accountsById)

        val transaction = TransactionEntity(
            id = transactionId,
            flowType = draft.flowType,
            amountMinorUnits = draft.amountMinorUnits,
            sourceAccountId = sourceAccount.id,
            destinationAccountId = destinationAccount?.id,
            categoryId = category?.id,
            occurredDateEpochDay = draft.occurredDateEpochDay,
            note = draft.note.trim(),
            origin = draft.origin,
            linkedGroupId = draft.linkedGroupId,
            recurringScheduleId = draft.recurringScheduleId,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = nowEpochMillis
        )

        return AccountingResult.Success(
            PlannedTransaction(
                transaction = transaction,
                ledgerEntries = entries,
                accountBalanceDeltas = deltas
            )
        )
    }

    fun planDebtPaymentWithInterest(
        principalTransactionId: String,
        interestTransactionId: String,
        linkedGroupId: String,
        draft: DebtPaymentDraft,
        paymentAccount: AccountEntity,
        liabilityAccount: AccountEntity,
        interestCategory: CategoryEntity?,
        nowEpochMillis: Long,
        maxOccurredDateEpochDay: Long = epochDayFromMillis(nowEpochMillis)
    ): AccountingResult<List<PlannedTransaction>> {
        if (draft.principalMinorUnits <= 0L) {
            return AccountingResult.Failure(AccountingError.NonPositiveAmount)
        }
        if (draft.interestMinorUnits < 0L) {
            return AccountingResult.Failure(AccountingError.NegativeAmount("Interest"))
        }
        if (draft.occurredDateEpochDay > maxOccurredDateEpochDay) {
            return AccountingResult.Failure(AccountingError.FutureDateNotAllowed)
        }

        val hasInterest = draft.interestMinorUnits > 0L
        val groupId = if (hasInterest) linkedGroupId else null

        val principalResult = planSingleTransaction(
            transactionId = principalTransactionId,
            draft = TransactionDraft(
                flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                amountMinorUnits = draft.principalMinorUnits,
                sourceAccountId = draft.paymentAccountId,
                destinationAccountId = draft.liabilityAccountId,
                categoryId = null,
                occurredDateEpochDay = draft.occurredDateEpochDay,
                note = draft.note,
                origin = draft.origin,
                linkedGroupId = groupId,
                recurringScheduleId = draft.recurringScheduleId
            ),
            sourceAccount = paymentAccount,
            destinationAccount = liabilityAccount,
            category = null,
            nowEpochMillis = nowEpochMillis,
            maxOccurredDateEpochDay = maxOccurredDateEpochDay
        )
        if (principalResult is AccountingResult.Failure) {
            return principalResult
        }

        val planned = mutableListOf((principalResult as AccountingResult.Success).value)

        if (hasInterest) {
            val interestNote = if (draft.note.isBlank()) {
                "Loan / Credit Interest"
            } else {
                "${draft.note.trim()} (Interest)"
            }
            val interestResult = planSingleTransaction(
                transactionId = interestTransactionId,
                draft = TransactionDraft(
                    flowType = FlowType.EXPENSE,
                    amountMinorUnits = draft.interestMinorUnits,
                    sourceAccountId = draft.paymentAccountId,
                    destinationAccountId = null,
                    categoryId = draft.interestCategoryId,
                    occurredDateEpochDay = draft.occurredDateEpochDay,
                    note = interestNote,
                    origin = draft.origin,
                    linkedGroupId = groupId,
                    recurringScheduleId = draft.recurringScheduleId
                ),
                sourceAccount = paymentAccount,
                destinationAccount = null,
                category = interestCategory,
                nowEpochMillis = nowEpochMillis + 1L,
                maxOccurredDateEpochDay = maxOccurredDateEpochDay
            )
            if (interestResult is AccountingResult.Failure) {
                return interestResult
            }
            planned.add((interestResult as AccountingResult.Success).value)
        }

        return AccountingResult.Success(planned)
    }

    fun planReconciliationAdjustment(
        transactionId: String,
        reconciliationRecordId: String,
        account: AccountEntity,
        actualBalanceMinorUnits: Long,
        occurredDateEpochDay: Long,
        nowEpochMillis: Long,
        maxOccurredDateEpochDay: Long = epochDayFromMillis(nowEpochMillis)
    ): AccountingResult<PlannedReconciliation> {
        if (occurredDateEpochDay > maxOccurredDateEpochDay) {
            return AccountingResult.Failure(AccountingError.FutureDateNotAllowed)
        }
        if (account.isArchived) {
            return AccountingResult.Failure(AccountingError.ArchivedAccount(account.name))
        }

        val calculated = account.currentBalanceMinorUnits
        val discrepancy = try {
            java.lang.Math.subtractExact(actualBalanceMinorUnits, calculated)
        } catch (_: ArithmeticException) {
            return AccountingResult.Failure(
                AccountingError.NumericOverflow("Reconciliation discrepancy overflows 64-bit minor units.")
            )
        }

        if (discrepancy == 0L) {
            return AccountingResult.Success(
                PlannedReconciliation(
                    record = ReconciliationRecordEntity(
                        id = reconciliationRecordId,
                        accountId = account.id,
                        reconciledAtEpochMillis = nowEpochMillis,
                        calculatedBalanceMinorUnits = calculated,
                        actualBalanceMinorUnits = actualBalanceMinorUnits,
                        discrepancyMinorUnits = 0L,
                        adjustmentTransactionId = null
                    ),
                    adjustment = null
                )
            )
        }

        val absDiscrepancy = try {
            if (discrepancy < 0L) java.lang.Math.negateExact(discrepancy) else discrepancy
        } catch (_: ArithmeticException) {
            return AccountingResult.Failure(
                AccountingError.NumericOverflow("Reconciliation adjustment overflows 64-bit minor units.")
            )
        }

        val accountDirection = if (account.type.isAsset) {
            if (discrepancy > 0L) LedgerDirection.DEBIT else LedgerDirection.CREDIT
        } else {
            if (discrepancy > 0L) LedgerDirection.CREDIT else LedgerDirection.DEBIT
        }
        val systemDirection = if (accountDirection == LedgerDirection.DEBIT) {
            LedgerDirection.CREDIT
        } else {
            LedgerDirection.DEBIT
        }

        val effectiveFlowType = if (discrepancy < 0L && account.type.isAsset || discrepancy > 0L && account.type.isLiability) {
            FlowType.EXPENSE
        } else {
            FlowType.INCOME
        }

        val entries = listOf(
            LedgerEntryEntity(
                id = newId(),
                transactionId = transactionId,
                entryIndex = 0,
                ledgerAccountKind = LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT,
                accountId = account.id,
                categoryId = null,
                direction = accountDirection,
                amountMinorUnits = absDiscrepancy,
                occurredDateEpochDay = occurredDateEpochDay
            ),
            LedgerEntryEntity(
                id = newId(),
                transactionId = transactionId,
                entryIndex = 1,
                ledgerAccountKind = LedgerAccountKind.RECONCILIATION_SYSTEM,
                accountId = null,
                categoryId = null,
                direction = systemDirection,
                amountMinorUnits = absDiscrepancy,
                occurredDateEpochDay = occurredDateEpochDay
            )
        )

        val transaction = TransactionEntity(
            id = transactionId,
            flowType = effectiveFlowType,
            amountMinorUnits = absDiscrepancy,
            sourceAccountId = account.id,
            destinationAccountId = null,
            categoryId = null,
            occurredDateEpochDay = occurredDateEpochDay,
            note = RECONCILIATION_LABEL,
            origin = TransactionOrigin.RECONCILIATION_ADJUSTMENT,
            linkedGroupId = null,
            recurringScheduleId = null,
            createdAtEpochMillis = nowEpochMillis,
            updatedAtEpochMillis = nowEpochMillis
        )

        val deltas = mapOf(account.id to discrepancy)

        return AccountingResult.Success(
            PlannedReconciliation(
                record = ReconciliationRecordEntity(
                    id = reconciliationRecordId,
                    accountId = account.id,
                    reconciledAtEpochMillis = nowEpochMillis,
                    calculatedBalanceMinorUnits = calculated,
                    actualBalanceMinorUnits = actualBalanceMinorUnits,
                    discrepancyMinorUnits = discrepancy,
                    adjustmentTransactionId = transactionId
                ),
                adjustment = PlannedTransaction(
                    transaction = transaction,
                    ledgerEntries = entries,
                    accountBalanceDeltas = deltas
                )
            )
        )
    }

    private fun validateCategory(
        category: CategoryEntity?,
        expectedFlowType: FlowType
    ): AccountingResult<CategoryEntity>? {
        if (category == null) return null
        if (category.isArchived) {
            return AccountingResult.Failure(AccountingError.ArchivedCategory(category.name))
        }
        if (category.flowType != expectedFlowType) {
            return AccountingResult.Failure(
                AccountingError.CategoryFlowMismatch(
                    expectedFlowType = expectedFlowType,
                    actualFlowType = category.flowType
                )
            )
        }
        return AccountingResult.Success(category)
    }

    private fun aggregateAccountDeltas(
        entries: List<LedgerEntryEntity>,
        accountsById: Map<String, AccountEntity>
    ): Map<String, Long> {
        val deltas = linkedMapOf<String, Long>()
        for (entry in entries) {
            if (entry.ledgerAccountKind != LedgerAccountKind.ASSET_OR_LIABILITY_ACCOUNT) continue
            val accountId = entry.accountId ?: continue
            val account = accountsById.getValue(accountId)
            val signedDelta = signedAccountDelta(account.type, entry.direction, entry.amountMinorUnits)
            deltas[accountId] = java.lang.Math.addExact(deltas[accountId] ?: 0L, signedDelta)
        }
        return deltas
    }

    private fun newId(): String = UUID.randomUUID().toString()
}
