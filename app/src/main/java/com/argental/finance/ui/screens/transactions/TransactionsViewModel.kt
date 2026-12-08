package com.argental.finance.ui.screens.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.CategorySeedData
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.di.DefaultDispatcher
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.LedgerPostingPlanner
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.LedgerDirection
import com.argental.finance.domain.model.TransactionOrigin
import com.argental.finance.ui.screens.quickadd.DebtAmountField
import com.argental.finance.ui.screens.quickadd.MinorUnitKeypadInput
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

data class LedgerTransactionItem(
    val id: String,
    val primaryTransaction: TransactionEntity,
    val interestTransaction: TransactionEntity? = null,
    val isCombinedDebtSplit: Boolean = false,
    val flowType: FlowType,
    val totalAmount: Money,
    val principalAmount: Money,
    val interestAmount: Money,
    val consumptionContribution: Money,
    val incomeContribution: Money,
    val occurredDateEpochDay: Long,
    val sortTimestampMillis: Long,
    val sourceAccount: AccountEntity?,
    val destinationAccount: AccountEntity?,
    val category: CategoryEntity?,
    val parentCategory: CategoryEntity?,
    val economicClassification: EconomicClassification?,
    val title: String,
    val subtitle: String,
    val note: String,
    val origin: TransactionOrigin,
    val linkedGroupId: String?,
    val reconciliationSignedDeltaMinorUnits: Long? = null
) {
    val isImmutableReconciliation: Boolean
        get() = origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
            flowType == FlowType.RECONCILIATION_ADJUSTMENT ||
            interestTransaction?.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
            interestTransaction?.flowType == FlowType.RECONCILIATION_ADJUSTMENT

    val categoryDisplayPath: String?
        get() = when {
            category == null -> null
            parentCategory != null && parentCategory.id != category.id ->
                "${parentCategory.name} • ${category.name}"
            else -> category.name
        }
}

data class DailyLedgerGroup(
    val epochDay: Long,
    val dailyIncome: Money,
    val dailyConsumption: Money,
    val items: List<LedgerTransactionItem>
)

data class LedgerFilterState(
    val searchQuery: String = "",
    val selectedAccountId: String? = null,
    val selectedFlowType: FlowType? = null,
    val selectedClassification: EconomicClassification? = null
) {
    val hasActiveFilters: Boolean
        get() = searchQuery.isNotBlank() ||
            selectedAccountId != null ||
            selectedFlowType != null ||
            selectedClassification != null
}

sealed interface LedgerDialogState {
    data object None : LedgerDialogState

    data class Detail(val itemId: String) : LedgerDialogState

    data class EditTransaction(
        val itemId: String,
        val transactionId: String,
        val linkedGroupId: String?,
        val isCombinedDebtSplit: Boolean,
        val flowType: FlowType,
        val primaryAmountInput: String,
        val interestAmountInput: String,
        val activeDebtField: DebtAmountField = DebtAmountField.PRINCIPAL,
        val sourceAccountId: String,
        val destinationAccountId: String?,
        val categoryId: String?,
        val interestCategoryId: String?,
        val occurredDateEpochDay: Long,
        val note: String,
        val errorMessage: String? = null,
        val isSubmitting: Boolean = false
    ) : LedgerDialogState

    data class ConfirmDuplicate(
        val item: LedgerTransactionItem,
        val targetDateEpochDay: Long
    ) : LedgerDialogState

    data class ConfirmDelete(
        val item: LedgerTransactionItem
    ) : LedgerDialogState
}

data class TransactionsUiState(
    val isLoading: Boolean = true,
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val todayEpochDay: Long = 0L,
    val filters: LedgerFilterState = LedgerFilterState(),
    val allAccounts: List<AccountEntity> = emptyList(),
    val activeExpenseGroups: List<CategoryGroup> = emptyList(),
    val activeIncomeGroups: List<CategoryGroup> = emptyList(),
    val dailyGroups: List<DailyLedgerGroup> = emptyList(),
    val totalItemCount: Int = 0,
    val dialogState: LedgerDialogState = LedgerDialogState.None,
    val feedbackMessage: String? = null
) {
    fun findItemById(itemId: String): LedgerTransactionItem? {
        for (group in dailyGroups) {
            group.items.firstOrNull { it.id == itemId }?.let { return it }
        }
        return null
    }
}

