package com.argental.finance.domain.accounting

import com.argental.finance.core.money.Money
import com.argental.finance.data.local.entity.LedgerEntryEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.TransactionOrigin

sealed interface AccountingError {
    val message: String

    data object NonPositiveAmount : AccountingError {
        override val message: String = "Amount must be greater than zero."
    }

    data class NegativeAmount(val fieldName: String) : AccountingError {
        override val message: String = "$fieldName cannot be negative."
    }

    data object FutureDateNotAllowed : AccountingError {
        override val message: String = "Transaction date cannot be in the future."
    }

    data class AccountNotFound(val accountId: String) : AccountingError {
        override val message: String = "Account not found: $accountId"
    }

    data class ArchivedAccount(val accountName: String) : AccountingError {
        override val message: String = "Cannot post transactions to archived account: $accountName"
    }

    data class CategoryNotFound(val categoryId: String) : AccountingError {
        override val message: String = "Category not found: $categoryId"
    }

    data class ArchivedCategory(val categoryName: String) : AccountingError {
        override val message: String = "Cannot post transactions to archived category: $categoryName"
    }

    data object SameTransferAccounts : AccountingError {
        override val message: String = "Source and destination accounts must be different."
    }

    data object DestinationAccountRequired : AccountingError {
        override val message: String = "A destination account is required for this flow type."
    }

    data object UnexpectedDestinationAccount : AccountingError {
        override val message: String = "Destination account is not applicable for this flow type."
    }

    data object CategoryRequired : AccountingError {
        override val message: String = "A category is required for income and expense transactions."
    }

    data object UnexpectedCategory : AccountingError {
        override val message: String = "Categories are not used for transfers or debt principal repayments."
    }

    data class CategoryFlowMismatch(
        val expectedFlowType: FlowType,
        val actualFlowType: FlowType
    ) : AccountingError {
        override val message: String =
            "Category flow type ($actualFlowType) does not match transaction flow type ($expectedFlowType)."
    }

    data class InvalidAccountForFlowType(val detail: String) : AccountingError {
        override val message: String = detail
    }

    data class UnsupportedFlowTypeForStandardEntry(val flowType: FlowType) : AccountingError {
        override val message: String =
            "Use the Reconciliation workflow to record reconciliation adjustments."
    }

    data class TransactionNotFound(val transactionId: String) : AccountingError {
        override val message: String = "Transaction not found: $transactionId"
    }

    data object ImmutableReconciliationAdjustment : AccountingError {
        override val message: String =
            "Reconciliation adjustments are audit records and cannot be silently rewritten."
    }

    data class InvalidReconciliationReason(val reason: ReconciliationReason) : AccountingError {
        override val message: String =
            "Known discrepancies (${reason.displayName}) must be entered or corrected through the transaction workflow, not posted as reconciliation adjustments."
    }

    data class StaleReconciliationBalance(
        val expectedBalanceMinorUnits: Long,
        val currentBalanceMinorUnits: Long
    ) : AccountingError {
        override val message: String =
            "This account balance changed while you were reconciling. Review the updated balance before confirming."
    }

    data class ReconciliationNotFound(val recordId: String) : AccountingError {
        override val message: String = "Reconciliation record not found: $recordId"
    }

    data object ReconciliationAlreadyReversed : AccountingError {
        override val message: String = "This reconciliation adjustment has already been reversed."
    }

    data object NoAdjustmentToReverse : AccountingError {
        override val message: String =
            "This reconciliation verified matching balances and has no adjustment to reverse."
    }

    data class LedgerImbalance(val transactionId: String) : AccountingError {
        override val message: String =
            "Ledger entries for transaction $transactionId are not balanced."
    }

    data class NumericOverflow(val detail: String) : AccountingError {
        override val message: String = detail
    }
}

sealed interface AccountingResult<out T> {
    data class Success<T>(val value: T) : AccountingResult<T>
    data class Failure(val error: AccountingError) : AccountingResult<Nothing>
}

data class TransactionDraft(
    val flowType: FlowType,
    val amountMinorUnits: Long,
    val sourceAccountId: String,
    val destinationAccountId: String? = null,
    val categoryId: String? = null,
    val occurredDateEpochDay: Long,
    val note: String = "",
    val origin: TransactionOrigin = TransactionOrigin.STANDARD,
    val linkedGroupId: String? = null,
    val recurringScheduleId: String? = null
)

data class DebtPaymentDraft(
    val principalMinorUnits: Long,
    val interestMinorUnits: Long = 0L,
    val paymentAccountId: String,
    val liabilityAccountId: String,
    val interestCategoryId: String? = null,
    val occurredDateEpochDay: Long,
    val note: String = "",
    val origin: TransactionOrigin = TransactionOrigin.STANDARD,
    val recurringScheduleId: String? = null
)

data class PlannedTransaction(
    val transaction: TransactionEntity,
    val ledgerEntries: List<LedgerEntryEntity>,
    val accountBalanceDeltas: Map<String, Long>
)

data class PlannedReconciliation(
    val record: ReconciliationRecordEntity,
    val adjustment: PlannedTransaction?
)

data class AccountPositionSummary(
    val liquidCash: Money,
    val totalAssets: Money,
    val totalLiabilities: Money,
    val netWorth: Money
)

data class AccountBalanceIntegrityReport(
    val accountId: String,
    val accountName: String,
    val cachedBalanceMinorUnits: Long,
    val reconstructedBalanceMinorUnits: Long,
    val discrepancyMinorUnits: Long,
    val isConsistent: Boolean
)
