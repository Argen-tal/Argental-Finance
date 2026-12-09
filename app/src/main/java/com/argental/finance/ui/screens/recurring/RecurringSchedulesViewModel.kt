package com.argental.finance.ui.screens.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.core.time.TimeProvider
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.data.local.entity.TransactionEntity
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.data.repository.RecurringScheduleDraft
import com.argental.finance.data.repository.RecurringScheduleRepository
import com.argental.finance.data.repository.RecurringScheduleResult
import com.argental.finance.di.DefaultDispatcher
import com.argental.finance.domain.accounting.AccountingError
import com.argental.finance.domain.accounting.CommitmentDueBucket
import com.argental.finance.domain.accounting.CommitmentDueEvaluation
import com.argental.finance.domain.accounting.RecurrenceScheduler
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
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

enum class CommitmentFilterTab(val label: String) {
    ALL("All"),
    DUE("Due & Overdue"),
    UPCOMING("Upcoming"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    INACTIVE("Inactive")
}

data class RecurringCommitmentItem(
    val schedule: RecurringScheduleEntity,
    val evaluation: CommitmentDueEvaluation,
    val sourceAccount: AccountEntity?,
    val destinationAccount: AccountEntity?,
    val category: CategoryEntity?,
    val parentCategory: CategoryEntity?,
    val confirmedPaymentsCount: Int,
    val lastConfirmedAmount: Money?
) {
    val categoryDisplayPath: String?
        get() = when {
            category == null -> null
            parentCategory != null && parentCategory.id != category.id ->
                "${parentCategory.name} • ${category.name}"
            else -> category.name
        }

    val economicClassification: EconomicClassification?
        get() = if (schedule.flowType == FlowType.EXPENSE) {
            category?.economicClassification
        } else {
            null
        }

    val hasArchivedReference: Boolean
        get() = sourceAccount?.isArchived == true ||
            destinationAccount?.isArchived == true ||
            category?.isArchived == true

    val canDeletePermanently: Boolean
        get() = evaluation.effectiveStatus == RecurringScheduleStatus.INACTIVE &&
            confirmedPaymentsCount == 0
}

data class ConfirmedCommitmentPaymentItem(
    val transaction: TransactionEntity,
    val scheduleTitle: String,
    val scheduleExists: Boolean,
    val sourceAccountName: String,
    val destinationAccountName: String?,
    val categoryDisplayPath: String?
)

sealed interface RecurringDialogState {
    data object None : RecurringDialogState

    data class CreateOrEdit(
        val editingScheduleId: String? = null,
        val title: String = "",
        val flowType: FlowType = FlowType.EXPENSE,
        val amountInput: String = "",
        val sourceAccountId: String? = null,
        val destinationAccountId: String? = null,
        val categoryId: String? = null,
        val frequency: RecurrenceFrequency = RecurrenceFrequency.MONTHLY,
        val dueDateEpochDay: Long = 0L,
        val note: String = "",
        val errorMessage: String? = null,
        val isSubmitting: Boolean = false
    ) : RecurringDialogState

    data class Detail(val scheduleId: String) : RecurringDialogState

    data class ConfirmPayment(
        val scheduleId: String,
        val expectedDueEpochDay: Long,
        val title: String,
        val flowType: FlowType,
        val frequency: RecurrenceFrequency,
        val sourceAccountLabel: String,
        val destinationAccountLabel: String?,
        val categoryLabel: String?,
        val scheduledAmountMinorUnits: Long,
        val actualAmountInput: String,
        val actualPaymentEpochDay: Long,
        val note: String,
        val errorMessage: String? = null,
        val isSubmitting: Boolean = false
    ) : RecurringDialogState

    data class ConfirmDeactivate(
        val scheduleId: String,
        val title: String
    ) : RecurringDialogState

    data class ConfirmReactivate(
        val scheduleId: String,
        val title: String,
        val nextDueEpochDay: Long,
        val isSubmitting: Boolean = false,
        val errorMessage: String? = null
    ) : RecurringDialogState