@HiltViewModel
class TransactionsViewModel @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val timeProvider: TimeProvider,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher
) : ViewModel() {

    private fun computeTodayEpochDay(): Long = Instant.ofEpochMilli(timeProvider.currentTimeMillis())
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .toEpochDay()

    private val _todayEpochDay = MutableStateFlow(computeTodayEpochDay())
    private val _filters = MutableStateFlow(LedgerFilterState())
    private val _dialogState = MutableStateFlow<LedgerDialogState>(LedgerDialogState.None)
    private val _feedbackMessage = MutableStateFlow<String?>(null)

    private val categoryStreams = combine(
        categoryRepository.observeAllCategories(),
        categoryRepository.observeCategoryGroups(FlowType.EXPENSE, includeArchived = false),
        categoryRepository.observeCategoryGroups(FlowType.INCOME, includeArchived = false)
    ) { allCategories, activeExpenseGroups, activeIncomeGroups ->
        Triple(allCategories, activeExpenseGroups, activeIncomeGroups)
    }

    private val baseLedgerStream = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeAllAccounts(),
        categoryStreams,
        transactionRepository.observeAllTransactions()
    ) { currency, allAccounts, categoriesTuple, allTransactions ->
        val (allCategories, activeExpenseGroups, activeIncomeGroups) = categoriesTuple
        val accountsById = allAccounts.associateBy { it.id }
        val categoriesById = allCategories.associateBy { it.id }

        val unifiedItems = buildUnifiedLedgerItems(
            transactions = allTransactions,
            accountsById = accountsById,
            categoriesById = categoriesById
        )
        val sortedAccounts = allAccounts.sortedWith(
            compareBy<AccountEntity> { it.isArchived }.thenBy { it.name }
        )

        BaseLedgerSnapshot(
            primaryCurrency = currency,
            sortedAccounts = sortedAccounts,
            activeExpenseGroups = activeExpenseGroups,
            activeIncomeGroups = activeIncomeGroups,
            unifiedItems = unifiedItems
        )
    }.flowOn(defaultDispatcher)

    private val filteredLedgerStream = combine(
        baseLedgerStream,
        _filters
    ) { base, filters ->
        val filteredItems = base.unifiedItems.filter { item ->
            matchesFilters(item, filters)
        }

        val dailyGroups = filteredItems
            .groupBy { it.occurredDateEpochDay }
            .entries
            .sortedByDescending { it.key }
            .map { (epochDay, dayItems) ->
                val sortedDayItems = dayItems.sortedByDescending { it.sortTimestampMillis }
                val dayIncome = sortedDayItems.fold(Money.ZERO) { acc, it ->
                    acc + it.incomeContribution
                }
                val dayConsumption = sortedDayItems.fold(Money.ZERO) { acc, it ->
                    acc + it.consumptionContribution
                }
                DailyLedgerGroup(
                    epochDay = epochDay,
                    dailyIncome = dayIncome,
                    dailyConsumption = dayConsumption,
                    items = sortedDayItems
                )
            }

        FilteredLedgerSnapshot(
            primaryCurrency = base.primaryCurrency,
            filters = filters,
            sortedAccounts = base.sortedAccounts,
            activeExpenseGroups = base.activeExpenseGroups,
            activeIncomeGroups = base.activeIncomeGroups,
            dailyGroups = dailyGroups,
            totalItemCount = base.unifiedItems.size
        )
    }.flowOn(defaultDispatcher)

    val uiState: StateFlow<TransactionsUiState> = combine(
        filteredLedgerStream,
        _todayEpochDay,
        _dialogState,
        _feedbackMessage
    ) { ledger, currentTodayEpochDay, dialog, feedback ->
        TransactionsUiState(
            isLoading = false,
            primaryCurrency = ledger.primaryCurrency,
            todayEpochDay = currentTodayEpochDay,
            filters = ledger.filters,
            allAccounts = ledger.sortedAccounts,
            activeExpenseGroups = ledger.activeExpenseGroups,
            activeIncomeGroups = ledger.activeIncomeGroups,
            dailyGroups = ledger.dailyGroups,
            totalItemCount = ledger.totalItemCount,
            dialogState = dialog,
            feedbackMessage = feedback
        )
    }.catch { throwable ->
        if (throwable is CancellationException) throw throwable
        emit(
            TransactionsUiState(
                isLoading = false,
                todayEpochDay = _todayEpochDay.value,
                filters = _filters.value,
                dialogState = LedgerDialogState.None,
                feedbackMessage = throwable.message ?: "Unable to load transactions."
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = TransactionsUiState(isLoading = true, todayEpochDay = _todayEpochDay.value)
    )

    fun refreshTodayIfNeeded() {
        val currentToday = computeTodayEpochDay()
        if (_todayEpochDay.value != currentToday) {
            _todayEpochDay.value = currentToday
        }
    }

    fun applyExternalAccountFilter(accountId: String?) {
        if (accountId == null) return
        _filters.value = LedgerFilterState(selectedAccountId = accountId)
        _dialogState.value = LedgerDialogState.None
    }

    fun updateSearchQuery(query: String) {
        _filters.value = _filters.value.copy(searchQuery = query)
    }

    fun selectAccountFilter(accountId: String?) {
        val next = if (_filters.value.selectedAccountId == accountId) null else accountId
        _filters.value = _filters.value.copy(selectedAccountId = next)
    }

    fun selectFlowFilter(flowType: FlowType?) {
        val nextFlow = if (_filters.value.selectedFlowType == flowType) null else flowType
        val nextClassification = if (nextFlow != null && nextFlow != FlowType.EXPENSE && nextFlow != FlowType.DEBT_PRINCIPAL_REPAYMENT) {
            null
        } else {
            _filters.value.selectedClassification
        }
        _filters.value = _filters.value.copy(
            selectedFlowType = nextFlow,
            selectedClassification = nextClassification
        )
    }

    fun selectClassificationFilter(classification: EconomicClassification?) {
        val next = if (_filters.value.selectedClassification == classification) null else classification
        _filters.value = _filters.value.copy(selectedClassification = next)
    }

    fun resetFilters() {
        _filters.value = LedgerFilterState()
    }

    fun openDetail(item: LedgerTransactionItem) {
        _dialogState.value = LedgerDialogState.Detail(itemId = item.id)
    }

    fun openEdit(item: LedgerTransactionItem) {
        if (item.isImmutableReconciliation || item.flowType == FlowType.RECONCILIATION_ADJUSTMENT) {
            _feedbackMessage.value =
                "Reconciliation adjustments are immutable audit records and cannot be edited. Reverse them from Reconciliation if needed."
            return
        }
        val currency = uiState.value.primaryCurrency
        val primaryTx = item.primaryTransaction
        val interestTx = item.interestTransaction

        _dialogState.value = LedgerDialogState.EditTransaction(
            itemId = item.id,
            transactionId = primaryTx.id,
            linkedGroupId = item.linkedGroupId,
            isCombinedDebtSplit = item.isCombinedDebtSplit,
            flowType = item.flowType,
            primaryAmountInput = MinorUnitKeypadInput.fromMoney(item.principalAmount, currency),
            interestAmountInput = if (item.isCombinedDebtSplit) {
                MinorUnitKeypadInput.fromMoney(item.interestAmount, currency)
            } else {
                ""
            },
            activeDebtField = DebtAmountField.PRINCIPAL,
            sourceAccountId = primaryTx.sourceAccountId,
            destinationAccountId = primaryTx.destinationAccountId,
            categoryId = if (item.isCombinedDebtSplit) null else primaryTx.categoryId,
            interestCategoryId = interestTx?.categoryId ?: CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
            occurredDateEpochDay = primaryTx.occurredDateEpochDay,
            note = primaryTx.note
        )
    }

    fun selectEditDebtField(field: DebtAmountField) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        _dialogState.value = current.copy(activeDebtField = field, errorMessage = null)
    }

    fun onEditKeypadDigit(digit: Char) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        val currency = uiState.value.primaryCurrency
        val editingInterest = current.isCombinedDebtSplit &&
            current.activeDebtField == DebtAmountField.INTEREST
        val raw = if (editingInterest) current.interestAmountInput else current.primaryAmountInput
        val result = MinorUnitKeypadInput.appendDigit(raw, digit, currency)
        if (result.wasRejected) {
            _dialogState.value = current.copy(errorMessage = result.rejectionMessage)
        } else {
            _dialogState.value = if (editingInterest) {
                current.copy(interestAmountInput = result.value, errorMessage = null)
            } else {
                current.copy(primaryAmountInput = result.value, errorMessage = null)
            }
        }
    }

    fun onEditKeypadDecimalPoint() {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        val currency = uiState.value.primaryCurrency
        val editingInterest = current.isCombinedDebtSplit &&
            current.activeDebtField == DebtAmountField.INTEREST
        val raw = if (editingInterest) current.interestAmountInput else current.primaryAmountInput
        val result = MinorUnitKeypadInput.appendDecimalPoint(raw, currency)
        if (result.wasRejected) {
            _dialogState.value = current.copy(errorMessage = result.rejectionMessage)
        } else {
            _dialogState.value = if (editingInterest) {
                current.copy(interestAmountInput = result.value, errorMessage = null)
            } else {
                current.copy(primaryAmountInput = result.value, errorMessage = null)
            }
        }
    }

    fun onEditKeypadBackspace() {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        val editingInterest = current.isCombinedDebtSplit &&
            current.activeDebtField == DebtAmountField.INTEREST
        _dialogState.value = if (editingInterest) {
            current.copy(
                interestAmountInput = MinorUnitKeypadInput.backspace(current.interestAmountInput),
                errorMessage = null
            )
        } else {
            current.copy(
                primaryAmountInput = MinorUnitKeypadInput.backspace(current.primaryAmountInput),
                errorMessage = null
            )
        }
    }

    fun onEditKeypadClear() {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        val editingInterest = current.isCombinedDebtSplit &&
            current.activeDebtField == DebtAmountField.INTEREST
        _dialogState.value = if (editingInterest) {
            current.copy(interestAmountInput = "", errorMessage = null)
        } else {
            current.copy(primaryAmountInput = "", errorMessage = null)
        }
    }

    fun updateEditSourceAccount(accountId: String) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        val nextDest = if (current.flowType == FlowType.INTERNAL_TRANSFER && current.destinationAccountId == accountId) {
            null
        } else {
            current.destinationAccountId
        }
        _dialogState.value = current.copy(
            sourceAccountId = accountId,
            destinationAccountId = nextDest,
            errorMessage = null
        )
    }

    fun updateEditDestinationAccount(accountId: String) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        _dialogState.value = current.copy(destinationAccountId = accountId, errorMessage = null)
    }

    fun updateEditCategory(categoryId: String) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        _dialogState.value = current.copy(categoryId = categoryId, errorMessage = null)
    }

    fun updateEditDateEpochDay(epochDay: Long) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        val maxEpochDay = computeTodayEpochDay()
        if (_todayEpochDay.value != maxEpochDay) {
            _todayEpochDay.value = maxEpochDay
        }
        if (epochDay > maxEpochDay) {
            _dialogState.value = current.copy(errorMessage = AccountingError.FutureDateNotAllowed.message)
            return
        }
        _dialogState.value = current.copy(occurredDateEpochDay = epochDay, errorMessage = null)
    }

    fun updateEditNote(note: String) {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        _dialogState.value = current.copy(note = note, errorMessage = null)
    }

    fun submitEdit() {
        val current = _dialogState.value as? LedgerDialogState.EditTransaction ?: return
        if (current.isSubmitting) return

        val currency = uiState.value.primaryCurrency
        if (current.isCombinedDebtSplit && current.linkedGroupId != null) {
            submitDebtSplitEdit(current, currency)
        } else {
            submitSingleTransactionEdit(current, currency)
        }
    }

    private fun submitDebtSplitEdit(
        current: LedgerDialogState.EditTransaction,
        currency: SupportedCurrency
    ) {
        val principal = if (current.primaryAmountInput.isEmpty()) {
            Money.ZERO
        } else {
            MinorUnitKeypadInput.parseToMoneyOrNull(current.primaryAmountInput, currency)
                ?: run {
                    _dialogState.value = current.copy(errorMessage = "Invalid principal amount for ${currency.code}.")
                    return
                }
        }
        val interest = if (current.interestAmountInput.isEmpty()) {
            Money.ZERO
        } else {
            MinorUnitKeypadInput.parseToMoneyOrNull(current.interestAmountInput, currency)
                ?: run {
                    _dialogState.value = current.copy(errorMessage = "Invalid interest amount for ${currency.code}.")
                    return
                }
        }
        if (!principal.isPositive && !interest.isPositive) {
            _dialogState.value = current.copy(
                errorMessage = "Enter a principal or interest amount greater than zero."
            )
            return
        }
        val liabilityId = current.destinationAccountId ?: run {
            _dialogState.value = current.copy(errorMessage = "Select a liability account.")
            return
        }

        val linkedGroupId = current.linkedGroupId ?: return
        _dialogState.value = current.copy(isSubmitting = true, errorMessage = null)

        viewModelScope.launch {
            try {
                val result = transactionRepository.editDebtPaymentSplit(
                    linkedGroupId = linkedGroupId,
                    updatedDraft = DebtPaymentDraft(
                        principalMinorUnits = principal.minorUnits,
                        interestMinorUnits = interest.minorUnits,
                        paymentAccountId = current.sourceAccountId,
                        liabilityAccountId = liabilityId,
                        interestCategoryId = if (interest.isPositive) {
                            current.interestCategoryId ?: CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID
                        } else {
                            null
                        },
                        occurredDateEpochDay = current.occurredDateEpochDay,
                        note = current.note.trim()
                    )
                )
                handleEditResult(current, result)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = t.message ?: "Failed to update debt payment."
                )
            }
        }
    }

    private fun submitSingleTransactionEdit(
        current: LedgerDialogState.EditTransaction,
        currency: SupportedCurrency
    ) {
        if (current.flowType == FlowType.RECONCILIATION_ADJUSTMENT) {
            _dialogState.value = LedgerDialogState.None
            _feedbackMessage.value =
                "Reconciliation adjustments are immutable audit records and cannot be edited. Reverse them from Reconciliation if needed."
            return
        }

        val amount = MinorUnitKeypadInput.parseToMoneyOrNull(current.primaryAmountInput, currency)
        if (amount == null || !amount.isPositive) {
            _dialogState.value = current.copy(errorMessage = "Enter an amount greater than zero.")
            return
        }

        if ((current.flowType == FlowType.EXPENSE || current.flowType == FlowType.INCOME) &&
            current.categoryId == null
        ) {
            _dialogState.value = current.copy(errorMessage = "Select a category.")
            return
        }
        if ((current.flowType == FlowType.INTERNAL_TRANSFER || current.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT) &&
            current.destinationAccountId == null
        ) {
            _dialogState.value = current.copy(errorMessage = "Select a destination account.")
            return
        }

        _dialogState.value = current.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val result = transactionRepository.editTransaction(
                    transactionId = current.transactionId,
                    updatedDraft = TransactionDraft(
                        flowType = current.flowType,
                        amountMinorUnits = amount.minorUnits,
                        sourceAccountId = current.sourceAccountId,
                        destinationAccountId = current.destinationAccountId,
                        categoryId = current.categoryId,
                        occurredDateEpochDay = current.occurredDateEpochDay,
                        note = current.note.trim()
                    )
                )
                handleEditResult(current, result)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = t.message ?: "Failed to update transaction."
                )
            }
        }
    }

    private fun handleEditResult(
        current: LedgerDialogState.EditTransaction,
        result: AccountingResult<*>
    ) {
        when (result) {
            is AccountingResult.Success -> {
                _dialogState.value = LedgerDialogState.None
                _feedbackMessage.value = "Transaction updated."
            }
            is AccountingResult.Failure -> {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = result.error.message
                )
            }
        }
    }

    fun requestDuplicate(item: LedgerTransactionItem) {
        if (item.isImmutableReconciliation || item.flowType == FlowType.RECONCILIATION_ADJUSTMENT) {
            _feedbackMessage.value = "Reconciliation adjustments cannot be duplicated."
            return
        }
        val currentToday = computeTodayEpochDay()
        if (_todayEpochDay.value != currentToday) {
            _todayEpochDay.value = currentToday
        }
        _dialogState.value = LedgerDialogState.ConfirmDuplicate(
            item = item,
            targetDateEpochDay = currentToday
        )
    }

    fun updateDuplicateDate(epochDay: Long) {
        val current = _dialogState.value as? LedgerDialogState.ConfirmDuplicate ?: return
        val maxEpochDay = computeTodayEpochDay()
        if (_todayEpochDay.value != maxEpochDay) {
            _todayEpochDay.value = maxEpochDay
        }
        if (epochDay > maxEpochDay) {
            _feedbackMessage.value = AccountingError.FutureDateNotAllowed.message
            return
        }
        _dialogState.value = current.copy(targetDateEpochDay = epochDay)
    }

    fun confirmDuplicate() {
        val current = _dialogState.value as? LedgerDialogState.ConfirmDuplicate ?: return
        val item = current.item
        viewModelScope.launch {
            try {
                val result = if (item.isCombinedDebtSplit && item.linkedGroupId != null) {
                    transactionRepository.duplicateDebtPaymentSplit(
                        linkedGroupId = item.linkedGroupId,
                        targetDateEpochDay = current.targetDateEpochDay
                    )
                } else {
                    transactionRepository.duplicateTransaction(
                        sourceTransactionId = item.primaryTransaction.id,
                        targetDateEpochDay = current.targetDateEpochDay
                    )
                }
                _dialogState.value = LedgerDialogState.None
                when (result) {
                    is AccountingResult.Success -> {
                        _feedbackMessage.value = "Transaction duplicated."
                    }
                    is AccountingResult.Failure -> {
                        _feedbackMessage.value = result.error.message
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = LedgerDialogState.None
                _feedbackMessage.value = t.message ?: "Failed to duplicate transaction."
            }
        }
    }

    fun requestDelete(item: LedgerTransactionItem) {
        if (item.isImmutableReconciliation || item.flowType == FlowType.RECONCILIATION_ADJUSTMENT) {
            _feedbackMessage.value =
                "Reconciliation adjustments are immutable audit records and cannot be deleted. Reverse them from Reconciliation if needed."
            return
        }
        _dialogState.value = LedgerDialogState.ConfirmDelete(item = item)
    }

    fun confirmDelete() {
        val current = _dialogState.value as? LedgerDialogState.ConfirmDelete ?: return
        viewModelScope.launch {
            try {
                val result = transactionRepository.deleteTransaction(current.item.primaryTransaction.id)
                _dialogState.value = LedgerDialogState.None
                when (result) {
                    is AccountingResult.Success -> {
                        _feedbackMessage.value = if (current.item.isCombinedDebtSplit) {
                            "Combined debt payment deleted and balances restored."
                        } else {
                            "Transaction deleted and balances restored."
                        }
                    }
                    is AccountingResult.Failure -> {
                        _feedbackMessage.value = result.error.message
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = LedgerDialogState.None
                _feedbackMessage.value = t.message ?: "Failed to delete transaction."
            }
        }
    }

    fun dismissDialog() {
        _dialogState.value = LedgerDialogState.None
    }

    fun dismissFeedback() {
        _feedbackMessage.value = null
    }

    private fun buildUnifiedLedgerItems(
        transactions: List<TransactionEntity>,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): List<LedgerTransactionItem> {
        val groupedByLink = transactions
            .filter { it.linkedGroupId != null }
            .groupBy { it.linkedGroupId!! }
        val consumedIds = mutableSetOf<String>()
        val items = mutableListOf<LedgerTransactionItem>()

        for ((groupId, groupTxs) in groupedByLink) {
            val principalTx = groupTxs.firstOrNull { it.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT }
            val interestTx = groupTxs.firstOrNull { it.flowType == FlowType.EXPENSE }
            if (principalTx != null && interestTx != null && groupTxs.size == 2) {
                consumedIds.add(principalTx.id)
                consumedIds.add(interestTx.id)

                val sourceAcc = accountsById[principalTx.sourceAccountId]
                val destAcc = principalTx.destinationAccountId?.let { accountsById[it] }
                val interestCat = interestTx.categoryId?.let { categoriesById[it] }
                val interestParent = interestCat?.parentCategoryId?.let { categoriesById[it] }

                val principalMoney = Money(principalTx.amountMinorUnits)
                val interestMoney = Money(interestTx.amountMinorUnits)
                val totalMoney = principalMoney + interestMoney

                val title = principalTx.note.ifBlank {
                    "Debt Payment → ${destAcc?.name ?: "Liability"}"
                }
                val subtitle = buildString {
                    append(sourceAcc?.name ?: "Unknown Account")
                    append(" → ")
                    append(destAcc?.name ?: "Unknown Liability")
                    append(" • Principal + Interest")
                }

                items.add(
                    LedgerTransactionItem(
                        id = "split:$groupId",
                        primaryTransaction = principalTx,
                        interestTransaction = interestTx,
                        isCombinedDebtSplit = true,
                        flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                        totalAmount = totalMoney,
                        principalAmount = principalMoney,
                        interestAmount = interestMoney,
                        consumptionContribution = interestMoney,
                        incomeContribution = Money.ZERO,
                        occurredDateEpochDay = principalTx.occurredDateEpochDay,
                        sortTimestampMillis = maxOf(
                            principalTx.createdAtEpochMillis,
                            interestTx.createdAtEpochMillis
                        ),
                        sourceAccount = sourceAcc,
                        destinationAccount = destAcc,
                        category = interestCat,
                        parentCategory = interestParent,
                        economicClassification = interestCat?.economicClassification,
                        title = title,
                        subtitle = subtitle,
                        note = principalTx.note,
                        origin = principalTx.origin,
                        linkedGroupId = groupId
                    )
                )
            }
        }

        for (tx in transactions) {
            if (tx.id in consumedIds) continue
            items.add(buildSingleItem(tx, accountsById, categoriesById))
        }

        return items
    }

    private fun buildSingleItem(
        tx: TransactionEntity,
        accountsById: Map<String, AccountEntity>,
        categoriesById: Map<String, CategoryEntity>
    ): LedgerTransactionItem {
        val sourceAcc = accountsById[tx.sourceAccountId]
        val destAcc = tx.destinationAccountId?.let { accountsById[it] }
        val category = tx.categoryId?.let { categoriesById[it] }
        val parentCat = category?.parentCategoryId?.let { categoriesById[it] }
        val amount = Money(tx.amountMinorUnits)

        val isReconciliation = tx.origin == TransactionOrigin.RECONCILIATION_ADJUSTMENT ||
            tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT

        val reconciliationSignedDeltaMinorUnits = if (tx.flowType == FlowType.RECONCILIATION_ADJUSTMENT) {
            when (tx.reconciliationAccountDirection) {
                LedgerDirection.DEBIT -> if (sourceAcc?.type?.isLiability == true) {
                    -tx.amountMinorUnits
                } else {
                    tx.amountMinorUnits
                }
                LedgerDirection.CREDIT -> if (sourceAcc?.type?.isLiability == true) {
                    tx.amountMinorUnits
                } else {
                    -tx.amountMinorUnits
                }
                null -> null
            }
        } else {
            null
        }

        val categoryLabel = when {
            category != null && parentCat != null && parentCat.id != category.id ->
                "${parentCat.name} • ${category.name}"
            category != null -> category.name
            else -> null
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
            FlowType.RECONCILIATION_ADJUSTMENT -> buildString {
                append(sourceAcc?.name ?: "Unknown Account")
                when {
                    reconciliationSignedDeltaMinorUnits == null -> append(" • Reconciliation adjustment")
                    reconciliationSignedDeltaMinorUnits >= 0L -> append(" • Balance adjusted up")
                    else -> append(" • Balance adjusted down")
                }
            }
        }

        return LedgerTransactionItem(
            id = tx.id,
            primaryTransaction = tx,
            interestTransaction = null,
            isCombinedDebtSplit = false,
            flowType = tx.flowType,
            totalAmount = amount,
            principalAmount = amount,
            interestAmount = Money.ZERO,
            consumptionContribution = if (!isReconciliation && tx.flowType == FlowType.EXPENSE) amount else Money.ZERO,
            incomeContribution = if (!isReconciliation && tx.flowType == FlowType.INCOME) amount else Money.ZERO,
            occurredDateEpochDay = tx.occurredDateEpochDay,
            sortTimestampMillis = tx.createdAtEpochMillis,
            sourceAccount = sourceAcc,
            destinationAccount = destAcc,
            category = category,
            parentCategory = parentCat,
            economicClassification = if (!isReconciliation && tx.flowType == FlowType.EXPENSE) {
                category?.economicClassification
            } else {
                null
            },
            title = title,
            subtitle = subtitle,
            note = tx.note,
            origin = tx.origin,
            linkedGroupId = tx.linkedGroupId,
            reconciliationSignedDeltaMinorUnits = reconciliationSignedDeltaMinorUnits
        )
    }

    private fun matchesFilters(
        item: LedgerTransactionItem,
        filters: LedgerFilterState
    ): Boolean {
        if (filters.selectedAccountId != null) {
            val matchesSource = item.primaryTransaction.sourceAccountId == filters.selectedAccountId
            val matchesDest = item.primaryTransaction.destinationAccountId == filters.selectedAccountId
            if (!matchesSource && !matchesDest) return false
        }

        if (filters.selectedFlowType != null && item.flowType != filters.selectedFlowType) {
            return false
        }

        if (filters.selectedClassification != null &&
            item.economicClassification != filters.selectedClassification
        ) {
            return false
        }

        val query = filters.searchQuery.trim()
        if (query.isNotEmpty()) {
            val haystack = listOfNotNull(
                item.title,
                item.subtitle,
                item.note,
                item.interestTransaction?.note,
                item.sourceAccount?.name,
                item.destinationAccount?.name,
                item.category?.name,
                item.parentCategory?.name,
                flowLabel(item.flowType)
            )
            if (haystack.none { it.contains(query, ignoreCase = true) }) {
                return false
            }
        }

        return true
    }

    private fun flowLabel(flowType: FlowType): String {
        return when (flowType) {
            FlowType.EXPENSE -> "Expense"
            FlowType.INCOME -> "Income"
            FlowType.INTERNAL_TRANSFER -> "Transfer"
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Debt Payment"
            FlowType.RECONCILIATION_ADJUSTMENT -> "Reconciliation"
        }
    }

    private data class BaseLedgerSnapshot(
        val primaryCurrency: SupportedCurrency,
        val sortedAccounts: List<AccountEntity>,
        val activeExpenseGroups: List<CategoryGroup>,
        val activeIncomeGroups: List<CategoryGroup>,
        val unifiedItems: List<LedgerTransactionItem>
    )

    private data class FilteredLedgerSnapshot(
        val primaryCurrency: SupportedCurrency,
        val filters: LedgerFilterState,
        val sortedAccounts: List<AccountEntity>,
        val activeExpenseGroups: List<CategoryGroup>,
        val activeIncomeGroups: List<CategoryGroup>,
        val dailyGroups: List<DailyLedgerGroup>,
        val totalItemCount: Int
    )
}
