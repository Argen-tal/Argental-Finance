package com.argental.finance.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.repository.AccountActionResult
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.BudgetProfileRepository
import com.argental.finance.data.repository.BudgetProfileResult
import com.argental.finance.data.repository.FinancialCyclePreferences
import com.argental.finance.data.repository.FinancialCyclePreferencesStore
import com.argental.finance.domain.accounting.SafeDailySpendCalculator
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.BudgetPayFrequency
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import javax.inject.Inject

data class OnboardingUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isEditingExistingBudget: Boolean = false,
    val hasExistingAccounts: Boolean = false,
    val existingAccountCount: Int = 0,
    val canChangeCurrency: Boolean = true,
    val selectedCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val localeSuggestedCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val cashAccountName: String = "Cash Wallet",
    val cashOpeningBalanceInput: String = "",
    val bankAccountName: String = "Main Bank",
    val bankOpeningBalanceInput: String = "",
    val payFrequency: BudgetPayFrequency = BudgetPayFrequency.MONTHLY_CALENDAR,
    val customStartDayOfMonth: Int = 1,
    val cycleAnchorEpochDay: Long = 0L,
    val expectedIncomeInput: String = "",
    val fixedCommitmentsInput: String = "",
    val savingsTargetInput: String = "",
    val todayEpochDay: Long = 0L,
    val errorMessage: String? = null
) {
    val parsedExpectedIncome: Money?
        get() = parseOptionalNonNegativeMoney(expectedIncomeInput, selectedCurrency)

    val parsedFixedCommitments: Money?
        get() = parseOptionalNonNegativeMoney(fixedCommitmentsInput, selectedCurrency)

    val parsedSavingsTarget: Money?
        get() = parseOptionalNonNegativeMoney(savingsTargetInput, selectedCurrency)

    val previewPeriodTotalDays: Int
        get() = SafeDailySpendCalculator.resolvePeriod(
            todayEpochDay = todayEpochDay,
            preferences = FinancialCyclePreferences(
                payFrequency = payFrequency,
                customStartDayOfMonth = customStartDayOfMonth,
                cycleAnchorEpochDay = cycleAnchorEpochDay
            )
        ).totalDays

    val previewVariablePool: Money?
        get() {
            val income = parsedExpectedIncome ?: return null
            val fixed = parsedFixedCommitments ?: return null
            val savings = parsedSavingsTarget ?: return null
            if (income.minorUnits <= 0L) return null
            return Money(income.minorUnits - fixed.minorUnits - savings.minorUnits)
        }

    val previewEstimatedDailyAllowance: Money?
        get() {
            val pool = previewVariablePool ?: return null
            if (pool.minorUnits <= 0L) return Money.ZERO
            val days = previewPeriodTotalDays.coerceAtLeast(1).toLong()
            return Money(pool.minorUnits / days)
        }
}

