package com.argental.finance.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.accounting.HomeRecentTransactionItem
import com.argental.finance.domain.accounting.MonthlyPulseCalculator
import com.argental.finance.domain.accounting.MonthlyPulseSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class HomeUiState(
    val isLoading: Boolean = true,
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val currentYearMonth: YearMonth = YearMonth.now(),
    val selectedYearMonth: YearMonth = YearMonth.now(),
    val todayEpochDay: Long = 0L,
    val hasActiveAccounts: Boolean = false,
    val positionSummary: AccountPositionSummary = AccountPositionSummary(
        liquidCash = Money.ZERO,
        totalAssets = Money.ZERO,
        totalLiabilities = Money.ZERO,
        netWorth = Money.ZERO
    ),
    val monthlyPulse: MonthlyPulseSummary = MonthlyPulseSummary(
        income = Money.ZERO,
        consumption = Money.ZERO,
        netSavings = Money.ZERO,
        savingsRateBasisPoints = null,
        fixedCommitted = Money.ZERO,
        variableEssential = Money.ZERO,
        discretionary = Money.ZERO,
        unclassifiedConsumption = Money.ZERO,
        transactionCountInMonth = 0
    ),
    val latestTransactions: List<HomeRecentTransactionItem> = emptyList(),
    val errorMessage: String? = null
) {
    val isViewingCurrentMonth: Boolean
        get() = selectedYearMonth == currentYearMonth

    val canNavigateNextMonth: Boolean
        get() = selectedYearMonth.isBefore(currentYearMonth)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
    timeProvider: TimeProvider
) : ViewModel() {

    private val currentLocalDate = Instant.ofEpochMilli(timeProvider.currentTimeMillis())
        .atZone(ZoneId.systemDefault())
        .toLocalDate()

    private val currentYearMonth: YearMonth = YearMonth.from(currentLocalDate)
    private val todayEpochDay: Long = currentLocalDate.toEpochDay()

    private val _selectedYearMonth = MutableStateFlow(currentYearMonth)
    private val _errorMessage = MutableStateFlow<String?>(null)

    private val selectedMonthTransactions = _selectedYearMonth.flatMapLatest { month ->
        val startEpochDay = month.atDay(1).toEpochDay()
        val endEpochDay = month.atEndOfMonth().toEpochDay()
        transactionRepository.observeTransactionsInDateRange(startEpochDay, endEpochDay)
    }

    private val accountBundle = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeActivePositionSummary(),
        accountRepository.observeActiveAccounts(),
        accountRepository.observeAllAccounts()
    ) { currency, positionSummary, activeAccounts, allAccounts ->
        AccountSnapshotBundle(
            currency = currency,
            positionSummary = positionSummary,
            hasActiveAccounts = activeAccounts.isNotEmpty(),
            allAccounts = allAccounts
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        accountBundle,
        categoryRepository.observeAllCategories(),
        selectedMonthTransactions,
        transactionRepository.observeAllTransactions(),
        combine(_selectedYearMonth, _errorMessage) { month, err -> month to err }
    ) { accountsBundle, allCategories, monthTransactions, allTransactions, uiControls ->
        val (selectedMonth, explicitError) = uiControls
        val accountsById = accountsBundle.allAccounts.associateBy { it.id }
        val categoriesById = allCategories.associateBy { it.id }

        val pulse = MonthlyPulseCalculator.calculateMonthlyPulse(
            monthTransactions = monthTransactions,
            categoriesById = categoriesById
        )

        val latestFive = MonthlyPulseCalculator.buildLatestUnifiedTransactions(
            allTransactions = allTransactions,
            accountsById = accountsById,
            categoriesById = categoriesById,
            limit = LATEST_LIMIT
        )

        HomeUiState(
            isLoading = false,
            primaryCurrency = accountsBundle.currency,
            currentYearMonth = currentYearMonth,
            selectedYearMonth = selectedMonth,
            todayEpochDay = todayEpochDay,
            hasActiveAccounts = accountsBundle.hasActiveAccounts,
            positionSummary = accountsBundle.positionSummary,
            monthlyPulse = pulse,
            latestTransactions = latestFive,
            errorMessage = explicitError
        )
    }.catch { throwable ->
        emit(
            HomeUiState(
                isLoading = false,
                currentYearMonth = currentYearMonth,
                selectedYearMonth = _selectedYearMonth.value,
                todayEpochDay = todayEpochDay,
                errorMessage = throwable.message ?: "Unable to load dashboard data."
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(
            isLoading = true,
            currentYearMonth = currentYearMonth,
            selectedYearMonth = currentYearMonth,
            todayEpochDay = todayEpochDay
        )
    )

    fun selectPreviousMonth() {
        _selectedYearMonth.value = _selectedYearMonth.value.minusMonths(1)
    }

    fun selectNextMonth() {
        val current = _selectedYearMonth.value
        if (current.isBefore(currentYearMonth)) {
            _selectedYearMonth.value = current.plusMonths(1)
        }
    }

    fun resetToCurrentMonth() {
        _selectedYearMonth.value = currentYearMonth
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    private data class AccountSnapshotBundle(
        val currency: SupportedCurrency,
        val positionSummary: AccountPositionSummary,
        val hasActiveAccounts: Boolean,
        val allAccounts: List<com.argental.finance.data.local.entity.AccountEntity>
    )

    private companion object {
        const val LATEST_LIMIT = 5
    }
}
