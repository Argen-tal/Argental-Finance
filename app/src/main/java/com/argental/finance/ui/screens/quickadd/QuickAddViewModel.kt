package com.argental.finance.ui.screens.quickadd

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
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.accounting.DebtPaymentDraft
import com.argental.finance.domain.accounting.TransactionDraft
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

enum class DebtAmountField {
    PRINCIPAL,
    INTEREST
}

data class QuickAddCategoryOption(
    val category: CategoryEntity,
    val parentName: String?
) {
    val displayPath: String
        get() = if (parentName != null && parentName != category.name) {
            "$parentName • ${category.name}"
        } else {
            category.name
        }
}

data class QuickAddUiState(
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val selectedFlowType: FlowType = FlowType.EXPENSE,
    val primaryAmountInput: String = "",
    val interestAmountInput: String = "",
    val activeDebtField: DebtAmountField = DebtAmountField.PRINCIPAL,
    val todayEpochDay: Long = 0L,
    val occurredDateEpochDay: Long = 0L,
    val note: String = "",
    val eligibleSourceAccounts: List<AccountEntity> = emptyList(),
    val eligibleDestinationAccounts: List<AccountEntity> = emptyList(),
    val selectedSourceAccountId: String? = null,
    val selectedDestinationAccountId: String? = null,
    val recentCategories: List<QuickAddCategoryOption> = emptyList(),
    val categoryGroups: List<CategoryGroup> = emptyList(),
    val selectedCategoryId: String? = null,
    val interestCategoryAvailable: Boolean = true,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val submittedSuccessfully: Boolean = false
) {
    val primaryAmountDisplay: String
        get() = MinorUnitKeypadInput.formatDisplay(primaryAmountInput, primaryCurrency)

    val interestAmountDisplay: String
        get() = MinorUnitKeypadInput.formatDisplay(interestAmountInput, primaryCurrency)

    val selectedSourceAccount: AccountEntity?
        get() = eligibleSourceAccounts.firstOrNull { it.id == selectedSourceAccountId }

    val selectedDestinationAccount: AccountEntity?
        get() = eligibleDestinationAccounts.firstOrNull { it.id == selectedDestinationAccountId }

    val selectedCategoryOption: QuickAddCategoryOption?
        get() {
            val id = selectedCategoryId ?: return null
            recentCategories.firstOrNull { it.category.id == id }?.let { return it }
            for (group in categoryGroups) {
                if (group.parent.id == id) {
                    return QuickAddCategoryOption(group.parent, null)
                }
                group.subcategories.firstOrNull { it.id == id }?.let { sub ->
                    return QuickAddCategoryOption(sub, group.parent.name)
                }
            }
            return null
        }
}

private data class FormInputs(
    val selectedFlowType: FlowType,
    val primaryAmountInput: String,
    val interestAmountInput: String,
    val activeDebtField: DebtAmountField,
    val todayEpochDay: Long,
    val occurredDateEpochDay: Long,
    val note: String,
    val sourceAccountId: String?,
    val destinationAccountId: String?,
    val categoryId: String?,
    val isSubmitting: Boolean,
    val errorMessage: String?,
    val submittedSuccessfully: Boolean
)