sealed interface OnboardingEvent {
    data object Completed : OnboardingEvent
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val budgetProfileRepository: BudgetProfileRepository,
    private val financialCyclePreferencesStore: FinancialCyclePreferencesStore,
    private val timeProvider: TimeProvider
) : ViewModel() {

    private val currentLocalDate: LocalDate = Instant.ofEpochMilli(timeProvider.currentTimeMillis())
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
    private val currentYearMonth: YearMonth = YearMonth.from(currentLocalDate)
    private val todayEpochDay: Long = currentLocalDate.toEpochDay()

    private val _uiState = MutableStateFlow(
        OnboardingUiState(
            isLoading = true,
            cycleAnchorEpochDay = todayEpochDay,
            todayEpochDay = todayEpochDay
        )
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<OnboardingEvent>()
    val events: SharedFlow<OnboardingEvent> = _events.asSharedFlow()

    init {
        loadInitialState()
    }

    private fun loadInitialState(locale: Locale = Locale.getDefault()) {
        viewModelScope.launch {
            val allAccounts = accountRepository.observeAllAccounts().first()
            val storedCurrency = accountRepository.observePrimaryCurrency().value
            val suggestedCurrency = suggestCurrencyForLocale(locale)
            val existingProfile = budgetProfileRepository.getEffectiveBudgetProfile(currentYearMonth)
            val cyclePrefs = financialCyclePreferencesStore.preferences.value

            val hasExistingAccounts = allAccounts.isNotEmpty()
            val initialCurrency = if (hasExistingAccounts) storedCurrency else suggestedCurrency
            val defaultAnchor = if (existingProfile != null) {
                cyclePrefs.cycleAnchorEpochDay
            } else {
                todayEpochDay
            }
            val defaultCustomDay = if (existingProfile != null) {
                cyclePrefs.customStartDayOfMonth
            } else {
                currentLocalDate.dayOfMonth
            }

            _uiState.value = OnboardingUiState(
                isLoading = false,
                isEditingExistingBudget = existingProfile != null,
                hasExistingAccounts = hasExistingAccounts,
                existingAccountCount = allAccounts.count { !it.isArchived },
                canChangeCurrency = !hasExistingAccounts,
                selectedCurrency = initialCurrency,
                localeSuggestedCurrency = suggestedCurrency,
                payFrequency = cyclePrefs.payFrequency,
                customStartDayOfMonth = defaultCustomDay,
                cycleAnchorEpochDay = defaultAnchor,
                expectedIncomeInput = existingProfile?.let {
                    formatEditableMinorUnits(it.expectedMonthlyIncomeMinorUnits, initialCurrency)
                } ?: "",
                fixedCommitmentsInput = existingProfile?.let {
                    if (it.committedFixedBillsMinorUnits > 0L) {
                        formatEditableMinorUnits(it.committedFixedBillsMinorUnits, initialCurrency)
                    } else {
                        ""
                    }
                } ?: "",
                savingsTargetInput = existingProfile?.let {
                    if (it.monthlySavingsTargetMinorUnits > 0L) {
                        formatEditableMinorUnits(it.monthlySavingsTargetMinorUnits, initialCurrency)
                    } else {
                        ""
                    }
                } ?: "",
                todayEpochDay = todayEpochDay
            )
        }
    }

    fun selectCurrency(currency: SupportedCurrency) {
        _uiState.update { state ->
            if (!state.canChangeCurrency) return@update state
            state.copy(selectedCurrency = currency, errorMessage = null)
        }
    }

    fun updateCashAccountName(name: String) {
        _uiState.update { it.copy(cashAccountName = name, errorMessage = null) }
    }

    fun updateCashOpeningBalance(input: String) {
        _uiState.update { it.copy(cashOpeningBalanceInput = input, errorMessage = null) }
    }

    fun updateBankAccountName(name: String) {
        _uiState.update { it.copy(bankAccountName = name, errorMessage = null) }
    }

    fun updateBankOpeningBalance(input: String) {
        _uiState.update { it.copy(bankOpeningBalanceInput = input, errorMessage = null) }
    }

    fun selectPayFrequency(frequency: BudgetPayFrequency) {
        _uiState.update { it.copy(payFrequency = frequency, errorMessage = null) }
    }

    fun adjustCustomStartDay(delta: Int) {
        _uiState.update { state ->
            val next = (state.customStartDayOfMonth + delta).coerceIn(1, 31)
            state.copy(customStartDayOfMonth = next, errorMessage = null)
        }
    }

    fun adjustCycleAnchorDays(deltaDays: Long) {
        _uiState.update { state ->
            state.copy(
                cycleAnchorEpochDay = state.cycleAnchorEpochDay + deltaDays,
                errorMessage = null
            )
        }
    }

    fun updateExpectedIncome(input: String) {
        _uiState.update { it.copy(expectedIncomeInput = input, errorMessage = null) }
    }

    fun updateFixedCommitments(input: String) {
        _uiState.update { it.copy(fixedCommitmentsInput = input, errorMessage = null) }
    }

    fun updateSavingsTarget(input: String) {
        _uiState.update { it.copy(savingsTargetInput = input, errorMessage = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun skipSetup() {
        viewModelScope.launch {
            financialCyclePreferencesStore.markOnboardingCompletedOrDismissed()
            _events.emit(OnboardingEvent.Completed)
        }
    }

    fun saveAndContinue() {
        val state = _uiState.value
        if (state.isSaving) return

        val currency = state.selectedCurrency

        val cashMoney = if (!state.hasExistingAccounts && state.cashOpeningBalanceInput.isNotBlank()) {
            val parsed = Money.parseDecimalInput(state.cashOpeningBalanceInput, currency)
            if (parsed == null || parsed.isNegative) {
                _uiState.update { it.copy(errorMessage = "Enter a valid non-negative Cash balance.") }
                return
            }
            parsed
        } else {
            null
        }

        val bankMoney = if (!state.hasExistingAccounts && state.bankOpeningBalanceInput.isNotBlank()) {
            val parsed = Money.parseDecimalInput(state.bankOpeningBalanceInput, currency)
            if (parsed == null || parsed.isNegative) {
                _uiState.update { it.copy(errorMessage = "Enter a valid non-negative Bank balance.") }
                return
            }
            parsed
        } else {
            null
        }

        val expectedIncome = parseOptionalNonNegativeMoney(state.expectedIncomeInput, currency)
        if (expectedIncome == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid non-negative expected income.") }
            return
        }

        val fixedCommitments = parseOptionalNonNegativeMoney(state.fixedCommitmentsInput, currency)
        if (fixedCommitments == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid non-negative fixed commitments amount.") }
            return
        }

        val savingsTarget = parseOptionalNonNegativeMoney(state.savingsTargetInput, currency)
        if (savingsTarget == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid non-negative savings target.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }

            if (state.canChangeCurrency) {
                when (val currencyResult = accountRepository.setPrimaryCurrency(currency)) {
                    is AccountActionResult.Failure -> {
                        _uiState.update {
                            it.copy(isSaving = false, errorMessage = currencyResult.error.message)
                        }
                        return@launch
                    }

                    is AccountActionResult.Success -> Unit
                }
            }

            if (cashMoney != null && cashMoney.isPositive) {
                val cashName = state.cashAccountName.trim().ifEmpty { "Cash Wallet" }
                when (
                    val res = accountRepository.createAccount(
                        name = cashName,
                        type = AccountType.CASH,
                        openingBalanceMinorUnits = cashMoney.minorUnits
                    )
                ) {
                    is AccountActionResult.Failure -> {
                        _uiState.update {
                            it.copy(isSaving = false, errorMessage = res.error.message)
                        }
                        return@launch
                    }

                    is AccountActionResult.Success -> Unit
                }
            }

            if (bankMoney != null && bankMoney.isPositive) {
                val bankName = state.bankAccountName.trim().ifEmpty { "Main Bank" }
                when (
                    val res = accountRepository.createAccount(
                        name = bankName,
                        type = AccountType.BANK,
                        openingBalanceMinorUnits = bankMoney.minorUnits
                    )
                ) {
                    is AccountActionResult.Failure -> {
                        _uiState.update {
                            it.copy(isSaving = false, errorMessage = res.error.message)
                        }
                        return@launch
                    }

                    is AccountActionResult.Success -> Unit
                }
            }

            financialCyclePreferencesStore.updateCycleSettings(
                payFrequency = state.payFrequency,
                customStartDayOfMonth = state.customStartDayOfMonth,
                cycleAnchorEpochDay = state.cycleAnchorEpochDay
            )

            val shouldPersistBudgetProfile = state.isEditingExistingBudget ||
                expectedIncome.isPositive ||
                fixedCommitments.isPositive ||
                savingsTarget.isPositive

            if (shouldPersistBudgetProfile) {
                when (
                    val profileResult = budgetProfileRepository.saveBudgetProfile(
                        yearMonth = currentYearMonth,
                        expectedMonthlyIncomeMinorUnits = expectedIncome.minorUnits,
                        committedFixedBillsMinorUnits = fixedCommitments.minorUnits,
                        monthlySavingsTargetMinorUnits = savingsTarget.minorUnits
                    )
                ) {
                    is BudgetProfileResult.Failure -> {
                        _uiState.update {
                            it.copy(isSaving = false, errorMessage = profileResult.error.message)
                        }
                        return@launch
                    }

                    is BudgetProfileResult.Success -> Unit
                }
            }

            financialCyclePreferencesStore.markOnboardingCompletedOrDismissed()
            _uiState.update { it.copy(isSaving = false) }
            _events.emit(OnboardingEvent.Completed)
        }
    }

    companion object {
        fun suggestCurrencyForLocale(locale: Locale = Locale.getDefault()): SupportedCurrency {
            val code = try {
                Currency.getInstance(locale)?.currencyCode
            } catch (_: Exception) {
                null
            }
            return SupportedCurrency.entries.firstOrNull {
                it.code.equals(code, ignoreCase = true)
            } ?: SupportedCurrency.DEFAULT
        }

        private fun parseOptionalNonNegativeMoney(
            rawInput: String,
            currency: SupportedCurrency
        ): Money? {
            if (rawInput.isBlank()) return Money.ZERO
            val parsed = Money.parseDecimalInput(rawInput, currency) ?: return null
            return if (parsed.isNegative) null else parsed
        }

        fun formatEditableMinorUnits(
            minorUnits: Long,
            currency: SupportedCurrency
        ): String {
            if (minorUnits == 0L) return "0"
            if (currency.decimalPlaces == 0) return minorUnits.toString()

            val divisor = BigInteger.TEN.pow(currency.decimalPlaces)
            val value = BigInteger.valueOf(minorUnits)
            val major = value.divide(divisor)
            val minor = value.remainder(divisor).abs().toString().padStart(currency.decimalPlaces, '0')
            return "$major.$minor"
        }
    }
}
