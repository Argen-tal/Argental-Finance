package com.argental.finance.ui.screens.reconciliation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.ReconciliationRecordEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.AccountingResult
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.ReconciliationReason
import com.argental.finance.domain.model.ReconciliationStatus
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

sealed interface ReconciliationNavigationAction {
    data class OpenQuickAdd(
        val flowType: FlowType,
        val sourceAccountId: String?,
        val destinationAccountId: String?,
        val amountMinorUnits: Long?,
        val occurredDateEpochDay: Long?
    ) : ReconciliationNavigationAction

    data class OpenTransactionsForAccount(
        val accountId: String
    ) : ReconciliationNavigationAction
}

data class ReconciliationReviewPrompt(
    val accountId: String,
    val accountName: String,
    val accountType: AccountType,
    val currency: SupportedCurrency,
    val recordedBalanceMinorUnits: Long,
    val actualBalanceMinorUnits: Long,
    val discrepancyMinorUnits: Long,
    val netWorthDeltaMinorUnits: Long,
    val effectiveDateEpochDay: Long,
    val note: String
)

data class ReconciliationUiState(
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val activeAccounts: List<AccountEntity> = emptyList(),
    val selectedAccountId: String? = null,
    val actualBalanceInput: String = "",
    val actualBalanceError: String? = null,
    val parsedActualBalanceMinorUnits: Long? = null,
    val discrepancyMinorUnits: Long? = null,
    val selectedReason: ReconciliationReason? = null,
    val effectiveDateEpochDay: Long = 0L,
    val todayEpochDay: Long = 0L,
    val note: String = "",
    val selectedAccountHistory: List<ReconciliationRecordEntity> = emptyList(),
    val lastSuccessfulReconciliation: ReconciliationRecordEntity? = null,
    val reviewPrompt: ReconciliationReviewPrompt? = null,
    val reversalCandidate: ReconciliationRecordEntity? = null,
    val isSubmitting: Boolean = false,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val pendingNavigation: ReconciliationNavigationAction? = null
) {
    val selectedAccount: AccountEntity?
        get() = activeAccounts.firstOrNull { it.id == selectedAccountId }

    val selectedAccountCurrency: SupportedCurrency
        get() = selectedAccount?.let { SupportedCurrency.fromCodeOrDefault(it.currencyCode) }
            ?: primaryCurrency

    val recordedBalanceMinorUnits: Long?
        get() = selectedAccount?.currentBalanceMinorUnits

    val hasValidActualInput: Boolean
        get() = parsedActualBalanceMinorUnits != null && actualBalanceError == null && discrepancyMinorUnits != null

    val isBalanceMatched: Boolean
        get() = discrepancyMinorUnits == 0L

    val differenceHeadline: String?
        get() {
            val account = selectedAccount ?: return null
            val diff = discrepancyMinorUnits ?: return null
            if (diff == 0L) {
                return "Your balances match. No adjustment is needed."
            }
            val absFormatted = MoneyFormatter.format(Money(diff).abs(), selectedAccountCurrency)
            return if (account.type.isAsset) {
                if (diff > 0L) {
                    "Your actual balance is $absFormatted higher than Argental's recorded balance."
                } else {
                    "Your actual balance is $absFormatted lower than Argental's recorded balance."
                }
            } else {
                if (diff > 0L) {
                    "Your actual outstanding debt is $absFormatted higher than Argental currently records."
                } else {
                    "Your actual outstanding debt is $absFormatted lower than Argental currently records."
                }
            }
        }

    val netWorthDeltaMinorUnits: Long?
        get() {
            val account = selectedAccount ?: return null
            val diff = discrepancyMinorUnits ?: return null
            return try {
                if (account.type.isAsset) diff else java.lang.Math.negateExact(diff)
            } catch (_: ArithmeticException) {
                null
            }
        }

    val availableDiscrepancyReasons: List<ReconciliationReason>
        get() {
            val account = selectedAccount ?: return emptyList()
            if (!hasValidActualInput) return emptyList()
            return ReconciliationViewModel.allowedDiscrepancyReasons(
                accountType = account.type,
                discrepancyMinorUnits = discrepancyMinorUnits
            )
        }
}