@HiltViewModel
class QuickAddViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
    private val timeProvider: TimeProvider
) : ViewModel() {

    private fun computeTodayEpochDay(): Long = Instant.ofEpochMilli(timeProvider.currentTimeMillis())
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .toEpochDay()

    private val _todayEpochDay = MutableStateFlow(computeTodayEpochDay())
    private val _selectedFlowType = MutableStateFlow(FlowType.EXPENSE)
    private val _primaryAmountInput = MutableStateFlow("")
    private val _interestAmountInput = MutableStateFlow("")
    private val _activeDebtField = MutableStateFlow(DebtAmountField.PRINCIPAL)
    private val _occurredDateEpochDay = MutableStateFlow(_todayEpochDay.value)
    private val _note = MutableStateFlow("")
    private val _selectedSourceAccountId = MutableStateFlow<String?>(null)
    private val _selectedDestinationAccountId = MutableStateFlow<String?>(null)
    private val _selectedCategoryId = MutableStateFlow<String?>(null)
    private val _isSubmitting = MutableStateFlow(false)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _submittedSuccessfully = MutableStateFlow(false)

    private var userPickedSourceManually = false
    private var userPickedDestinationManually = false
    private var userPickedCategoryManually = false
    private var hasExplicitDateSelection = false
    private var lastAppliedPrefillSignature: String? = null

    private val formInputsFlow = combine(
        combine(
            _selectedFlowType,
            _primaryAmountInput,
            _interestAmountInput,
            _activeDebtField
        ) { flow, primaryAmount, interestAmount, debtField ->
            Quad(flow, primaryAmount, interestAmount, debtField)
        },
        combine(
            _todayEpochDay,
            _occurredDateEpochDay,
            _note,
            _selectedSourceAccountId
        ) { currentToday, epochDay, note, srcId ->
            Quad(currentToday, epochDay, note, srcId)
        },
        combine(
            _selectedDestinationAccountId,
            _selectedCategoryId,
            _isSubmitting,
            _errorMessage,
            _submittedSuccessfully
        ) { destId, catId, submitting, err, done ->
            Penta(destId, catId, submitting, err, done)
        }
    ) { a, b, c ->
        FormInputs(
            selectedFlowType = a.first,
            primaryAmountInput = a.second,
            interestAmountInput = a.third,
            activeDebtField = a.fourth,
            todayEpochDay = b.first,
            occurredDateEpochDay = b.second,
            note = b.third,
            sourceAccountId = b.fourth,
            destinationAccountId = c.first,
            categoryId = c.second,
            isSubmitting = c.third,
            errorMessage = c.fourth,
            submittedSuccessfully = c.fifth
        )
    }

    private val categoriesBundleFlow = combine(
        categoryRepository.observeCategoryGroups(FlowType.EXPENSE, includeArchived = false),
        categoryRepository.observeCategoryGroups(FlowType.INCOME, includeArchived = false)
    ) { expenseGroups, incomeGroups ->
        expenseGroups to incomeGroups
    }

    val uiState: StateFlow<QuickAddUiState> = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeActiveAccounts(),
        categoriesBundleFlow,
        transactionRepository.observeAllTransactions(),
        formInputsFlow
    ) { currency, activeAccounts, categoryBundle, allTransactions, form ->
        val (expenseGroups, incomeGroups) = categoryBundle
        val sortedTransactions = allTransactions.sortedWith(
            compareByDescending<TransactionEntity> { it.occurredDateEpochDay }
                .thenByDescending { it.createdAtEpochMillis }
        )

        val eligibleSources = eligibleSourceAccountsFor(form.selectedFlowType, activeAccounts)
        val resolvedSourceId = resolveSourceAccountId(
            flowType = form.selectedFlowType,
            explicitId = form.sourceAccountId,
            eligibleSources = eligibleSources,
            recentTransactions = sortedTransactions
        )

        val eligibleDestinations = eligibleDestinationAccountsFor(
            flowType = form.selectedFlowType,
            activeAccounts = activeAccounts,
            selectedSourceAccountId = resolvedSourceId
        )
        val resolvedDestinationId = resolveDestinationAccountId(
            flowType = form.selectedFlowType,
            explicitId = form.destinationAccountId,
            eligibleDestinations = eligibleDestinations,
            recentTransactions = sortedTransactions
        )

        val activeGroups = when (form.selectedFlowType) {
            FlowType.EXPENSE -> expenseGroups
            FlowType.INCOME -> incomeGroups
            FlowType.INTERNAL_TRANSFER,
            FlowType.DEBT_PRINCIPAL_REPAYMENT,
            FlowType.RECONCILIATION_ADJUSTMENT -> emptyList()
        }
        val recentCategories = buildRecentCategoryOptions(
            flowType = form.selectedFlowType,
            groups = activeGroups,
            recentTransactions = sortedTransactions
        )
        val resolvedCategoryId = resolveCategoryId(
            flowType = form.selectedFlowType,
            explicitId = form.categoryId,
            recentCategories = recentCategories,
            groups = activeGroups
        )

        val interestCatExists = expenseGroups.any { group ->
            group.subcategories.any {
                it.id == CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID && !it.isArchived
            }
        }

        QuickAddUiState(
            primaryCurrency = currency,
            selectedFlowType = form.selectedFlowType,
            primaryAmountInput = form.primaryAmountInput,
            interestAmountInput = form.interestAmountInput,
            activeDebtField = form.activeDebtField,
            todayEpochDay = form.todayEpochDay,
            occurredDateEpochDay = form.occurredDateEpochDay,
            note = form.note,
            eligibleSourceAccounts = eligibleSources,
            eligibleDestinationAccounts = eligibleDestinations,
            selectedSourceAccountId = resolvedSourceId,
            selectedDestinationAccountId = resolvedDestinationId,
            recentCategories = recentCategories,
            categoryGroups = activeGroups,
            selectedCategoryId = resolvedCategoryId,
            interestCategoryAvailable = interestCatExists,
            isSubmitting = form.isSubmitting,
            errorMessage = form.errorMessage,
            submittedSuccessfully = form.submittedSuccessfully
        )
    }.catch { throwable ->
        emit(
            QuickAddUiState(
                selectedFlowType = _selectedFlowType.value,
                primaryAmountInput = _primaryAmountInput.value,
                interestAmountInput = _interestAmountInput.value,
                activeDebtField = _activeDebtField.value,
                todayEpochDay = _todayEpochDay.value,
                occurredDateEpochDay = _occurredDateEpochDay.value,
                note = _note.value,
                selectedSourceAccountId = _selectedSourceAccountId.value,
                selectedDestinationAccountId = _selectedDestinationAccountId.value,
                selectedCategoryId = _selectedCategoryId.value,
                isSubmitting = false,
                errorMessage = throwable.message ?: "Unable to load transaction form.",
                submittedSuccessfully = _submittedSuccessfully.value
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QuickAddUiState(
            todayEpochDay = _todayEpochDay.value,
            occurredDateEpochDay = _todayEpochDay.value
        )
    )

    init {
        viewModelScope.launch {
            try {
                categoryRepository.ensureDefaultCategoriesSeeded()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _errorMessage.value = t.message ?: "Unable to initialize categories."
            }
        }
    }

    fun applyPrefill(
        flowType: FlowType?,
        sourceAccountId: String?,
        destinationAccountId: String?,
        amountMinorUnits: Long?,
        occurredDateEpochDay: Long? = null
    ) {
        if (flowType == null &&
            sourceAccountId == null &&
            destinationAccountId == null &&
            amountMinorUnits == null &&
            occurredDateEpochDay == null
        ) {
            return
        }
        val signature =
            "${flowType?.name}|$sourceAccountId|$destinationAccountId|$amountMinorUnits|$occurredDateEpochDay"
        if (lastAppliedPrefillSignature == signature) return
        lastAppliedPrefillSignature = signature

        val targetFlow = flowType?.takeIf { it != FlowType.RECONCILIATION_ADJUSTMENT }
        if (targetFlow != null && _selectedFlowType.value != targetFlow) {
            selectFlowType(targetFlow)
        }
        if (!sourceAccountId.isNullOrBlank()) {
            userPickedSourceManually = true
            _selectedSourceAccountId.value = sourceAccountId
        }
        if (!destinationAccountId.isNullOrBlank()) {
            userPickedDestinationManually = true
            _selectedDestinationAccountId.value = destinationAccountId
        }
        if (amountMinorUnits != null && amountMinorUnits > 0L) {
            val currency = uiState.value.primaryCurrency
            _activeDebtField.value = DebtAmountField.PRINCIPAL
            _primaryAmountInput.value = MinorUnitKeypadInput.fromMoney(
                money = Money(amountMinorUnits),
                currency = currency
            )
        }
        _errorMessage.value = null
        if (occurredDateEpochDay != null && occurredDateEpochDay >= 0L) {
            setDateEpochDay(occurredDateEpochDay)
        }
    }

    fun refreshTodayIfNeeded() {
        val currentToday = computeTodayEpochDay()
        val previousToday = _todayEpochDay.value
        if (currentToday != previousToday) {
            _todayEpochDay.value = currentToday
            if (!hasExplicitDateSelection && _occurredDateEpochDay.value == previousToday) {
                _occurredDateEpochDay.value = currentToday
            } else if (_occurredDateEpochDay.value > currentToday) {
                _occurredDateEpochDay.value = currentToday
            }
        }
    }

    fun selectFlowType(flowType: FlowType) {
        if (flowType == FlowType.RECONCILIATION_ADJUSTMENT) return
        if (_selectedFlowType.value == flowType) return
        _selectedFlowType.value = flowType
        _errorMessage.value = null
        userPickedSourceManually = false
        userPickedDestinationManually = false
        userPickedCategoryManually = false
        _selectedSourceAccountId.value = null
        _selectedDestinationAccountId.value = null
        _selectedCategoryId.value = null
        if (flowType != FlowType.DEBT_PRINCIPAL_REPAYMENT) {
            _interestAmountInput.value = ""
            _activeDebtField.value = DebtAmountField.PRINCIPAL
        }
    }

    fun selectDebtAmountField(field: DebtAmountField) {
        _activeDebtField.value = field
        _errorMessage.value = null
    }

    fun onKeypadDigit(digit: Char) {
        val currency = uiState.value.primaryCurrency
        val editingInterest = isEditingInterest()
        val current = if (editingInterest) _interestAmountInput.value else _primaryAmountInput.value
        val result = MinorUnitKeypadInput.appendDigit(current, digit, currency)
        if (result.wasRejected) {
            _errorMessage.value = result.rejectionMessage
        } else {
            _errorMessage.value = null
            if (editingInterest) {
                _interestAmountInput.value = result.value
            } else {
                _primaryAmountInput.value = result.value
            }
        }
    }

    fun onKeypadDecimalPoint() {
        val currency = uiState.value.primaryCurrency
        val editingInterest = isEditingInterest()
        val current = if (editingInterest) _interestAmountInput.value else _primaryAmountInput.value
        val result = MinorUnitKeypadInput.appendDecimalPoint(current, currency)
        if (result.wasRejected) {
            _errorMessage.value = result.rejectionMessage
        } else {
            _errorMessage.value = null
            if (editingInterest) {
                _interestAmountInput.value = result.value
            } else {
                _primaryAmountInput.value = result.value
            }
        }
    }

    fun onKeypadBackspace() {
        _errorMessage.value = null
        if (isEditingInterest()) {
            _interestAmountInput.value = MinorUnitKeypadInput.backspace(_interestAmountInput.value)
        } else {
            _primaryAmountInput.value = MinorUnitKeypadInput.backspace(_primaryAmountInput.value)
        }
    }

    fun onKeypadClear() {
        _errorMessage.value = null
        if (isEditingInterest()) {
            _interestAmountInput.value = MinorUnitKeypadInput.clear()
        } else {
            _primaryAmountInput.value = MinorUnitKeypadInput.clear()
        }
    }

    fun selectSourceAccount(account: AccountEntity) {
        if (account.isArchived) {
            _errorMessage.value = "Cannot use archived account: ${account.name}."
            return
        }
        val flow = _selectedFlowType.value
        if (!isEligibleSourceAccount(flow, account)) {
            _errorMessage.value = invalidSourceAccountMessage(flow, account)
            return
        }
        userPickedSourceManually = true
        _selectedSourceAccountId.value = account.id
        if (flow == FlowType.INTERNAL_TRANSFER && _selectedDestinationAccountId.value == account.id) {
            userPickedDestinationManually = false
            _selectedDestinationAccountId.value = null
        }
        _errorMessage.value = null
    }

    fun selectDestinationAccount(account: AccountEntity) {
        if (account.isArchived) {
            _errorMessage.value = "Cannot use archived account: ${account.name}."
            return
        }
        val flow = _selectedFlowType.value
        when (flow) {
            FlowType.INTERNAL_TRANSFER -> {
                if (!account.type.isLiquidCash) {
                    _errorMessage.value =
                        "Transfer destination must be a Cash, Bank, or Mobile Money account."
                    return
                }
                if (account.id == uiState.value.selectedSourceAccountId) {
                    _errorMessage.value = "Source and destination accounts must be different."
                    return
                }
            }

            FlowType.DEBT_PRINCIPAL_REPAYMENT -> {
                if (!account.type.isLiability) {
                    _errorMessage.value =
                        "Debt payment destination must be a Credit or Debt/Liability account."
                    return
                }
            }

            FlowType.EXPENSE,
            FlowType.INCOME,
            FlowType.RECONCILIATION_ADJUSTMENT -> {
                _errorMessage.value = "Destination account is not applicable for this flow type."
                return
            }
        }
        userPickedDestinationManually = true
        _selectedDestinationAccountId.value = account.id
        _errorMessage.value = null
    }

    fun selectCategory(category: CategoryEntity) {
        if (category.isArchived) {
            _errorMessage.value = "Cannot use archived category: ${category.name}."
            return
        }
        val flow = _selectedFlowType.value
        if (flow != FlowType.EXPENSE && flow != FlowType.INCOME) {
            _errorMessage.value = "Categories only apply to Expense and Income transactions."
            return
        }
        if (category.flowType != flow) {
            _errorMessage.value = "Category \"${category.name}\" does not match $flow."
            return
        }
        userPickedCategoryManually = true
        _selectedCategoryId.value = category.id
        _errorMessage.value = null
    }

    fun setDateEpochDay(epochDay: Long) {
        val maxEpochDay = computeTodayEpochDay()
        if (_todayEpochDay.value != maxEpochDay) {
            _todayEpochDay.value = maxEpochDay
        }
        if (epochDay > maxEpochDay) {
            _errorMessage.value = AccountingError.FutureDateNotAllowed.message
            return
        }
        hasExplicitDateSelection = true
        _occurredDateEpochDay.value = epochDay
        _errorMessage.value = null
    }

    fun updateNote(note: String) {
        _note.value = note
        _errorMessage.value = null
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    fun consumeSubmissionSuccess() {
        _submittedSuccessfully.value = false
    }

    fun submit() {
        if (_isSubmitting.value || _submittedSuccessfully.value) return
        val snapshot = uiState.value
        if (snapshot.isSubmitting || snapshot.submittedSuccessfully) return
        val currency = snapshot.primaryCurrency
        when (snapshot.selectedFlowType) {
            FlowType.EXPENSE,
            FlowType.INCOME -> submitIncomeOrExpense(snapshot, currency)
            FlowType.INTERNAL_TRANSFER -> submitTransfer(snapshot, currency)
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> submitDebtPayment(snapshot, currency)
            FlowType.RECONCILIATION_ADJUSTMENT -> {
                _errorMessage.value =
                    AccountingError.UnsupportedFlowTypeForStandardEntry(snapshot.selectedFlowType).message
            }
        }
    }

    private fun submitIncomeOrExpense(
        snapshot: QuickAddUiState,
        currency: SupportedCurrency
    ) {
        val amount = MinorUnitKeypadInput.parseToMoneyOrNull(snapshot.primaryAmountInput, currency)
        if (amount == null || !amount.isPositive) {
            _errorMessage.value = "Enter an amount greater than zero."
            return
        }
        val sourceAccount = snapshot.selectedSourceAccount
        if (sourceAccount == null) {
            _errorMessage.value = if (snapshot.selectedFlowType == FlowType.INCOME) {
                "Select an asset account to receive this income."
            } else {
                "Select a payment account for this expense."
            }
            return
        }
        val categoryOption = snapshot.selectedCategoryOption
        if (categoryOption == null) {
            _errorMessage.value = "Select a category."
            return
        }

        val draft = TransactionDraft(
            flowType = snapshot.selectedFlowType,
            amountMinorUnits = amount.minorUnits,
            sourceAccountId = sourceAccount.id,
            destinationAccountId = null,
            categoryId = categoryOption.category.id,
            occurredDateEpochDay = snapshot.occurredDateEpochDay,
            note = snapshot.note.trim()
        )
        executeSingleSubmission(draft)
    }

    private fun submitTransfer(
        snapshot: QuickAddUiState,
        currency: SupportedCurrency
    ) {
        val amount = MinorUnitKeypadInput.parseToMoneyOrNull(snapshot.primaryAmountInput, currency)
        if (amount == null || !amount.isPositive) {
            _errorMessage.value = "Enter an amount greater than zero."
            return
        }
        val source = snapshot.selectedSourceAccount
        val destination = snapshot.selectedDestinationAccount
        if (source == null || destination == null) {
            _errorMessage.value = "Select both source and destination asset accounts."
            return
        }
        if (source.id == destination.id) {
            _errorMessage.value = "Source and destination accounts must be different."
            return
        }

        val draft = TransactionDraft(
            flowType = FlowType.INTERNAL_TRANSFER,
            amountMinorUnits = amount.minorUnits,
            sourceAccountId = source.id,
            destinationAccountId = destination.id,
            categoryId = null,
            occurredDateEpochDay = snapshot.occurredDateEpochDay,
            note = snapshot.note.trim()
        )
        executeSingleSubmission(draft)
    }

    private fun submitDebtPayment(
        snapshot: QuickAddUiState,
        currency: SupportedCurrency
    ) {
        val principal = if (snapshot.primaryAmountInput.isEmpty()) {
            Money.ZERO
        } else {
            MinorUnitKeypadInput.parseToMoneyOrNull(snapshot.primaryAmountInput, currency)
                ?: run {
                    _errorMessage.value = "Invalid principal amount for ${currency.code}."
                    return
                }
        }
        val interest = if (snapshot.interestAmountInput.isEmpty()) {
            Money.ZERO
        } else {
            MinorUnitKeypadInput.parseToMoneyOrNull(snapshot.interestAmountInput, currency)
                ?: run {
                    _errorMessage.value = "Invalid interest amount for ${currency.code}."
                    return
                }
        }

        if (principal.isNegative || interest.isNegative) {
            _errorMessage.value = "Amounts cannot be negative."
            return
        }
        if (!principal.isPositive && !interest.isPositive) {
            _errorMessage.value = "Enter a principal or interest amount greater than zero."
            return
        }

        val paymentAccount = snapshot.selectedSourceAccount
        val liabilityAccount = snapshot.selectedDestinationAccount
        if (paymentAccount == null) {
            _errorMessage.value = "Select an asset account to pay from."
            return
        }
        if (liabilityAccount == null) {
            _errorMessage.value = "Select the Credit or Debt/Liability account being paid."
            return
        }
        if (interest.isPositive && !snapshot.interestCategoryAvailable) {
            _errorMessage.value = "Protected Loan / Credit Interest category is unavailable."
            return
        }

        if (!_isSubmitting.compareAndSet(expect = false, update = true)) return
        _errorMessage.value = null
        viewModelScope.launch {
            try {
                if (principal.isPositive) {
                    val result = transactionRepository.recordDebtPaymentWithInterest(
                        DebtPaymentDraft(
                            principalMinorUnits = principal.minorUnits,
                            interestMinorUnits = interest.minorUnits,
                            paymentAccountId = paymentAccount.id,
                            liabilityAccountId = liabilityAccount.id,
                            interestCategoryId = if (interest.isPositive) {
                                CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID
                            } else {
                                null
                            },
                            occurredDateEpochDay = snapshot.occurredDateEpochDay,
                            note = snapshot.note.trim()
                        )
                    )
                    handleSubmissionResult(result)
                } else {
                    // Interest-only payment: recorded strictly as an Expense under protected Loan / Credit Interest.
                    val effectiveNote = snapshot.note.trim().ifBlank {
                        "Interest payment — ${liabilityAccount.name}"
                    }
                    val result = transactionRepository.recordTransaction(
                        TransactionDraft(
                            flowType = FlowType.EXPENSE,
                            amountMinorUnits = interest.minorUnits,
                            sourceAccountId = paymentAccount.id,
                            destinationAccountId = null,
                            categoryId = CategorySeedData.SYSTEM_LOAN_INTEREST_SUBCATEGORY_ID,
                            occurredDateEpochDay = snapshot.occurredDateEpochDay,
                            note = effectiveNote
                        )
                    )
                    handleSubmissionResult(result)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _errorMessage.value = t.message ?: "Failed to record debt payment."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    private fun executeSingleSubmission(draft: TransactionDraft) {
        if (!_isSubmitting.compareAndSet(expect = false, update = true)) return
        _errorMessage.value = null
        viewModelScope.launch {
            try {
                val result = transactionRepository.recordTransaction(draft)
                handleSubmissionResult(result)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _errorMessage.value = t.message ?: "Failed to record transaction."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    private fun handleSubmissionResult(result: AccountingResult<*>) {
        when (result) {
            is AccountingResult.Success -> {
                _submittedSuccessfully.value = true
                _primaryAmountInput.value = ""
                _interestAmountInput.value = ""
                _note.value = ""
                _errorMessage.value = null
            }

            is AccountingResult.Failure -> {
                _errorMessage.value = result.error.message
            }
        }
    }

    private fun isEditingInterest(): Boolean {
        return _selectedFlowType.value == FlowType.DEBT_PRINCIPAL_REPAYMENT &&
            _activeDebtField.value == DebtAmountField.INTEREST
    }

    private fun eligibleSourceAccountsFor(
        flowType: FlowType,
        activeAccounts: List<AccountEntity>
    ): List<AccountEntity> {
        return activeAccounts.filter { isEligibleSourceAccount(flowType, it) }
    }

    private fun isEligibleSourceAccount(
        flowType: FlowType,
        account: AccountEntity
    ): Boolean {
        if (account.isArchived) return false
        return when (flowType) {
            FlowType.EXPENSE -> account.type != AccountType.DEBT_LIABILITY
            FlowType.INCOME -> account.type.isAsset
            FlowType.INTERNAL_TRANSFER -> account.type.isLiquidCash
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> account.type.isAsset
            FlowType.RECONCILIATION_ADJUSTMENT -> false
        }
    }

    private fun invalidSourceAccountMessage(
        flowType: FlowType,
        account: AccountEntity
    ): String {
        return when (flowType) {
            FlowType.EXPENSE ->
                "Expenses cannot be paid from ${account.type.displayName} accounts."
            FlowType.INCOME ->
                "Income must be received into a Cash, Bank, or Mobile Money account."
            FlowType.INTERNAL_TRANSFER ->
                "Transfers only move money between Cash, Bank, and Mobile Money accounts."
            FlowType.DEBT_PRINCIPAL_REPAYMENT ->
                "Debt payments must be paid from a Cash, Bank, or Mobile Money account."
            FlowType.RECONCILIATION_ADJUSTMENT ->
                "Use the Reconciliation workflow to record reconciliation adjustments."
        }
    }

    private fun eligibleDestinationAccountsFor(
        flowType: FlowType,
        activeAccounts: List<AccountEntity>,
        selectedSourceAccountId: String?
    ): List<AccountEntity> {
        return when (flowType) {
            FlowType.INTERNAL_TRANSFER -> activeAccounts.filter {
                !it.isArchived && it.type.isLiquidCash && it.id != selectedSourceAccountId
            }

            FlowType.DEBT_PRINCIPAL_REPAYMENT -> activeAccounts.filter {
                !it.isArchived && it.type.isLiability
            }

            FlowType.EXPENSE,
            FlowType.INCOME,
            FlowType.RECONCILIATION_ADJUSTMENT -> emptyList()
        }
    }

    private fun resolveSourceAccountId(
        flowType: FlowType,
        explicitId: String?,
        eligibleSources: List<AccountEntity>,
        recentTransactions: List<TransactionEntity>
    ): String? {
        if (explicitId != null && eligibleSources.any { it.id == explicitId }) {
            return explicitId
        }
        val eligibleIds = eligibleSources.map { it.id }.toSet()
        val mruForFlow = recentTransactions.firstOrNull {
            it.flowType == flowType && it.sourceAccountId in eligibleIds
        }?.sourceAccountId
        if (mruForFlow != null) return mruForFlow

        val mruAny = recentTransactions.firstOrNull {
            it.sourceAccountId in eligibleIds
        }?.sourceAccountId
        return mruAny ?: eligibleSources.firstOrNull()?.id
    }

    private fun resolveDestinationAccountId(
        flowType: FlowType,
        explicitId: String?,
        eligibleDestinations: List<AccountEntity>,
        recentTransactions: List<TransactionEntity>
    ): String? {
        if (eligibleDestinations.isEmpty()) return null
        if (explicitId != null && eligibleDestinations.any { it.id == explicitId }) {
            return explicitId
        }
        val eligibleIds = eligibleDestinations.map { it.id }.toSet()
        val mruDest = recentTransactions.firstOrNull {
            it.flowType == flowType && it.destinationAccountId in eligibleIds
        }?.destinationAccountId
        return mruDest ?: eligibleDestinations.firstOrNull()?.id
    }

    private fun buildRecentCategoryOptions(
        flowType: FlowType,
        groups: List<CategoryGroup>,
        recentTransactions: List<TransactionEntity>
    ): List<QuickAddCategoryOption> {
        if (flowType != FlowType.EXPENSE && flowType != FlowType.INCOME) return emptyList()
        val optionsById = linkedMapOf<String, QuickAddCategoryOption>()
        for (group in groups) {
            if (group.subcategories.isEmpty()) {
                optionsById[group.parent.id] = QuickAddCategoryOption(group.parent, null)
            } else {
                for (sub in group.subcategories) {
                    optionsById[sub.id] = QuickAddCategoryOption(sub, group.parent.name)
                }
            }
        }

        val recent = mutableListOf<QuickAddCategoryOption>()
        val seen = mutableSetOf<String>()
        for (tx in recentTransactions) {
            if (tx.flowType != flowType) continue
            val catId = tx.categoryId ?: continue
            if (seen.add(catId)) {
                optionsById[catId]?.let { recent.add(it) }
            }
            if (recent.size >= MAX_RECENT_CATEGORIES) break
        }
        return recent
    }

    private fun resolveCategoryId(
        flowType: FlowType,
        explicitId: String?,
        recentCategories: List<QuickAddCategoryOption>,
        groups: List<CategoryGroup>
    ): String? {
        if (flowType != FlowType.EXPENSE && flowType != FlowType.INCOME) return null
        val activeIds = buildSet {
            for (group in groups) {
                if (group.subcategories.isEmpty()) {
                    add(group.parent.id)
                } else {
                    for (sub in group.subcategories) add(sub.id)
                }
            }
        }
        if (explicitId != null && explicitId in activeIds) {
            return explicitId
        }
        recentCategories.firstOrNull()?.category?.id?.let { return it }
        for (group in groups) {
            if (group.subcategories.isNotEmpty()) {
                val nonSystemFirst = group.subcategories.firstOrNull { !it.isSystem }
                return (nonSystemFirst ?: group.subcategories.first()).id
            }
            return group.parent.id
        }
        return null
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private data class Penta<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )

    private companion object {
        const val MAX_RECENT_CATEGORIES = 6
    }
}
