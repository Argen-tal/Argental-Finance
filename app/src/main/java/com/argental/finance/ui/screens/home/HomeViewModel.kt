package com.argental.finance.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.BudgetProfileEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.BudgetProfileRepository
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.FinancialCyclePreferences
import com.argental.finance.data.repository.FinancialCyclePreferencesStore
import com.argental.finance.data.repository.TransactionRepository
import com.argental.finance.di.DefaultDispatcher
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.accounting.HomeRecentTransactionItem
import com.argental.finance.domain.accounting.MonthlyPulseCalculator
import com.argental.finance.domain.accounting.MonthlyPulseSummary
import com.argental.finance.domain.accounting.SafeDailySpendCalculator
import com.argental.finance.domain.accounting.SafeDailySpendResult
import com.argental.finance.domain.accounting.SafeDailySpendUnavailableReason
import com.argental.finance.domain.model.BudgetPayFrequency
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    val shouldLaunchFirstTimeOnboarding: Boolean = false,
    val safeDailySpend: SafeDailySpendResult = SafeDailySpendResult.Unavailable(
        period = SafeDailySpendCalculator.resolvePeriod(
            todayEpochDay = 0L,
            preferences = FinancialCyclePreferences(payFrequency = BudgetPayFrequency.MONTHLY_CALENDAR)
        ),
        reason = SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE
    ),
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
    budgetProfileRepository: BudgetProfileRepository,
    financialCyclePreferencesStore: FinancialCyclePreferencesStore,
    timeProvider: TimeProvider,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher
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

    private val activePeriodTransactions = financialCyclePreferencesStore.preferences
        .map { prefs -> SafeDailySpendCalculator.resolvePeriod(todayEpochDay, prefs) }
        .flatMapLatest { period ->
            transactionRepository.observeTransactionsInDateRange(
                startEpochDay = period.startEpochDay,
                endEpochDay = period.endEpochDay
            )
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
            hasAnyAccounts = allAccounts.isNotEmpty(),
            allAccounts = allAccounts
        )
    }

    private val budgetBundle = combine(
        financialCyclePreferencesStore.preferences,
        budgetProfileRepository.observeEffectiveBudgetProfile(currentYearMonth),
        activePeriodTransactions
    ) { cyclePrefs, budgetProfile, periodTransactions ->
        BudgetSnapshotBundle(
            cyclePreferences = cyclePrefs,
            budgetProfile = budgetProfile,
            periodTransactions = periodTransactions
        )
    }

    private val monthlyPulseFlow = combine(
        _selectedYearMonth,
        selectedMonthTransactions,
        categoryRepository.observeAllCategories()
    ) { selectedMonth, monthTransactions, allCategories ->
        val categoriesById = allCategories.associateBy { it.id }
        val pulse = MonthlyPulseCalculator.calculateMonthlyPulse(
            monthTransactions = monthTransactions,
            categoriesById = categoriesById
        )
        MonthlyPulseSnapshot(
            selectedYearMonth = selectedMonth,
            monthlyPulse = pulse
        )
    }.flowOn(defaultDispatcher)

    private val latestFiveFlow = combine(
        transactionRepository.observeAllTransactions(),
        accountRepository.observeAllAccounts(),
        categoryRepository.observeAllCategories()
    ) { allTransactions, allAccounts, allCategories ->
        val accountsById = allAccounts.associateBy { it.id }
        val categoriesById = allCategories.associateBy { it.id }
        MonthlyPulseCalculator.buildLatestUnifiedTransactions(
            allTransactions = allTransactions,
            accountsById = accountsById,
            categoriesById = categoriesById,
            limit = LATEST_LIMIT
        )
    }.flowOn(defaultDispatcher)

    private val safeDailySpendFlow = combine(
        accountBundle,
        categoryRepository.observeAllCategories(),
        budgetBundle
    ) { accountsBundle, allCategories, budgetSnapshot ->
        val categoriesById = allCategories.associateBy { it.id }
        val safeDailySpend = SafeDailySpendCalculator.calculate(
            budgetProfile = budgetSnapshot.budgetProfile,
            cyclePreferences = budgetSnapshot.cyclePreferences,
            todayEpochDay = todayEpochDay,
            periodTransactions = budgetSnapshot.periodTransactions,
            categoriesById = categoriesById
        )

        // Existing users with accounts go straight to Home without forced onboarding.
        val shouldLaunchOnboarding = !accountsBundle.hasAnyAccounts &&
            budgetSnapshot.budgetProfile == null &&
            !budgetSnapshot.cyclePreferences.onboardingCompletedOrDismissed

        DailyPositionSnapshot(
            accountBundle = accountsBundle,
            safeDailySpend = safeDailySpend,
            shouldLaunchOnboarding = shouldLaunchOnboarding
        )
    }.flowOn(defaultDispatcher)

    val uiState: StateFlow<HomeUiState> = combine(
        monthlyPulseFlow,
        latestFiveFlow,
        safeDailySpendFlow,
        _errorMessage
    ) { pulseSnapshot, latestFive, dailySnapshot, explicitError ->
        val accountsBundle = dailySnapshot.accountBundle
        HomeUiState(
            isLoading = false,
            primaryCurrency = accountsBundle.currency,
            currentYearMonth = currentYearMonth,
            selectedYearMonth = pulseSnapshot.selectedYearMonth,
            todayEpochDay = todayEpochDay,
            hasActiveAccounts = accountsBundle.hasActiveAccounts,
            shouldLaunchFirstTimeOnboarding = dailySnapshot.shouldLaunchOnboarding,
            safeDailySpend = dailySnapshot.safeDailySpend,
            positionSummary = accountsBundle.positionSummary,
            monthlyPulse = pulseSnapshot.monthlyPulse,
            latestTransactions = latestFive,
            errorMessage = explicitError
        )
    }.catch { throwable ->
        if (throwable is CancellationException) throw throwable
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
            todayEpochDay = todayEpochDay,
            safeDailySpend = SafeDailySpendResult.Unavailable(
                period = SafeDailySpendCalculator.resolvePeriod(
                    todayEpochDay = todayEpochDay,
                    preferences = financialCyclePreferencesStore.preferences.value
                ),
                reason = SafeDailySpendUnavailableReason.NO_BUDGET_PROFILE
            )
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
        val hasAnyAccounts: Boolean,
        val allAccounts: List<AccountEntity>
    )

    private data class BudgetSnapshotBundle(
        val cyclePreferences: FinancialCyclePreferences,
        val budgetProfile: BudgetProfileEntity?,
        val periodTransactions: List<TransactionEntity>
    )

    private data class MonthlyPulseSnapshot(
        val selectedYearMonth: YearMonth,
        val monthlyPulse: MonthlyPulseSummary
    )

    private data class DailyPositionSnapshot(
        val accountBundle: AccountSnapshotBundle,
        val safeDailySpend: SafeDailySpendResult,
        val shouldLaunchOnboarding: Boolean
    )

    private companion object {
        const val LATEST_LIMIT = 5
    }
}lue = _selectedYearMonth.value.minusMonths(1)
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
        val hasAnyAccounts: Boolean,
        val allAccounts: List<AccountEntity>
    )

    private data class BudgetSnapshotBundle(
        val cyclePreferences: FinancialCyclePreferences,
        val budgetProfile: BudgetProfileEntity?,
        val periodTransactions: List<TransactionEntity>
    )

    private data class TransactionControlBundle(
        val monthTransactions: List<TransactionEntity>,
        val allTransactions: List<TransactionEntity>,
        val selectedYearMonth: YearMonth,
        val errorMessage: String?
    )

    private companion object {
        const val LATEST_LIMIT = 5
    }
}