    data class ConfirmPermanentDelete(
        val scheduleId: String,
        val title: String,
        val isSubmitting: Boolean = false,
        val errorMessage: String? = null
    ) : RecurringDialogState
}

data class RecurringSchedulesUiState(
    val isLoading: Boolean = true,
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val todayEpochDay: Long = 0L,
    val selectedTab: CommitmentFilterTab = CommitmentFilterTab.ALL,
    val allAccounts: List<AccountEntity> = emptyList(),
    val activeExpenseGroups: List<CategoryGroup> = emptyList(),
    val activeIncomeGroups: List<CategoryGroup> = emptyList(),
    val allCommitments: List<RecurringCommitmentItem> = emptyList(),
    val overdueCommitments: List<RecurringCommitmentItem> = emptyList(),
    val dueTodayCommitments: List<RecurringCommitmentItem> = emptyList(),
    val upcomingCommitments: List<RecurringCommitmentItem> = emptyList(),
    val pausedCommitments: List<RecurringCommitmentItem> = emptyList(),
    val inactiveCommitments: List<RecurringCommitmentItem> = emptyList(),
    val completedPayments: List<ConfirmedCommitmentPaymentItem> = emptyList(),
    val dialogState: RecurringDialogState = RecurringDialogState.None,
    val feedbackMessage: String? = null
) {
    val dueOrOverdueCount: Int
        get() = overdueCommitments.size + dueTodayCommitments.size

    fun findCommitment(scheduleId: String): RecurringCommitmentItem? {
        return allCommitments.firstOrNull { it.schedule.id == scheduleId }
    }

    fun paymentsForSchedule(scheduleId: String): List<ConfirmedCommitmentPaymentItem> {
        return completedPayments.filter { it.transaction.recurringScheduleId == scheduleId }
    }
}

@HiltViewModel
class RecurringSchedulesViewModel @Inject constructor(
    private val recurringScheduleRepository: RecurringScheduleRepository,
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
    private val _selectedTab = MutableStateFlow(CommitmentFilterTab.ALL)
    private val _dialogState = MutableStateFlow<RecurringDialogState>(RecurringDialogState.None)
    private val _feedbackMessage = MutableStateFlow<String?>(null)

    private var appliedInitialConfirmScheduleId: String? = null

    private val categoriesBundleFlow = combine(
        categoryRepository.observeAllCategories(),
        categoryRepository.observeCategoryGroups(FlowType.EXPENSE, includeArchived = false),
        categoryRepository.observeCategoryGroups(FlowType.INCOME, includeArchived = false)
    ) { allCategories, expenseGroups, incomeGroups ->
        Triple(allCategories, expenseGroups, incomeGroups)
    }

    private val dataSnapshotFlow = combine(
        accountRepository.observePrimaryCurrency(),
        accountRepository.observeAllAccounts(),
        categoriesBundleFlow,
        recurringScheduleRepository.observeAllSchedules(),
        recurringScheduleRepository.observeConfirmedPayments(),
        _todayEpochDay
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val currency = values[0] as SupportedCurrency
        @Suppress("UNCHECKED_CAST")
        val allAccounts = values[1] as List<AccountEntity>
        @Suppress("UNCHECKED_CAST")
        val categoriesTuple = values[2] as Triple<List<CategoryEntity>, List<CategoryGroup>, List<CategoryGroup>>
        @Suppress("UNCHECKED_CAST")
        val schedules = values[3] as List<RecurringScheduleEntity>
        @Suppress("UNCHECKED_CAST")
        val confirmedTxs = values[4] as List<TransactionEntity>
        val today = values[5] as Long

        val (allCategories, expenseGroups, incomeGroups) = categoriesTuple
        val accountsById = allAccounts.associateBy { it.id }
        val categoriesById = allCategories.associateBy { it.id }
        val schedulesById = schedules.associateBy { it.id }

        val paymentsBySchedule = confirmedTxs
            .filter { it.recurringScheduleId != null }
            .groupBy { it.recurringScheduleId!! }

        val commitments = schedules.map { schedule ->
            val evaluation = RecurrenceScheduler.evaluate(schedule, today)
            val sourceAcc = accountsById[schedule.sourceAccountId]
            val destAcc = schedule.destinationAccountId?.let { accountsById[it] }
            val cat = schedule.categoryId?.let { categoriesById[it] }
            val parentCat = cat?.parentCategoryId?.let { categoriesById[it] }
            val schedulePayments = paymentsBySchedule[schedule.id].orEmpty()
            val latestPayment = schedulePayments.firstOrNull()

            RecurringCommitmentItem(
                schedule = schedule,
                evaluation = evaluation,
                sourceAccount = sourceAcc,
                destinationAccount = destAcc,
                category = cat,
                parentCategory = parentCat,
                confirmedPaymentsCount = schedulePayments.size,
                lastConfirmedAmount = latestPayment?.let { Money(it.amountMinorUnits) }
            )
        }

        val completedPayments = confirmedTxs.map { tx ->
            val schedule = tx.recurringScheduleId?.let { schedulesById[it] }
            val sourceAcc = accountsById[tx.sourceAccountId]
            val destAcc = tx.destinationAccountId?.let { accountsById[it] }
            val cat = tx.categoryId?.let { categoriesById[it] }
            val parentCat = cat?.parentCategoryId?.let { categoriesById[it] }
            val catPath = when {
                cat == null -> null
                parentCat != null && parentCat.id != cat.id -> "${parentCat.name} • ${cat.name}"
                else -> cat.name
            }
            ConfirmedCommitmentPaymentItem(
                transaction = tx,
                scheduleTitle = schedule?.title ?: tx.note.ifBlank { "Recurring Payment" },
                scheduleExists = schedule != null,
                sourceAccountName = sourceAcc?.name ?: "Unknown Account",
                destinationAccountName = destAcc?.name,
                categoryDisplayPath = catPath
            )
        }

        val sortedAccounts = allAccounts.sortedWith(
            compareBy<AccountEntity> { it.isArchived }.thenBy { it.name }
        )

        RecurringDataSnapshot(
            primaryCurrency = currency,
            todayEpochDay = today,
            allAccounts = sortedAccounts,
            activeExpenseGroups = expenseGroups,
            activeIncomeGroups = incomeGroups,
            commitments = commitments,
            completedPayments = completedPayments
        )
    }.flowOn(defaultDispatcher)

    private val controlsFlow = combine(
        _selectedTab,
        _dialogState,
        _feedbackMessage
    ) { tab, dialog, feedback ->
        Triple(tab, dialog, feedback)
    }

    val uiState: StateFlow<RecurringSchedulesUiState> = combine(
        dataSnapshotFlow,
        controlsFlow
    ) { snapshot, (tab, dialog, feedback) ->
        val overdue = snapshot.commitments
            .filter { it.evaluation.bucket == CommitmentDueBucket.OVERDUE }
            .sortedBy { it.schedule.nextDueEpochDay }
        val dueToday = snapshot.commitments
            .filter { it.evaluation.bucket == CommitmentDueBucket.DUE_TODAY }
            .sortedBy { it.schedule.title.lowercase() }
        val upcoming = snapshot.commitments
            .filter { it.evaluation.bucket == CommitmentDueBucket.UPCOMING }
            .sortedBy { it.schedule.nextDueEpochDay }
        val paused = snapshot.commitments
            .filter { it.evaluation.bucket == CommitmentDueBucket.PAUSED }
            .sortedBy { it.schedule.title.lowercase() }
        val inactive = snapshot.commitments
            .filter { it.evaluation.bucket == CommitmentDueBucket.INACTIVE }
            .sortedBy { it.schedule.title.lowercase() }

        RecurringSchedulesUiState(
            isLoading = false,
            primaryCurrency = snapshot.primaryCurrency,
            todayEpochDay = snapshot.todayEpochDay,
            selectedTab = tab,
            allAccounts = snapshot.allAccounts,
            activeExpenseGroups = snapshot.activeExpenseGroups,
            activeIncomeGroups = snapshot.activeIncomeGroups,
            allCommitments = snapshot.commitments,
            overdueCommitments = overdue,
            dueTodayCommitments = dueToday,
            upcomingCommitments = upcoming,
            pausedCommitments = paused,
            inactiveCommitments = inactive,
            completedPayments = snapshot.completedPayments,
            dialogState = dialog,
            feedbackMessage = feedback
        )
    }.catch { throwable ->
        if (throwable is CancellationException) throw throwable
        emit(
            RecurringSchedulesUiState(
                isLoading = false,
                todayEpochDay = _todayEpochDay.value,
                feedbackMessage = throwable.message ?: "Unable to load recurring schedules."
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RecurringSchedulesUiState(
            isLoading = true,
            todayEpochDay = _todayEpochDay.value
        )
    )

    init {
        viewModelScope.launch {
            try {
                categoryRepository.ensureDefaultCategoriesSeeded()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _feedbackMessage.value = t.message ?: "Unable to initialize categories."
            }
        }
    }

    fun applyInitialConfirmScheduleId(scheduleId: String?) {
        if (scheduleId.isNullOrBlank()) return
        if (appliedInitialConfirmScheduleId == scheduleId) return
        val item = uiState.value.findCommitment(scheduleId) ?: return
        appliedInitialConfirmScheduleId = scheduleId
        if (item.evaluation.isActionableForConfirmation) {
            openConfirmPayment(item)
        } else {
            openDetail(item)
        }
    }

    fun refreshTodayIfNeeded() {
        val current = computeTodayEpochDay()
        if (_todayEpochDay.value != current) {
            _todayEpochDay.value = current
        }
    }

    fun selectTab(tab: CommitmentFilterTab) {
        _selectedTab.value = tab
    }

    fun openCreateDialog() {
        val state = uiState.value
        val defaultFlow = FlowType.EXPENSE
        val defaultSourceId = defaultSourceAccountFor(defaultFlow, state.allAccounts)
        val defaultCategoryId = defaultCategoryFor(
            flowType = defaultFlow,
            expenseGroups = state.activeExpenseGroups,
            incomeGroups = state.activeIncomeGroups
        )
        _dialogState.value = RecurringDialogState.CreateOrEdit(
            editingScheduleId = null,
            title = "",
            flowType = defaultFlow,
            amountInput = "",
            sourceAccountId = defaultSourceId,
            destinationAccountId = null,
            categoryId = defaultCategoryId,
            frequency = RecurrenceFrequency.MONTHLY,
            dueDateEpochDay = computeTodayEpochDay(),
            note = ""
        )
    }

    fun openEditDialog(item: RecurringCommitmentItem) {
        if (item.evaluation.effectiveStatus == RecurringScheduleStatus.INACTIVE) {
            _feedbackMessage.value = "Inactive commitments cannot be edited."
            return
        }
        val state = uiState.value
        val schedule = item.schedule
        _dialogState.value = RecurringDialogState.CreateOrEdit(
            editingScheduleId = schedule.id,
            title = schedule.title,
            flowType = schedule.flowType,
            amountInput = formatPlainAmount(schedule.amountMinorUnits, state.primaryCurrency),
            sourceAccountId = schedule.sourceAccountId,
            destinationAccountId = schedule.destinationAccountId,
            categoryId = schedule.categoryId,
            frequency = schedule.frequency,
            dueDateEpochDay = schedule.nextDueEpochDay,
            note = schedule.note
        )
    }

    fun updateFormTitle(title: String) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(title = title, errorMessage = null)
    }

    fun updateFormFlowType(flowType: FlowType) {
        if (flowType == FlowType.RECONCILIATION_ADJUSTMENT) return
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        if (current.flowType == flowType) return

        val state = uiState.value
        val nextSourceId = defaultSourceAccountFor(flowType, state.allAccounts)
        val nextDestId = defaultDestinationAccountFor(
            flowType = flowType,
            allAccounts = state.allAccounts,
            selectedSourceId = nextSourceId
        )
        val nextCategoryId = defaultCategoryFor(
            flowType = flowType,
            expenseGroups = state.activeExpenseGroups,
            incomeGroups = state.activeIncomeGroups
        )

        _dialogState.value = current.copy(
            flowType = flowType,
            sourceAccountId = nextSourceId,
            destinationAccountId = nextDestId,
            categoryId = nextCategoryId,
            errorMessage = null
        )
    }

    fun updateFormAmount(input: String) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(amountInput = input, errorMessage = null)
    }

    fun updateFormSourceAccount(accountId: String) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        val nextDest = if (current.flowType == FlowType.INTERNAL_TRANSFER &&
            current.destinationAccountId == accountId
        ) {
            defaultDestinationAccountFor(
                flowType = current.flowType,
                allAccounts = uiState.value.allAccounts,
                selectedSourceId = accountId
            )
        } else {
            current.destinationAccountId
        }
        _dialogState.value = current.copy(
            sourceAccountId = accountId,
            destinationAccountId = nextDest,
            errorMessage = null
        )
    }

