package com.argental.finance.ui.screens.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.di.DefaultDispatcher
import com.argental.finance.domain.accounting.AnalyticsCalculator
import com.argental.finance.domain.accounting.AnalyticsHorizon
import com.argental.finance.domain.accounting.AnalyticsSummary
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
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

data class AnalyticsUiState(
    val isLoading: Boolean = true,
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val selectedHorizon: AnalyticsHorizon = AnalyticsHorizon.SIX_MONTHS,
    val summary: AnalyticsSummary? = null,
    val expandedExpenseCategoryIds: Set<String> = emptySet(),
    val expandedIncomeCategoryIds: Set<String> = emptySet(),
    val errorMessage: String? = null
)

@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    accountRepository: AccountRepository,
    categoryRepository: CategoryRepository,
    transactionRepository: TransactionRepository,
    private val timeProvider: TimeProvider,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _selectedHorizon = MutableStateFlow(AnalyticsHorizon.SIX_MONTHS)
    private val _focusedMonth = MutableStateFlow<YearMonth?>(null)
    private val _todayEpochDay = MutableStateFlow(computeTodayEpochDay())
    private val _expandedExpenseCategoryIds = MutableStateFlow<Set<String>>(emptySet())
    private val _expandedIncomeCategoryIds = MutableStateFlow<Set<String>>(emptySet())
    private val _errorMessage = MutableStateFlow<String?>(null)

    private val controlsBundle = combine(
        _selectedHorizon,
        _focusedMonth,
        _todayEpochDay
    ) { horizon, focusedMonth, todayEpochDay ->
        Triple(horizon, focusedMonth, todayEpochDay)
    }

    private val analyticsDataFlow = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeAllCategories(),
        transactionRepository.observeAllTransactions(),
        controlsBundle
    ) { currency, accounts, categories, transactions, (horizon, focusedMonth, todayEpochDay) ->
        val summary = AnalyticsCalculator.calculate(
            allTransactions = transactions,
            allAccounts = accounts,
            allCategories = categories,
            todayEpochDay = todayEpochDay,
            horizon = horizon,
            focusedMonth = focusedMonth
        )
        AnalyticsSnapshot(
            primaryCurrency = currency,
            selectedHorizon = horizon,
            summary = summary
        )
    }.flowOn(defaultDispatcher)

    private val uiInteractionBundle = combine(
        _expandedExpenseCategoryIds,
        _expandedIncomeCategoryIds,
        _errorMessage
    ) { expandedExpense, expandedIncome, explicitError ->
        UiInteractionState(
            expandedExpenseCategoryIds = expandedExpense,
            expandedIncomeCategoryIds = expandedIncome,
            errorMessage = explicitError
        )
    }

    val uiState: StateFlow<AnalyticsUiState> = combine(
        analyticsDataFlow,
        uiInteractionBundle
    ) { snapshot, interactions ->
        AnalyticsUiState(
            isLoading = false,
            primaryCurrency = snapshot.primaryCurrency,
            selectedHorizon = snapshot.selectedHorizon,
            summary = snapshot.summary,
            expandedExpenseCategoryIds = interactions.expandedExpenseCategoryIds,
            expandedIncomeCategoryIds = interactions.expandedIncomeCategoryIds,
            errorMessage = interactions.errorMessage
        )
    }.catch { throwable ->
        if (throwable is CancellationException) throw throwable
        emit(
            AnalyticsUiState(
                isLoading = false,
                selectedHorizon = _selectedHorizon.value,
                errorMessage = throwable.message ?: "Unable to load analytics data."
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AnalyticsUiState(isLoading = true)
    )

    fun refreshTodayIfNeeded() {
        val currentEpochDay = computeTodayEpochDay()
        if (_todayEpochDay.value != currentEpochDay) {
            _todayEpochDay.value = currentEpochDay
            val currentMonth = YearMonth.from(LocalDate.ofEpochDay(currentEpochDay))
            val oldestMonth = currentMonth.minusMonths((_selectedHorizon.value.months - 1).toLong())
            val focused = _focusedMonth.value
            if (focused != null && (focused.isBefore(oldestMonth) || focused.isAfter(currentMonth))) {
                _focusedMonth.value = null
            }
        }
    }

    fun selectHorizon(horizon: AnalyticsHorizon) {
        if (_selectedHorizon.value != horizon) {
            _selectedHorizon.value = horizon
            _focusedMonth.value = null
        }
    }

    fun selectFocusedMonth(month: YearMonth?) {
        _focusedMonth.value = if (_focusedMonth.value == month) null else month
    }

    fun toggleExpenseCategoryExpanded(categoryId: String) {
        val current = _expandedExpenseCategoryIds.value
        _expandedExpenseCategoryIds.value = if (categoryId in current) {
            current - categoryId
        } else {
            current + categoryId
        }
    }

    fun toggleIncomeCategoryExpanded(categoryId: String) {
        val current = _expandedIncomeCategoryIds.value
        _expandedIncomeCategoryIds.value = if (categoryId in current) {
            current - categoryId
        } else {
            current + categoryId
        }
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    private fun computeTodayEpochDay(): Long {
        return Instant.ofEpochMilli(timeProvider.currentTimeMillis())
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .toEpochDay()
    }

    private data class AnalyticsSnapshot(
        val primaryCurrency: SupportedCurrency,
        val selectedHorizon: AnalyticsHorizon,
        val summary: AnalyticsSummary
    )

    private data class UiInteractionState(
        val expandedExpenseCategoryIds: Set<String>,
        val expandedIncomeCategoryIds: Set<String>,
        val errorMessage: String?
    )
}