private data class ReconciliationFormInputs(
    val selectedAccountId: String?,
    val actualBalanceInput: String,
    val selectedReason: ReconciliationReason?,
    val effectiveDateEpochDay: Long,
    val todayEpochDay: Long,
    val note: String,
    val reviewPrompt: ReconciliationReviewPrompt?,
    val reversalCandidate: ReconciliationRecordEntity?,
    val isSubmitting: Boolean,
    val feedbackMessage: String?,
    val errorMessage: String?,
    val pendingNavigation: ReconciliationNavigationAction?
)

@HiltViewModel
class ReconciliationViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val timeProvider: TimeProvider
) : ViewModel() {

    private fun computeTodayEpochDay(): Long = Instant.ofEpochMilli(timeProvider.currentTimeMillis())
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .toEpochDay()

    private val _todayEpochDay = MutableStateFlow(computeTodayEpochDay())
    private val _selectedAccountId = MutableStateFlow<String?>(null)
    private val _actualBalanceInput = MutableStateFlow("")
    private val _selectedReason = MutableStateFlow<ReconciliationReason?>(null)
    private val _effectiveDateEpochDay = MutableStateFlow(_todayEpochDay.value)
    private val _note = MutableStateFlow("")
    private val _reviewPrompt = MutableStateFlow<ReconciliationReviewPrompt?>(null)
    private val _reversalCandidate = MutableStateFlow<ReconciliationRecordEntity?>(null)
    private val _isSubmitting = MutableStateFlow(false)
    private val _feedbackMessage = MutableStateFlow<String?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _pendingNavigation = MutableStateFlow<ReconciliationNavigationAction?>(null)

    private var appliedInitialAccountId: String? = null

    private val coreInputsFlow = combine(
        _selectedAccountId,
        _actualBalanceInput,
        _selectedReason,
        _effectiveDateEpochDay,
        _todayEpochDay
    ) { accountId, input, reason, effectiveDay, today ->
        CoreInputs(accountId, input, reason, effectiveDay, today)
    }

    private val actionInputsFlow = combine(
        _note,
        _reviewPrompt,
        _reversalCandidate,
        _isSubmitting,
        _feedbackMessage
    ) { note, review, reversal, submitting, feedback ->
        ActionInputs(note, review, reversal, submitting, feedback)
    }

    private val formInputsFlow = combine(
        coreInputsFlow,
        actionInputsFlow,
        _errorMessage,
        _pendingNavigation
    ) { core, action, error, navigation ->
        ReconciliationFormInputs(
            selectedAccountId = core.selectedAccountId,
            actualBalanceInput = core.actualBalanceInput,
            selectedReason = core.selectedReason,
            effectiveDateEpochDay = core.effectiveDateEpochDay,
            todayEpochDay = core.todayEpochDay,
            note = action.note,
            reviewPrompt = action.reviewPrompt,
            reversalCandidate = action.reversalCandidate,
            isSubmitting = action.isSubmitting,
            feedbackMessage = action.feedbackMessage,
            errorMessage = error,
            pendingNavigation = navigation
        )
    }

    val uiState: StateFlow<ReconciliationUiState> = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeActiveAccounts(),
        transactionRepository.observeAllReconciliations(),
        formInputsFlow
    ) { currency, activeAccounts, allReconciliations, form ->
        val resolvedAccount = when {
            form.selectedAccountId != null && activeAccounts.any { it.id == form.selectedAccountId } ->
                activeAccounts.first { it.id == form.selectedAccountId }
            else -> activeAccounts.firstOrNull()
        }

        val accountCurrency = resolvedAccount?.let {
            SupportedCurrency.fromCodeOrDefault(it.currencyCode)
        } ?: currency

        val (parsedActual, actualError) = parseActualBalanceInput(
            rawInput = form.actualBalanceInput,
            currency = accountCurrency
        )

        val (discrepancy, overflowError) = if (resolvedAccount != null && parsedActual != null && actualError == null) {
            try {
                java.lang.Math.subtractExact(parsedActual, resolvedAccount.currentBalanceMinorUnits) to null
            } catch (_: ArithmeticException) {
                null to "Entered balance difference overflows supported minor units."
            }
        } else {
            null to null
        }

        val accountHistory = if (resolvedAccount != null) {
            allReconciliations
                .filter { it.accountId == resolvedAccount.id }
                .sortedByDescending { it.reconciledAtEpochMillis }
        } else {
            emptyList()
        }
        val lastSuccessful = accountHistory.firstOrNull { it.status != ReconciliationStatus.REVERSED }

        val allowedReasons = if (resolvedAccount != null && parsedActual != null && actualError == null && overflowError == null) {
            allowedDiscrepancyReasons(resolvedAccount.type, discrepancy)
        } else {
            emptyList()
        }

        val effectiveReason = when {
            discrepancy == 0L -> ReconciliationReason.BALANCE_MATCHED
            form.selectedReason != null && form.selectedReason in allowedReasons -> form.selectedReason
            else -> null
        }

        ReconciliationUiState(
            primaryCurrency = currency,
            activeAccounts = activeAccounts,
            selectedAccountId = resolvedAccount?.id,
            actualBalanceInput = form.actualBalanceInput,
            actualBalanceError = actualError ?: overflowError,
            parsedActualBalanceMinorUnits = parsedActual,
            discrepancyMinorUnits = discrepancy,
            selectedReason = effectiveReason,
            effectiveDateEpochDay = form.effectiveDateEpochDay,
            todayEpochDay = form.todayEpochDay,
            note = form.note,
            selectedAccountHistory = accountHistory,
            lastSuccessfulReconciliation = lastSuccessful,
            reviewPrompt = form.reviewPrompt,
            reversalCandidate = form.reversalCandidate,
            isSubmitting = form.isSubmitting,
            feedbackMessage = form.feedbackMessage,
            errorMessage = form.errorMessage,
            pendingNavigation = form.pendingNavigation
        )
    }.catch { throwable ->
        emit(
            ReconciliationUiState(
                todayEpochDay = _todayEpochDay.value,
                effectiveDateEpochDay = _effectiveDateEpochDay.value,
                errorMessage = throwable.message ?: "Unable to load reconciliation data."
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ReconciliationUiState(
            todayEpochDay = _todayEpochDay.value,
            effectiveDateEpochDay = _todayEpochDay.value
        )
    )

    fun applyInitialAccountId(accountId: String?) {
        if (accountId.isNullOrBlank()) return
        if (appliedInitialAccountId == accountId) return
        appliedInitialAccountId = accountId
        if (_selectedAccountId.value != accountId) {
            _selectedAccountId.value = accountId
            _actualBalanceInput.value = ""
            _selectedReason.value = null
            _note.value = ""
            _reviewPrompt.value = null
            _errorMessage.value = null
        }
    }

    fun refreshTodayIfNeeded() {
        val currentToday = computeTodayEpochDay()
        val previousToday = _todayEpochDay.value
        if (currentToday != previousToday) {
            _todayEpochDay.value = currentToday
            if (_effectiveDateEpochDay.value == previousToday || _effectiveDateEpochDay.value > currentToday) {
                _effectiveDateEpochDay.value = currentToday
            }
        }
    }

    fun selectAccount(account: AccountEntity) {
        if (account.isArchived) {
            _errorMessage.value = "Archived accounts cannot be reconciled."
            return
        }
        if (_selectedAccountId.value == account.id) return
        _selectedAccountId.value = account.id
        _actualBalanceInput.value = ""
        _selectedReason.value = null
        _note.value = ""
        _reviewPrompt.value = null
        _errorMessage.value = null
        _feedbackMessage.value = null
    }

    fun updateActualBalanceInput(raw: String) {
        val cleaned = raw.replace(",", "").trimStart()
        _actualBalanceInput.value = cleaned
        _reviewPrompt.value = null
        _errorMessage.value = null

        val currentReason = _selectedReason.value
        if (currentReason != null) {
            val state = uiState.value
            val account = state.selectedAccount
            if (account == null) {
                _selectedReason.value = null
            } else {
                val (parsed, parseError) = parseActualBalanceInput(
                    rawInput = cleaned,
                    currency = state.selectedAccountCurrency
                )
                val nextDiff = if (parsed != null && parseError == null) {
                    runCatching {
                        java.lang.Math.subtractExact(parsed, account.currentBalanceMinorUnits)
                    }.getOrNull()
                } else {
                    null
                }
                val nextAllowed = allowedDiscrepancyReasons(account.type, nextDiff)
                if (currentReason !in nextAllowed) {
                    _selectedReason.value = null
                }
            }
        }
    }

    fun fillWithRecordedBalance() {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        val currency = state.selectedAccountCurrency
        _actualBalanceInput.value = formatPlainNumberInput(
            minorUnits = account.currentBalanceMinorUnits,
            currency = currency
        )
        _selectedReason.value = null
        _reviewPrompt.value = null
        _errorMessage.value = null
    }

    fun selectReason(reason: ReconciliationReason) {
        val state = uiState.value
        val account = state.selectedAccount
        val discrepancy = state.discrepancyMinorUnits
        val allowed = state.availableDiscrepancyReasons

        if (account == null || !state.hasValidActualInput || discrepancy == null || discrepancy == 0L) {
            _selectedReason.value = null
            _reviewPrompt.value = null
            _errorMessage.value = if (discrepancy == 0L) {
                "Balances match; no discrepancy reason is needed."
            } else {
                "Enter a valid actual balance with a non-zero difference before selecting a reason."
            }
            return
        }

        if (reason == ReconciliationReason.BALANCE_MATCHED || reason !in allowed) {
            _selectedReason.value = null
            _reviewPrompt.value = null
            _errorMessage.value = invalidReasonForDirectionMessage(
                reason = reason,
                accountType = account.type,
                discrepancyMinorUnits = discrepancy
            )
            return
        }

        _selectedReason.value = reason
        _reviewPrompt.value = null
        _errorMessage.value = null
    }

    fun setEffectiveDateEpochDay(epochDay: Long) {
        val maxDay = computeTodayEpochDay()
        if (_todayEpochDay.value != maxDay) {
            _todayEpochDay.value = maxDay
        }
        if (epochDay > maxDay) {
            _errorMessage.value = AccountingError.FutureDateNotAllowed.message
            return
        }
        _effectiveDateEpochDay.value = epochDay
        _errorMessage.value = null
    }

    fun updateNote(note: String) {
        _note.value = note
        _errorMessage.value = null
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    fun dismissFeedback() {
        _feedbackMessage.value = null
    }

    fun consumeNavigationAction() {
        _pendingNavigation.value = null
    }

    fun proceedWithKnownReason() {
        val state = uiState.value
        val account = state.selectedAccount ?: return
        val reason = state.selectedReason ?: return
        val diff = state.discrepancyMinorUnits ?: return
        if (diff == 0L || reason.requiresAdjustment) return

        if (reason !in state.availableDiscrepancyReasons) {
            _errorMessage.value = invalidReasonForDirectionMessage(
                reason = reason,
                accountType = account.type,
                discrepancyMinorUnits = diff
            )
            return
        }

        val maxDay = computeTodayEpochDay()
        if (state.effectiveDateEpochDay > maxDay) {
            _errorMessage.value = AccountingError.FutureDateNotAllowed.message
            return
        }

        val absDiff = try {
            if (diff < 0L) java.lang.Math.negateExact(diff) else diff
        } catch (_: ArithmeticException) {
            _errorMessage.value = "Discrepancy amount is too large to prefill."
            return
        }

        val effectiveDate = state.effectiveDateEpochDay
        val action: ReconciliationNavigationAction? = when (reason) {
            ReconciliationReason.MISSING_INCOME -> {
                if (!account.type.isAsset || diff <= 0L) {
                    _errorMessage.value = invalidReasonForDirectionMessage(reason, account.type, diff)
                    null
                } else {
                    ReconciliationNavigationAction.OpenQuickAdd(
                        flowType = FlowType.INCOME,
                        sourceAccountId = account.id,
                        destinationAccountId = null,
                        amountMinorUnits = absDiff,
                        occurredDateEpochDay = effectiveDate
                    )
                }
            }

            ReconciliationReason.MISSING_EXPENSE_OR_FEE -> {
                val validAssetExpense = account.type.isAsset && diff < 0L
                val validCreditCharge = account.type == AccountType.CREDIT && diff > 0L
                if (!validAssetExpense && !validCreditCharge) {
                    _errorMessage.value = invalidReasonForDirectionMessage(reason, account.type, diff)
                    null
                } else {
                    ReconciliationNavigationAction.OpenQuickAdd(
                        flowType = FlowType.EXPENSE,
                        sourceAccountId = account.id,
                        destinationAccountId = null,
                        amountMinorUnits = absDiff,
                        occurredDateEpochDay = effectiveDate
                    )
                }
            }

            ReconciliationReason.MISSING_TRANSFER -> {
                if (!account.type.isLiquidCash) {
                    _errorMessage.value = invalidReasonForDirectionMessage(reason, account.type, diff)
                    null
                } else if (diff < 0L) {
                    ReconciliationNavigationAction.OpenQuickAdd(
                        flowType = FlowType.INTERNAL_TRANSFER,
                        sourceAccountId = account.id,
                        destinationAccountId = null,
                        amountMinorUnits = absDiff,
                        occurredDateEpochDay = effectiveDate
                    )
                } else {
                    ReconciliationNavigationAction.OpenQuickAdd(
                        flowType = FlowType.INTERNAL_TRANSFER,
                        sourceAccountId = null,
                        destinationAccountId = account.id,
                        amountMinorUnits = absDiff,
                        occurredDateEpochDay = effectiveDate
                    )
                }
            }

            ReconciliationReason.MISSING_DEBT_PRINCIPAL -> {
                if (diff >= 0L) {
                    _errorMessage.value = invalidReasonForDirectionMessage(reason, account.type, diff)
                    null
                } else if (account.type.isLiability) {
                    ReconciliationNavigationAction.OpenQuickAdd(
                        flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                        sourceAccountId = null,
                        destinationAccountId = account.id,
                        amountMinorUnits = absDiff,
                        occurredDateEpochDay = effectiveDate
                    )
                } else {
                    ReconciliationNavigationAction.OpenQuickAdd(
                        flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                        sourceAccountId = account.id,
                        destinationAccountId = null,
                        amountMinorUnits = absDiff,
                        occurredDateEpochDay = effectiveDate
                    )
                }
            }

            ReconciliationReason.INCORRECT_PREVIOUS_ENTRY -> {
                ReconciliationNavigationAction.OpenTransactionsForAccount(accountId = account.id)
            }

            ReconciliationReason.OTHER_KNOWN_TRANSACTION -> {
                when {
                    account.type == AccountType.DEBT_LIABILITY && diff < 0L -> {
                        ReconciliationNavigationAction.OpenQuickAdd(
                            flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                            sourceAccountId = null,
                            destinationAccountId = account.id,
                            amountMinorUnits = absDiff,
                            occurredDateEpochDay = effectiveDate
                        )
                    }
                    account.type == AccountType.DEBT_LIABILITY -> {
                        _errorMessage.value = invalidReasonForDirectionMessage(reason, account.type, diff)
                        null
                    }
                    account.type == AccountType.CREDIT && diff < 0L -> {
                        ReconciliationNavigationAction.OpenQuickAdd(
                            flowType = FlowType.DEBT_PRINCIPAL_REPAYMENT,
                            sourceAccountId = null,
                            destinationAccountId = account.id,
                            amountMinorUnits = absDiff,
                            occurredDateEpochDay = effectiveDate
                        )
                    }
                    account.type == AccountType.CREDIT -> {
                        ReconciliationNavigationAction.OpenQuickAdd(
                            flowType = FlowType.EXPENSE,
                            sourceAccountId = account.id,
                            destinationAccountId = null,
                            amountMinorUnits = absDiff,
                            occurredDateEpochDay = effectiveDate
                        )
                    }
                    account.type.isAsset && diff > 0L -> {
                        ReconciliationNavigationAction.OpenQuickAdd(
                            flowType = FlowType.INCOME,
                            sourceAccountId = account.id,
                            destinationAccountId = null,
                            amountMinorUnits = absDiff,
                            occurredDateEpochDay = effectiveDate
                        )
                    }
                    else -> {
                        ReconciliationNavigationAction.OpenQuickAdd(
                            flowType = FlowType.EXPENSE,
                            sourceAccountId = account.id,
                            destinationAccountId = null,
                            amountMinorUnits = absDiff,
                            occurredDateEpochDay = effectiveDate
                        )
                    }
                }
            }

            ReconciliationReason.BALANCE_MATCHED,
            ReconciliationReason.UNIDENTIFIED_DIFFERENCE -> null
        }

        if (action != null) {
            _pendingNavigation.value = action
        }
    }

    fun confirmMatchedBalance() {
        if (_isSubmitting.value) return
        val state = uiState.value
        val account = state.selectedAccount ?: run {
            _errorMessage.value = "Select an active account first."
            return
        }
        val actualMinor = state.parsedActualBalanceMinorUnits
        val diff = state.discrepancyMinorUnits
        if (actualMinor == null || state.actualBalanceError != null || diff != 0L) {
            _errorMessage.value = "Entered actual balance must match the recorded balance."
            return
        }
        submitReconciliation(
            accountId = account.id,
            accountName = account.name,
            actualBalanceMinorUnits = actualMinor,
            expectedRecordedBalanceMinorUnits = account.currentBalanceMinorUnits,
            occurredDateEpochDay = state.effectiveDateEpochDay,
            reason = ReconciliationReason.BALANCE_MATCHED,
            note = state.note.trim()
        )
    }

    fun openReviewConfirmation() {
        val state = uiState.value
        val account = state.selectedAccount ?: run {
            _errorMessage.value = "Select an active account first."
            return
        }
        if (state.actualBalanceError != null) {
            _errorMessage.value = state.actualBalanceError
            return
        }
        val actualMinor = state.parsedActualBalanceMinorUnits ?: run {
            _errorMessage.value = "Enter the actual account balance."
            return
        }
        val diff = state.discrepancyMinorUnits ?: run {
            _errorMessage.value = "Unable to compute balance difference."
            return
        }
        if (diff == 0L) {
            confirmMatchedBalance()
            return
        }
        val reason = state.selectedReason
        if (reason != ReconciliationReason.UNIDENTIFIED_DIFFERENCE ||
            reason !in state.availableDiscrepancyReasons
        ) {
            _errorMessage.value =
                "Use the transaction workflow for known differences, or select \"I cannot identify the difference\" to review a reconciliation adjustment."
            return
        }
        val netWorthDelta = state.netWorthDeltaMinorUnits ?: run {
            _errorMessage.value = "Net worth impact overflows 64-bit minor units."
            return
        }
        if (state.effectiveDateEpochDay > computeTodayEpochDay()) {
            _errorMessage.value = AccountingError.FutureDateNotAllowed.message
            return
        }

        _errorMessage.value = null
        _reviewPrompt.value = ReconciliationReviewPrompt(
            accountId = account.id,
            accountName = account.name,
            accountType = account.type,
            currency = state.selectedAccountCurrency,
            recordedBalanceMinorUnits = account.currentBalanceMinorUnits,
            actualBalanceMinorUnits = actualMinor,
            discrepancyMinorUnits = diff,
            netWorthDeltaMinorUnits = netWorthDelta,
            effectiveDateEpochDay = state.effectiveDateEpochDay,
            note = state.note.trim()
        )
    }

    fun dismissReviewConfirmation() {
        _reviewPrompt.value = null
    }

    fun confirmAdjustmentFromReview() {
        if (_isSubmitting.value) return
        val prompt = _reviewPrompt.value ?: return
        submitReconciliation(
            accountId = prompt.accountId,
            accountName = prompt.accountName,
            actualBalanceMinorUnits = prompt.actualBalanceMinorUnits,
            expectedRecordedBalanceMinorUnits = prompt.recordedBalanceMinorUnits,
            occurredDateEpochDay = prompt.effectiveDateEpochDay,
            reason = ReconciliationReason.UNIDENTIFIED_DIFFERENCE,
            note = prompt.note
        )
    }

    fun requestReversal(record: ReconciliationRecordEntity) {
        if (record.status != ReconciliationStatus.ADJUSTMENT_POSTED ||
            record.reversalTransactionId != null ||
            record.adjustmentTransactionId == null
        ) {
            _errorMessage.value = "Only active reconciliation adjustments can be reversed."
            return
        }
        _reversalCandidate.value = record
        _errorMessage.value = null
    }

    fun dismissReversalDialog() {
        _reversalCandidate.value = null
    }

    fun confirmReversal() {
        if (_isSubmitting.value) return
        val record = _reversalCandidate.value ?: return
        if (!_isSubmitting.compareAndSet(expect = false, update = true)) return

        _errorMessage.value = null
        viewModelScope.launch {
            try {
                val result = transactionRepository.reverseReconciliationAdjustment(
                    reconciliationRecordId = record.id,
                    reversalDateEpochDay = computeTodayEpochDay()
                )
                when (result) {
                    is AccountingResult.Success -> {
                        _reversalCandidate.value = null
                        _feedbackMessage.value =
                            "Reconciliation adjustment reversed. The original audit record has been retained and marked Reversed."
                    }
                    is AccountingResult.Failure -> {
                        _reversalCandidate.value = null
                        _errorMessage.value = result.error.message
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _reversalCandidate.value = null
                _errorMessage.value = t.message ?: "Failed to reverse reconciliation adjustment."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    private fun submitReconciliation(
        accountId: String,
        accountName: String,
        actualBalanceMinorUnits: Long,
        expectedRecordedBalanceMinorUnits: Long,
        occurredDateEpochDay: Long,
        reason: ReconciliationReason,
        note: String
    ) {
        if (!_isSubmitting.compareAndSet(expect = false, update = true)) return
        _errorMessage.value = null
        viewModelScope.launch {
            try {
                val result = transactionRepository.recordReconciliationAdjustment(
                    accountId = accountId,
                    actualBalanceMinorUnits = actualBalanceMinorUnits,
                    occurredDateEpochDay = occurredDateEpochDay,
                    reason = reason,
                    note = note,
                    expectedRecordedBalanceMinorUnits = expectedRecordedBalanceMinorUnits
                )
                when (result) {
                    is AccountingResult.Success -> {
                        _reviewPrompt.value = null
                        _actualBalanceInput.value = ""
                        _selectedReason.value = null
                        _note.value = ""
                        _feedbackMessage.value = if (result.value.status == ReconciliationStatus.MATCHED) {
                            "$accountName verified: balances match."
                        } else {
                            "Reconciliation adjustment posted for $accountName."
                        }
                    }
                    is AccountingResult.Failure -> {
                        _reviewPrompt.value = null
                        _errorMessage.value = result.error.message
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _reviewPrompt.value = null
                _errorMessage.value = t.message ?: "Failed to save reconciliation."
            } finally {
                _isSubmitting.value = false
            }
        }
    }

    private fun invalidReasonForDirectionMessage(
        reason: ReconciliationReason,
        accountType: AccountType,
        discrepancyMinorUnits: Long
    ): String {
        val directionLabel = if (discrepancyMinorUnits > 0L) "higher" else "lower"
        return "\"${reason.displayName}\" cannot explain an actual balance that is $directionLabel than recorded for a ${accountType.displayName} account."
    }

    private fun parseActualBalanceInput(
        rawInput: String,
        currency: SupportedCurrency
    ): Pair<Long?, String?> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null to null
        if (trimmed.startsWith("-")) {
            return null to "Actual balance cannot be negative."
        }
        val dotIndex = trimmed.indexOf('.')
        if (dotIndex >= 0 && currency.decimalPlaces == 0) {
            return null to "${currency.code} does not use decimal places."
        }
        if (dotIndex >= 0) {
            val fraction = trimmed.substring(dotIndex + 1)
            if (fraction.length > currency.decimalPlaces) {
                return null to "${currency.code} supports up to ${currency.decimalPlaces} decimal places."
            }
        }
        val parsed = Money.parseDecimalInput(trimmed, currency)
            ?: return null to "Enter a valid non-negative ${currency.code} amount within supported limits."
        if (parsed.isNegative) {
            return null to "Actual balance cannot be negative."
        }
        return parsed.minorUnits to null
    }

    private fun formatPlainNumberInput(
        minorUnits: Long,
        currency: SupportedCurrency
    ): String {
        if (minorUnits == 0L) return "0"
        val isNegative = minorUnits < 0L
        val absMinor = if (isNegative) java.lang.Math.negateExact(minorUnits) else minorUnits
        val sign = if (isNegative) "-" else ""
        if (currency.decimalPlaces == 0) return "$sign$absMinor"
        val major = absMinor / currency.minorUnitsPerMajor
        val minor = absMinor % currency.minorUnitsPerMajor
        return if (minor == 0L) {
            "$sign$major"
        } else {
            val padded = minor.toString().padStart(currency.decimalPlaces, '0').trimEnd('0')
            "$sign$major.$padded"
        }
    }

    private data class CoreInputs(
        val selectedAccountId: String?,
        val actualBalanceInput: String,
        val selectedReason: ReconciliationReason?,
        val effectiveDateEpochDay: Long,
        val todayEpochDay: Long
    )

    private data class ActionInputs(
        val note: String,
        val reviewPrompt: ReconciliationReviewPrompt?,
        val reversalCandidate: ReconciliationRecordEntity?,
        val isSubmitting: Boolean,
        val feedbackMessage: String?
    )

    companion object {
        fun allowedDiscrepancyReasons(
            accountType: AccountType,
            discrepancyMinorUnits: Long?
        ): List<ReconciliationReason> {
            if (discrepancyMinorUnits == null || discrepancyMinorUnits == 0L) {
                return emptyList()
            }
            val isPositive = discrepancyMinorUnits > 0L
            return when (accountType) {
                AccountType.CASH,
                AccountType.BANK,
                AccountType.MOBILE_MONEY -> if (isPositive) {
                    listOf(
                        ReconciliationReason.MISSING_INCOME,
                        ReconciliationReason.MISSING_TRANSFER,
                        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                        ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                        ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                    )
                } else {
                    listOf(
                        ReconciliationReason.MISSING_EXPENSE_OR_FEE,
                        ReconciliationReason.MISSING_TRANSFER,
                        ReconciliationReason.MISSING_DEBT_PRINCIPAL,
                        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                        ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                        ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                    )
                }

                AccountType.CREDIT -> if (isPositive) {
                    listOf(
                        ReconciliationReason.MISSING_EXPENSE_OR_FEE,
                        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                        ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                        ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                    )
                } else {
                    listOf(
                        ReconciliationReason.MISSING_DEBT_PRINCIPAL,
                        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                        ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                        ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                    )
                }

                AccountType.DEBT_LIABILITY -> if (isPositive) {
                    listOf(
                        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                        ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                    )
                } else {
                    listOf(
                        ReconciliationReason.MISSING_DEBT_PRINCIPAL,
                        ReconciliationReason.INCORRECT_PREVIOUS_ENTRY,
                        ReconciliationReason.OTHER_KNOWN_TRANSACTION,
                        ReconciliationReason.UNIDENTIFIED_DIFFERENCE
                    )
                }
            }
        }
    }
}