    fun updateFormDestinationAccount(accountId: String) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(destinationAccountId = accountId, errorMessage = null)
    }

    fun updateFormCategory(categoryId: String) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(categoryId = categoryId, errorMessage = null)
    }

    fun updateFormFrequency(frequency: RecurrenceFrequency) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(frequency = frequency, errorMessage = null)
    }

    fun updateFormDueDate(epochDay: Long) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(dueDateEpochDay = epochDay, errorMessage = null)
    }

    fun updateFormNote(note: String) {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        _dialogState.value = current.copy(note = note, errorMessage = null)
    }

    fun submitCreateOrEdit() {
        val current = _dialogState.value as? RecurringDialogState.CreateOrEdit ?: return
        if (current.isSubmitting) return

        val currency = uiState.value.primaryCurrency
        val parsedAmount = Money.parseDecimalInput(current.amountInput, currency)
        if (parsedAmount == null || !parsedAmount.isPositive) {
            _dialogState.value = current.copy(
                errorMessage = "Enter a valid amount greater than zero (up to ${currency.decimalPlaces} decimal places)."
            )
            return
        }
        val sourceId = current.sourceAccountId
        if (sourceId.isNullOrBlank()) {
            _dialogState.value = current.copy(errorMessage = "Select an active account.")
            return
        }

        val draft = RecurringScheduleDraft(
            title = current.title,
            flowType = current.flowType,
            amountMinorUnits = parsedAmount.minorUnits,
            sourceAccountId = sourceId,
            destinationAccountId = current.destinationAccountId,
            categoryId = current.categoryId,
            frequency = current.frequency,
            nextDueEpochDay = current.dueDateEpochDay,
            note = current.note
        )

        _dialogState.value = current.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val result = if (current.editingScheduleId == null) {
                    recurringScheduleRepository.createSchedule(draft)
                } else {
                    recurringScheduleRepository.updateSchedule(current.editingScheduleId, draft)
                }
                when (result) {
                    is RecurringScheduleResult.Success -> {
                        _dialogState.value = RecurringDialogState.None
                        _feedbackMessage.value = if (current.editingScheduleId == null) {
                            "Commitment \"${result.value.title}\" scheduled."
                        } else {
                            "Commitment \"${result.value.title}\" updated."
                        }
                    }
                    is RecurringScheduleResult.Failure -> {
                        _dialogState.value = current.copy(
                            isSubmitting = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = t.message ?: "Failed to save commitment."
                )
            }
        }
    }

    fun openDetail(item: RecurringCommitmentItem) {
        _dialogState.value = RecurringDialogState.Detail(scheduleId = item.schedule.id)
    }

    fun openConfirmPayment(item: RecurringCommitmentItem) {
        if (!item.evaluation.isActionableForConfirmation) {
            _feedbackMessage.value = when (item.evaluation.effectiveStatus) {
                RecurringScheduleStatus.PAUSED ->
                    "This schedule is paused. Resume it before confirming payment."
                RecurringScheduleStatus.INACTIVE ->
                    "This schedule is inactive and cannot be confirmed."
                RecurringScheduleStatus.ACTIVE -> "Unable to confirm payment."
            }
            return
        }

        val state = uiState.value
        val today = computeTodayEpochDay()
        if (_todayEpochDay.value != today) {
            _todayEpochDay.value = today
        }
        val schedule = item.schedule
        val sourceName = item.sourceAccount?.let { acc ->
            if (acc.isArchived) "${acc.name} (Archived)" else acc.name
        } ?: "Unknown Account"
        val destName = item.destinationAccount?.let { acc ->
            if (acc.isArchived) "${acc.name} (Archived)" else acc.name
        }

        _dialogState.value = RecurringDialogState.ConfirmPayment(
            scheduleId = schedule.id,
            expectedDueEpochDay = schedule.nextDueEpochDay,
            title = schedule.title,
            flowType = schedule.flowType,
            frequency = schedule.frequency,
            sourceAccountLabel = sourceName,
            destinationAccountLabel = destName,
            categoryLabel = item.categoryDisplayPath,
            scheduledAmountMinorUnits = schedule.amountMinorUnits,
            actualAmountInput = formatPlainAmount(schedule.amountMinorUnits, state.primaryCurrency),
            actualPaymentEpochDay = today,
            note = schedule.note.ifBlank { schedule.title }
        )
    }

    fun updateConfirmAmount(input: String) {
        val current = _dialogState.value as? RecurringDialogState.ConfirmPayment ?: return
        _dialogState.value = current.copy(actualAmountInput = input, errorMessage = null)
    }

    fun updateConfirmDate(epochDay: Long) {
        val current = _dialogState.value as? RecurringDialogState.ConfirmPayment ?: return
        val maxEpochDay = computeTodayEpochDay()
        if (_todayEpochDay.value != maxEpochDay) {
            _todayEpochDay.value = maxEpochDay
        }
        if (epochDay > maxEpochDay) {
            _dialogState.value = current.copy(errorMessage = AccountingError.FutureDateNotAllowed.message)
            return
        }
        _dialogState.value = current.copy(actualPaymentEpochDay = epochDay, errorMessage = null)
    }

    fun updateConfirmNote(note: String) {
        val current = _dialogState.value as? RecurringDialogState.ConfirmPayment ?: return
        _dialogState.value = current.copy(note = note, errorMessage = null)
    }

    fun submitConfirmPayment() {
        val current = _dialogState.value as? RecurringDialogState.ConfirmPayment ?: return
        if (current.isSubmitting) return

        val currency = uiState.value.primaryCurrency
        val parsedAmount = Money.parseDecimalInput(current.actualAmountInput, currency)
        if (parsedAmount == null || !parsedAmount.isPositive) {
            _dialogState.value = current.copy(
                errorMessage = "Enter a valid payment amount greater than zero."
            )
            return
        }
        val maxDay = computeTodayEpochDay()
        if (current.actualPaymentEpochDay > maxDay) {
            _dialogState.value = current.copy(errorMessage = AccountingError.FutureDateNotAllowed.message)
            return
        }

        _dialogState.value = current.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            try {
                when (
                    val result = recurringScheduleRepository.confirmPayment(
                        scheduleId = current.scheduleId,
                        expectedDueEpochDay = current.expectedDueEpochDay,
                        actualAmountMinorUnits = parsedAmount.minorUnits,
                        actualPaymentEpochDay = current.actualPaymentEpochDay,
                        noteOverride = current.note
                    )
                ) {
                    is RecurringScheduleResult.Success -> {
                        _dialogState.value = RecurringDialogState.None
                        val formatted = MoneyFormatter.format(parsedAmount, currency)
                        _feedbackMessage.value =
                            "Payment confirmed ($formatted) and posted to ledger for \"${current.title}\"."
                    }
                    is RecurringScheduleResult.Failure -> {
                        _dialogState.value = current.copy(
                            isSubmitting = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = t.message ?: "Failed to confirm payment."
                )
            }
        }
    }

    fun pauseSchedule(scheduleId: String) {
        viewModelScope.launch {
            when (val result = recurringScheduleRepository.pauseSchedule(scheduleId)) {
                is RecurringScheduleResult.Success -> {
                    if ((_dialogState.value as? RecurringDialogState.Detail)?.scheduleId == scheduleId) {
                        _dialogState.value = RecurringDialogState.None
                    }
                    _feedbackMessage.value = "\"${result.value.title}\" paused."
                }
                is RecurringScheduleResult.Failure -> {
                    _feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun resumeSchedule(scheduleId: String) {
        viewModelScope.launch {
            when (val result = recurringScheduleRepository.resumeSchedule(scheduleId)) {
                is RecurringScheduleResult.Success -> {
                    if ((_dialogState.value as? RecurringDialogState.Detail)?.scheduleId == scheduleId) {
                        _dialogState.value = RecurringDialogState.None
                    }
                    _feedbackMessage.value = "\"${result.value.title}\" resumed."
                }
                is RecurringScheduleResult.Failure -> {
                    _feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun requestDeactivate(item: RecurringCommitmentItem) {
        if (item.evaluation.effectiveStatus == RecurringScheduleStatus.INACTIVE) return
        _dialogState.value = RecurringDialogState.ConfirmDeactivate(
            scheduleId = item.schedule.id,
            title = item.schedule.title
        )
    }

    fun confirmDeactivate() {
        val current = _dialogState.value as? RecurringDialogState.ConfirmDeactivate ?: return
        viewModelScope.launch {
            when (val result = recurringScheduleRepository.deactivateSchedule(current.scheduleId)) {
                is RecurringScheduleResult.Success -> {
                    _dialogState.value = RecurringDialogState.None
                    _feedbackMessage.value =
                        "\"${result.value.title}\" deactivated. Historical payment records remain preserved."
                }
                is RecurringScheduleResult.Failure -> {
                    _dialogState.value = RecurringDialogState.None
                    _feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun requestReactivate(item: RecurringCommitmentItem) {
        if (item.evaluation.effectiveStatus != RecurringScheduleStatus.INACTIVE) {
            _feedbackMessage.value = "Only inactive commitments can be reactivated."
            return
        }
        _dialogState.value = RecurringDialogState.ConfirmReactivate(
            scheduleId = item.schedule.id,
            title = item.schedule.title,
            nextDueEpochDay = item.schedule.nextDueEpochDay
        )
    }

    fun confirmReactivate() {
        val current = _dialogState.value as? RecurringDialogState.ConfirmReactivate ?: return
        if (current.isSubmitting) return

        _dialogState.value = current.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            try {
                when (val result = recurringScheduleRepository.reactivateSchedule(current.scheduleId)) {
                    is RecurringScheduleResult.Success -> {
                        _dialogState.value = RecurringDialogState.None
                        _feedbackMessage.value =
                            "\"${result.value.title}\" reactivated."
                    }
                    is RecurringScheduleResult.Failure -> {
                        _dialogState.value = current.copy(
                            isSubmitting = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = t.message ?: "Failed to reactivate commitment."
                )
            }
        }
    }

    fun requestPermanentDelete(item: RecurringCommitmentItem) {
        if (item.evaluation.effectiveStatus != RecurringScheduleStatus.INACTIVE) {
            _feedbackMessage.value =
                "Only inactive commitments can be permanently deleted. Deactivate the commitment first."
            return
        }
        if (!item.canDeletePermanently) {
            _feedbackMessage.value =
                "\"${item.schedule.title}\" has ${item.confirmedPaymentsCount} confirmed payment(s) and cannot be permanently deleted."
            return
        }
        _dialogState.value = RecurringDialogState.ConfirmPermanentDelete(
            scheduleId = item.schedule.id,
            title = item.schedule.title
        )
    }

    fun confirmPermanentDelete() {
        val current = _dialogState.value as? RecurringDialogState.ConfirmPermanentDelete ?: return
        if (current.isSubmitting) return

        _dialogState.value = current.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            try {
                when (
                    val result = recurringScheduleRepository.deleteInactiveSchedule(current.scheduleId)
                ) {
                    is RecurringScheduleResult.Success -> {
                        _dialogState.value = RecurringDialogState.None
                        _feedbackMessage.value = "\"${current.title}\" permanently deleted."
                    }
                    is RecurringScheduleResult.Failure -> {
                        _dialogState.value = current.copy(
                            isSubmitting = false,
                            errorMessage = result.error.message
                        )
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _dialogState.value = current.copy(
                    isSubmitting = false,
                    errorMessage = t.message ?: "Failed to delete commitment."
                )
            }
        }
    }

    fun dismissDialog() {
        _dialogState.value = RecurringDialogState.None
    }

    fun dismissFeedback() {
        _feedbackMessage.value = null
    }

    private fun defaultSourceAccountFor(
        flowType: FlowType,
        allAccounts: List<AccountEntity>
    ): String? {
        val active = allAccounts.filter { !it.isArchived }
        return when (flowType) {
            FlowType.EXPENSE -> active.firstOrNull { it.type != AccountType.DEBT_LIABILITY }?.id
            FlowType.INCOME,
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> active.firstOrNull { it.type.isAsset }?.id
            FlowType.INTERNAL_TRANSFER -> active.firstOrNull { it.type.isLiquidCash }?.id
            FlowType.RECONCILIATION_ADJUSTMENT -> null
        }
    }

    private fun defaultDestinationAccountFor(
        flowType: FlowType,
        allAccounts: List<AccountEntity>,
        selectedSourceId: String?
    ): String? {
        val active = allAccounts.filter { !it.isArchived }
        return when (flowType) {
            FlowType.INTERNAL_TRANSFER ->
                active.firstOrNull { it.type.isLiquidCash && it.id != selectedSourceId }?.id
            FlowType.DEBT_PRINCIPAL_REPAYMENT ->
                active.firstOrNull { it.type.isLiability }?.id
            else -> null
        }
    }

    private fun defaultCategoryFor(
        flowType: FlowType,
        expenseGroups: List<CategoryGroup>,
        incomeGroups: List<CategoryGroup>
    ): String? {
        val groups = when (flowType) {
            FlowType.EXPENSE -> expenseGroups
            FlowType.INCOME -> incomeGroups
            else -> return null
        }
        for (group in groups) {
            if (group.subcategories.isNotEmpty()) {
                val nonSystem = group.subcategories.firstOrNull { !it.isSystem }
                return (nonSystem ?: group.subcategories.first()).id
            }
            return group.parent.id
        }
        return null
    }

    private fun formatPlainAmount(
        minorUnits: Long,
        currency: SupportedCurrency
    ): String {
        if (minorUnits == 0L) return ""
        if (currency.decimalPlaces == 0) return minorUnits.toString()
        val major = minorUnits / currency.minorUnitsPerMajor
        val minor = minorUnits % currency.minorUnitsPerMajor
        return if (minor == 0L) {
            major.toString()
        } else {
            val padded = minor.toString().padStart(currency.decimalPlaces, '0').trimEnd('0')
            "$major.$padded"
        }
    }

    private data class RecurringDataSnapshot(
        val primaryCurrency: SupportedCurrency,
        val todayEpochDay: Long,
        val allAccounts: List<AccountEntity>,
        val activeExpenseGroups: List<CategoryGroup>,
        val activeIncomeGroups: List<CategoryGroup>,
        val commitments: List<RecurringCommitmentItem>,
        val completedPayments: List<ConfirmedCommitmentPaymentItem>
    )
}
