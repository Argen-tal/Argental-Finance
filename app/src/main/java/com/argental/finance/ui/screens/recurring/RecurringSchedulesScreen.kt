package com.argental.finance.ui.screens.recurring

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.MoneyFormatter
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.domain.accounting.CommitmentDueBucket
import com.argental.finance.domain.model.AccountType
import com.argental.finance.domain.model.FlowType
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val SHORT_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

@Composable
fun RecurringSchedulesScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialConfirmScheduleId: String? = null,
    viewModel: RecurringSchedulesViewModel = hiltViewModel()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTodayIfNeeded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(initialConfirmScheduleId, uiState.isLoading) {
        if (!uiState.isLoading && !initialConfirmScheduleId.isNullOrBlank()) {
            viewModel.applyInitialConfirmScheduleId(initialConfirmScheduleId)
        }
    }

    val currency = uiState.primaryCurrency

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "header") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            RecurringHeader(
                onNavigateBack = onNavigateBack,
                onCreateClick = viewModel::openCreateDialog
            )
        }

        item(key = "tabs") {
            CommitmentTabRow(
                selectedTab = uiState.selectedTab,
                dueCount = uiState.dueOrOverdueCount,
                upcomingCount = uiState.upcomingCommitments.size,
                pausedCount = uiState.pausedCommitments.size,
                completedCount = uiState.completedPayments.size,
                inactiveCount = uiState.inactiveCommitments.size,
                onSelectTab = viewModel::selectTab
            )
        }

        if (uiState.feedbackMessage != null) {
            item(key = "feedback") {
                RecurringFeedbackBanner(
                    message = uiState.feedbackMessage!!,
                    onDismiss = viewModel::dismissFeedback
                )
            }
        }

        if (uiState.isLoading) {
            item(key = "loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else {
            when (uiState.selectedTab) {
                CommitmentFilterTab.ALL -> {
                    if (uiState.allCommitments.isEmpty()) {
                        item(key = "empty_all") {
                            EmptyCommitmentsCard(
                                title = "No Fixed Commitments Yet",
                                body = "Schedule recurring rent, utilities, internet, school fees, or loan repayments. Upcoming and overdue items never deduct money until you explicitly confirm payment.",
                                onCreateClick = viewModel::openCreateDialog
                            )
                        }
                    } else {
                        item(key = "manual_confirmation_notice") {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Commitments represent expected obligations and never alter account balances until you confirm payment.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(ArgentalSpacing.sm)
                                )
                            }
                        }

                        if (uiState.overdueCommitments.isNotEmpty()) {
                            item(key = "sec_overdue") {
                                GroupSectionTitle(
                                    title = "Overdue (${uiState.overdueCommitments.size})",
                                    color = ArgentalTheme.semanticColors.negative
                                )
                            }
                            items(
                                items = uiState.overdueCommitments,
                                key = { "ovr_${it.schedule.id}" }
                            ) { item ->
                                CommitmentCard(
                                    item = item,
                                    currency = currency,
                                    onCardClick = { viewModel.openDetail(item) },
                                    onConfirmClick = { viewModel.openConfirmPayment(item) },
                                    onEditClick = { viewModel.openEditDialog(item) },
                                    onPauseResumeClick = { viewModel.pauseSchedule(item.schedule.id) },
                                    onDeactivateClick = { viewModel.requestDeactivate(item) },
                                    onReactivateClick = null
                                )
                            }
                        }

                        if (uiState.dueTodayCommitments.isNotEmpty()) {
                            item(key = "sec_due_today") {
                                GroupSectionTitle(
                                    title = "Due Today (${uiState.dueTodayCommitments.size})",
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(
                                items = uiState.dueTodayCommitments,
                                key = { "due_${it.schedule.id}" }
                            ) { item ->
                                CommitmentCard(
                                    item = item,
                                    currency = currency,
                                    onCardClick = { viewModel.openDetail(item) },
                                    onConfirmClick = { viewModel.openConfirmPayment(item) },
                                    onEditClick = { viewModel.openEditDialog(item) },
                                    onPauseResumeClick = { viewModel.pauseSchedule(item.schedule.id) },
                                    onDeactivateClick = { viewModel.requestDeactivate(item) },
                                    onReactivateClick = null
                                )
                            }
                        }

                        if (uiState.upcomingCommitments.isNotEmpty()) {
                            item(key = "sec_upcoming") {
                                GroupSectionTitle(
                                    title = "Upcoming (${uiState.upcomingCommitments.size})",
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                            items(
                                items = uiState.upcomingCommitments,
                                key = { "upc_${it.schedule.id}" }
                            ) { item ->
                                CommitmentCard(
                                    item = item,
                                    currency = currency,
                                    onCardClick = { viewModel.openDetail(item) },
                                    onConfirmClick = { viewModel.openConfirmPayment(item) },
                                    onEditClick = { viewModel.openEditDialog(item) },
                                    onPauseResumeClick = { viewModel.pauseSchedule(item.schedule.id) },
                                    onDeactivateClick = { viewModel.requestDeactivate(item) },
                                    onReactivateClick = null
                                )
                            }
                        }

                        if (uiState.pausedCommitments.isNotEmpty()) {
                            item(key = "sec_paused") {
                                GroupSectionTitle(
                                    title = "Paused (${uiState.pausedCommitments.size})",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(
                                items = uiState.pausedCommitments,
                                key = { "pau_${it.schedule.id}" }
                            ) { item ->
                                CommitmentCard(
                                    item = item,
                                    currency = currency,
                                    onCardClick = { viewModel.openDetail(item) },
                                    onConfirmClick = null,
                                    onEditClick = { viewModel.openEditDialog(item) },
                                    onPauseResumeClick = { viewModel.resumeSchedule(item.schedule.id) },
                                    onDeactivateClick = { viewModel.requestDeactivate(item) },
                                    onReactivateClick = null
                                )
                            }
                        }

                        if (uiState.inactiveCommitments.isNotEmpty()) {
                            item(key = "sec_inactive") {
                                GroupSectionTitle(
                                    title = "Inactive (${uiState.inactiveCommitments.size})",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(
                                items = uiState.inactiveCommitments,
                                key = { "ina_${it.schedule.id}" }
                            ) { item ->
                                CommitmentCard(
                                    item = item,
                                    currency = currency,
                                    onCardClick = { viewModel.openDetail(item) },
                                    onConfirmClick = null,
                                    onEditClick = null,
                                    onPauseResumeClick = null,
                                    onDeactivateClick = null,
                                    onReactivateClick = { viewModel.requestReactivate(item) }
                                )
                            }
                        }
                    }
                }

                CommitmentFilterTab.DUE -> {
                    val combinedDue = uiState.overdueCommitments + uiState.dueTodayCommitments
                    if (combinedDue.isEmpty()) {
                        item(key = "empty_due") {
                            SectionCard(title = "All Caught Up") {
                                Text(
                                    text = "No commitments are due today or overdue.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(
                            items = combinedDue,
                            key = { "tab_due_${it.schedule.id}" }
                        ) { item ->
                            CommitmentCard(
                                item = item,
                                currency = currency,
                                onCardClick = { viewModel.openDetail(item) },
                                onConfirmClick = { viewModel.openConfirmPayment(item) },
                                onEditClick = { viewModel.openEditDialog(item) },
                                onPauseResumeClick = { viewModel.pauseSchedule(item.schedule.id) },
                                onDeactivateClick = { viewModel.requestDeactivate(item) },
                                onReactivateClick = null
                            )
                        }
                    }
                }

                CommitmentFilterTab.UPCOMING -> {
                    if (uiState.upcomingCommitments.isEmpty()) {
                        item(key = "empty_upcoming") {
                            EmptyCommitmentsCard(
                                title = "No Upcoming Commitments",
                                body = "Add a recurring bill or loan repayment schedule to track future due dates.",
                                onCreateClick = viewModel::openCreateDialog
                            )
                        }
                    } else {
                        items(
                            items = uiState.upcomingCommitments,
                            key = { "tab_upc_${it.schedule.id}" }
                        ) { item ->
                            CommitmentCard(
                                item = item,
                                currency = currency,
                                onCardClick = { viewModel.openDetail(item) },
                                onConfirmClick = { viewModel.openConfirmPayment(item) },
                                onEditClick = { viewModel.openEditDialog(item) },
                                onPauseResumeClick = { viewModel.pauseSchedule(item.schedule.id) },
                                onDeactivateClick = { viewModel.requestDeactivate(item) },
                                onReactivateClick = null
                            )
                        }
                    }
                }

                CommitmentFilterTab.PAUSED -> {
                    if (uiState.pausedCommitments.isEmpty()) {
                        item(key = "empty_paused") {
                            SectionCard(title = "No Paused Commitments") {
                                Text(
                                    text = "Paused schedules stop surfacing due reminders until you resume them.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.pausedCommitments,
                            key = { "tab_pau_${it.schedule.id}" }
                        ) { item ->
                            CommitmentCard(
                                item = item,
                                currency = currency,
                                onCardClick = { viewModel.openDetail(item) },
                                onConfirmClick = null,
                                onEditClick = { viewModel.openEditDialog(item) },
                                onPauseResumeClick = { viewModel.resumeSchedule(item.schedule.id) },
                                onDeactivateClick = { viewModel.requestDeactivate(item) },
                                onReactivateClick = null
                            )
                        }
                    }
                }

                CommitmentFilterTab.COMPLETED -> {
                    if (uiState.completedPayments.isEmpty()) {
                        item(key = "empty_completed") {
                            SectionCard(title = "No Completed Payments Yet") {
                                Text(
                                    text = "Confirmed recurring payments appear here with their actual paid amount, date, and account.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.completedPayments,
                            key = { "pay_${it.transaction.id}" }
                        ) { payment ->
                            CompletedPaymentCard(
                                payment = payment,
                                currency = currency
                            )
                        }
                    }
                }

                CommitmentFilterTab.INACTIVE -> {
                    if (uiState.inactiveCommitments.isEmpty()) {
                        item(key = "empty_inactive") {
                            SectionCard(title = "No Inactive Commitments") {
                                Text(
                                    text = "Deactivated schedules remain here for audit reference and can be reactivated anytime without deleting past transactions.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.inactiveCommitments,
                            key = { "tab_ina_${it.schedule.id}" }
                        ) { item ->
                            CommitmentCard(
                                item = item,
                                currency = currency,
                                onCardClick = { viewModel.openDetail(item) },
                                onConfirmClick = null,
                                onEditClick = null,
                                onPauseResumeClick = null,
                                onDeactivateClick = null,
                                onReactivateClick = { viewModel.requestReactivate(item) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    when (val dialog = uiState.dialogState) {
        RecurringDialogState.None -> Unit

        is RecurringDialogState.CreateOrEdit -> {
            CreateOrEditCommitmentDialog(
                state = dialog,
                currency = currency,
                allAccounts = uiState.allAccounts,
                expenseGroups = uiState.activeExpenseGroups,
                incomeGroups = uiState.activeIncomeGroups,
                onTitleChange = viewModel::updateFormTitle,
                onFlowTypeSelect = viewModel::updateFormFlowType,
                onAmountChange = viewModel::updateFormAmount,
                onSourceSelect = viewModel::updateFormSourceAccount,
                onDestinationSelect = viewModel::updateFormDestinationAccount,
                onCategorySelect = viewModel::updateFormCategory,
                onFrequencySelect = viewModel::updateFormFrequency,
                onDueDateSelect = viewModel::updateFormDueDate,
                onNoteChange = viewModel::updateFormNote,
                onSave = viewModel::submitCreateOrEdit,
                onDismiss = viewModel::dismissDialog
            )
        }

        is RecurringDialogState.Detail -> {
            val item = uiState.findCommitment(dialog.scheduleId)
            if (item == null) {
                LaunchedEffect(dialog.scheduleId) { viewModel.dismissDialog() }
            } else {
                CommitmentDetailDialog(
                    item = item,
                    payments = uiState.paymentsForSchedule(item.schedule.id),
                    currency = currency,
                    onConfirmClick = { viewModel.openConfirmPayment(item) },
                    onEditClick = { viewModel.openEditDialog(item) },
                    onPauseResumeClick = {
                        if (item.evaluation.effectiveStatus == RecurringScheduleStatus.PAUSED) {
                            viewModel.resumeSchedule(item.schedule.id)
                        } else {
                            viewModel.pauseSchedule(item.schedule.id)
                        }
                    },
                    onDeactivateClick = { viewModel.requestDeactivate(item) },
                    onReactivateClick = { viewModel.requestReactivate(item) },
                    onPermanentDeleteClick = { viewModel.requestPermanentDelete(item) },
                    onDismiss = viewModel::dismissDialog
                )
            }
        }

        is RecurringDialogState.ConfirmPayment -> {
            ConfirmRecurringPaymentDialog(
                state = dialog,
                currency = currency,
                todayEpochDay = uiState.todayEpochDay,
                onAmountChange = viewModel::updateConfirmAmount,
                onDateSelect = viewModel::updateConfirmDate,
                onNoteChange = viewModel::updateConfirmNote,
                onConfirm = viewModel::submitConfirmPayment,
                onDismiss = viewModel::dismissDialog
            )
        }

        is RecurringDialogState.ConfirmDeactivate -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                title = { Text("Deactivate Commitment?") },
                text = {
                    Text(
                        "Deactivating \"${dialog.title}\" will stop it from participating in future active scheduling.\n\n" +
                            "Existing confirmed payment records remain preserved, and deactivation itself does not reverse or delete any transaction. " +
                            "You can reactivate this commitment later from the Inactive tab."
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmDeactivate) {
                        Text("Deactivate", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text("Cancel")
                    }
                }
            )
        }

        is RecurringDialogState.ConfirmReactivate -> {
            AlertDialog(
                onDismissRequest = {
                    if (!dialog.isSubmitting) viewModel.dismissDialog()
                },
                title = { Text("Reactivate Commitment?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                        Text(
                            text = "\"${dialog.title}\" will become active again with its existing payment history kept intact.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Its next due date remains ${formatEpochDay(dialog.nextDueEpochDay)}, so it may appear as upcoming, due, or overdue depending on that date. No payment will be recorded and no account balance will change from reactivation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (dialog.errorMessage != null) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = dialog.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(ArgentalSpacing.sm)
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = viewModel::confirmReactivate,
                        enabled = !dialog.isSubmitting
                    ) {
                        Text(if (dialog.isSubmitting) "Reactivating..." else "Reactivate")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::dismissDialog,
                        enabled = !dialog.isSubmitting
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }

        is RecurringDialogState.ConfirmPermanentDelete -> {
            AlertDialog(
                onDismissRequest = {
                    if (!dialog.isSubmitting) viewModel.dismissDialog()
                },
                title = { Text("Delete Commitment Permanently?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                        Text(
                            text = "This action permanently removes \"${dialog.title}\" and cannot be undone.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Permanent deletion is available only because no payments have been confirmed for this commitment. No account balance or transaction history will be changed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (dialog.errorMessage != null) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = dialog.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(ArgentalSpacing.sm)
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = viewModel::confirmPermanentDelete,
                        enabled = !dialog.isSubmitting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Text(if (dialog.isSubmitting) "Deleting..." else "Delete Permanently")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::dismissDialog,
                        enabled = !dialog.isSubmitting
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun RecurringHeader(
    onNavigateBack: () -> Unit,
    onCreateClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
            modifier = Modifier.weight(1f)
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back"
                )
            }
            Column {
                Text(
                    text = "Commitments",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Recurring bills & obligations",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FilledTonalButton(onClick = onCreateClick) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
            Text("New")
        }
    }
}

@Composable
private fun CommitmentTabRow(
    selectedTab: CommitmentFilterTab,
    dueCount: Int,
    upcomingCount: Int,
    pausedCount: Int,
    completedCount: Int,
    inactiveCount: Int,
    onSelectTab: (CommitmentFilterTab) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
    ) {
        CommitmentFilterTab.entries.forEach { tab ->
            val label = when (tab) {
                CommitmentFilterTab.ALL -> tab.label
                CommitmentFilterTab.DUE -> if (dueCount > 0) "${tab.label} ($dueCount)" else tab.label
                CommitmentFilterTab.UPCOMING -> if (upcomingCount > 0) "${tab.label} ($upcomingCount)" else tab.label
                CommitmentFilterTab.PAUSED -> if (pausedCount > 0) "${tab.label} ($pausedCount)" else tab.label
                CommitmentFilterTab.COMPLETED -> if (completedCount > 0) "${tab.label} ($completedCount)" else tab.label
                CommitmentFilterTab.INACTIVE -> if (inactiveCount > 0) "${tab.label} ($inactiveCount)" else tab.label
            }
            FilterChip(
                selected = tab == selectedTab,
                onClick = { onSelectTab(tab) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun RecurringFeedbackBanner(
    message: String,
    onDismiss: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Dismiss message"
                )
            }
        }
    }
}

@Composable
private fun EmptyCommitmentsCard(
    title: String,
    body: String,
    onCreateClick: () -> Unit
) {
    SectionCard(title = title) {
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.md))
        FilledTonalButton(onClick = onCreateClick) {
            Icon(
                imageVector = Icons.Outlined.EventRepeat,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
            Text("Create Commitment")
        }
    }
}

@Composable
private fun GroupSectionTitle(
    title: String,
    color: Color
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = color,
        modifier = Modifier.padding(top = ArgentalSpacing.xs)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommitmentCard(
    item: RecurringCommitmentItem,
    currency: SupportedCurrency,
    onCardClick: () -> Unit,
    onConfirmClick: (() -> Unit)?,
    onEditClick: (() -> Unit)?,
    onPauseResumeClick: (() -> Unit)?,
    onDeactivateClick: (() -> Unit)?,
    onReactivateClick: (() -> Unit)?
) {
    val schedule = item.schedule
    val semantic = ArgentalTheme.semanticColors
    var menuExpanded by remember { mutableStateOf(false) }

    val (badgeText, badgeContainer, badgeContent) = when (item.evaluation.bucket) {
        CommitmentDueBucket.OVERDUE -> Triple(
            "Overdue (${item.evaluation.daysOverdue}d)",
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
        CommitmentDueBucket.DUE_TODAY -> Triple(
            "Due Today",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        CommitmentDueBucket.UPCOMING -> Triple(
            "In ${item.evaluation.daysUntilDue}d",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        CommitmentDueBucket.PAUSED -> Triple(
            "Paused",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        CommitmentDueBucket.INACTIVE -> Triple(
            "Inactive",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    val amountColor = when {
        item.evaluation.effectiveStatus != RecurringScheduleStatus.ACTIVE ->
            MaterialTheme.colorScheme.onSurfaceVariant
        schedule.flowType == FlowType.INCOME -> MaterialTheme.colorScheme.primary
        schedule.flowType == FlowType.EXPENSE -> semantic.negative
        else -> MaterialTheme.colorScheme.onSurface
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (item.evaluation.bucket == CommitmentDueBucket.OVERDUE) 1.5.dp else 1.dp,
            color = if (item.evaluation.bucket == CommitmentDueBucket.OVERDUE) {
                semantic.negative.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCardClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ArgentalSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = schedule.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = buildString {
                        append(schedule.frequency.displayName)
                        append(" • ")
                        append(item.sourceAccount?.name ?: "Unknown Account")
                        if (item.destinationAccount != null) {
                            append(" → ${item.destinationAccount.name}")
                        } else if (item.categoryDisplayPath != null) {
                            append(" • ${item.categoryDisplayPath}")
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.size(ArgentalSpacing.sm))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = MoneyFormatter.format(Money(schedule.amountMinorUnits), currency),
                        style = MaterialTheme.typography.titleMedium,
                        color = amountColor
                    )
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = badgeContainer,
                        contentColor = badgeContent
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Actions for ${schedule.title}"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("View Details") },
                            onClick = {
                                menuExpanded = false
                                onCardClick()
                            }
                        )
                        if (onConfirmClick != null) {
                            DropdownMenuItem(
                                text = { Text("Confirm Payment") },
                                onClick = {
                                    menuExpanded = false
                                    onConfirmClick()
                                }
                            )
                        }
                        if (onEditClick != null) {
                            DropdownMenuItem(
                                text = { Text("Edit") },
                                onClick = {
                                    menuExpanded = false
                                    onEditClick()
                                }
                            )
                        }
                        if (onPauseResumeClick != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (item.evaluation.effectiveStatus == RecurringScheduleStatus.PAUSED) {
                                            "Resume"
                                        } else {
                                            "Pause"
                                        }
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onPauseResumeClick()
                                }
                            )
                        }
                        if (onDeactivateClick != null) {
                            DropdownMenuItem(
                                text = { Text("Deactivate", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuExpanded = false
                                    onDeactivateClick()
                                }
                            )
                        }
                        if (onReactivateClick != null) {
                            DropdownMenuItem(
                                text = { Text("Reactivate") },
                                onClick = {
                                    menuExpanded = false
                                    onReactivateClick()
                                }
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
            ) {
                SmallBadge(text = flowLabel(schedule.flowType))
                item.economicClassification?.let { SmallBadge(text = it.displayName) }
                SmallBadge(text = "Due ${formatEpochDay(schedule.nextDueEpochDay)}")
                if (item.confirmedPaymentsCount > 0) {
                    SmallBadge(text = "${item.confirmedPaymentsCount} confirmed")
                }
                if (item.hasArchivedReference) {
                    SmallBadge(text = "Archived Ref")
                }
            }

            if (onConfirmClick != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(
                        onClick = onConfirmClick,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Confirm Payment")
                    }
                }
            }
        }
    }
}

@Composable
private fun CompletedPaymentCard(
    payment: ConfirmedCommitmentPaymentItem,
    currency: SupportedCurrency
) {
    val tx = payment.transaction
    val semantic = ArgentalTheme.semanticColors
    val formatted = MoneyFormatter.format(Money(tx.amountMinorUnits), currency)
    val (amountText, amountColor) = when (tx.flowType) {
        FlowType.INCOME -> "+$formatted" to MaterialTheme.colorScheme.primary
        FlowType.EXPENSE -> "-$formatted" to semantic.negative
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "-$formatted" to MaterialTheme.colorScheme.onSurface
        else -> formatted to MaterialTheme.colorScheme.onSurfaceVariant
    }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = payment.scheduleTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    append("Paid ${formatEpochDay(tx.occurredDateEpochDay)}")
                    append(" • ")
                    append(payment.sourceAccountName)
                    if (payment.destinationAccountName != null) {
                        append(" → ${payment.destinationAccountName}")
                    } else if (payment.categoryDisplayPath != null) {
                        append(" • ${payment.categoryDisplayPath}")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (tx.note.isNotBlank() && tx.note != payment.scheduleTitle) {
                    Text(
                        text = tx.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall,
                color = amountColor
            )
        }
    }
}

@Composable
private fun SmallBadge(text: String) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateOrEditCommitmentDialog(
    state: RecurringDialogState.CreateOrEdit,
    currency: SupportedCurrency,
    allAccounts: List<AccountEntity>,
    expenseGroups: List<CategoryGroup>,
    incomeGroups: List<CategoryGroup>,
    onTitleChange: (String) -> Unit,
    onFlowTypeSelect: (FlowType) -> Unit,
    onAmountChange: (String) -> Unit,
    onSourceSelect: (String) -> Unit,
    onDestinationSelect: (String) -> Unit,
    onCategorySelect: (String) -> Unit,
    onFrequencySelect: (RecurrenceFrequency) -> Unit,
    onDueDateSelect: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    var showDueDatePicker by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }

    val eligibleSources = remember(allAccounts, state.flowType) {
        allAccounts.filter { acc ->
            !acc.isArchived && when (state.flowType) {
                FlowType.EXPENSE -> acc.type != AccountType.DEBT_LIABILITY
                FlowType.INCOME,
                FlowType.DEBT_PRINCIPAL_REPAYMENT -> acc.type.isAsset
                FlowType.INTERNAL_TRANSFER -> acc.type.isLiquidCash
                FlowType.RECONCILIATION_ADJUSTMENT -> false
            }
        }
    }

    val eligibleDestinations = remember(allAccounts, state.flowType, state.sourceAccountId) {
        when (state.flowType) {
            FlowType.INTERNAL_TRANSFER -> allAccounts.filter { acc ->
                !acc.isArchived && acc.type.isLiquidCash && acc.id != state.sourceAccountId
            }
            FlowType.DEBT_PRINCIPAL_REPAYMENT -> allAccounts.filter { acc ->
                !acc.isArchived && acc.type.isLiability
            }
            else -> emptyList()
        }
    }

    val categoryGroups = if (state.flowType == FlowType.INCOME) incomeGroups else expenseGroups
    val selectedCategoryName = remember(categoryGroups, state.categoryId) {
        val catId = state.categoryId
        if (catId == null) {
            null
        } else {
            var match: String? = null
            for (group in categoryGroups) {
                if (group.parent.id == catId) {
                    match = group.parent.name
                    break
                }
                val sub = group.subcategories.firstOrNull { it.id == catId }
                if (sub != null) {
                    match = "${group.parent.name} • ${sub.name}"
                    break
                }
            }
            match ?: "Select active category"
        }
    }

    val placeholderAmount = when (currency.decimalPlaces) {
        0 -> "0"
        3 -> "0.000"
        else -> "0.00"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(ArgentalSpacing.sm),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close"
                            )
                        }
                        Text(
                            text = if (state.editingScheduleId == null) {
                                "New Commitment"
                            } else {
                                "Edit Commitment"
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = currency.code,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                ) {
                    OutlinedTextField(
                        value = state.title,
                        onValueChange = onTitleChange,
                        label = { Text("Commitment name") },
                        placeholder = { Text("e.g., Monthly Rent, Electricity, Internet") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Obligation Type",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        listOf(
                            FlowType.EXPENSE to "Expense / Bill",
                            FlowType.DEBT_PRINCIPAL_REPAYMENT to "Loan Repayment",
                            FlowType.INCOME to "Income",
                            FlowType.INTERNAL_TRANSFER to "Transfer"
                        ).forEach { (flow, label) ->
                            FilterChip(
                                selected = state.flowType == flow,
                                onClick = { onFlowTypeSelect(flow) },
                                label = { Text(label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.amountInput,
                        onValueChange = onAmountChange,
                        label = { Text("Expected amount (${currency.code})") },
                        placeholder = { Text(placeholderAmount) },
                        prefix = { Text(currency.symbol) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (currency.decimalPlaces == 0) {
                                KeyboardType.Number
                            } else {
                                KeyboardType.Decimal
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        text = "Recurrence Frequency",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        RecurrenceFrequency.entries.forEach { freq ->
                            FilterChip(
                                selected = state.frequency == freq,
                                onClick = { onFrequencySelect(freq) },
                                label = { Text(freq.displayName) }
                            )
                        }
                    }

                    Text(
                        text = when (state.flowType) {
                            FlowType.INCOME -> "Receive Into Account"
                            FlowType.INTERNAL_TRANSFER -> "From Account"
                            else -> "Pay From Account"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (eligibleSources.isEmpty()) {
                        Text(
                            text = "No eligible active account available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                        ) {
                            eligibleSources.forEach { acc ->
                                FilterChip(
                                    selected = acc.id == state.sourceAccountId,
                                    onClick = { onSourceSelect(acc.id) },
                                    label = { Text(acc.name) }
                                )
                            }
                        }
                    }

                    if (state.flowType == FlowType.INTERNAL_TRANSFER ||
                        state.flowType == FlowType.DEBT_PRINCIPAL_REPAYMENT
                    ) {
                        Text(
                            text = if (state.flowType == FlowType.INTERNAL_TRANSFER) {
                                "To Account"
                            } else {
                                "Liability / Loan Account"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (eligibleDestinations.isEmpty()) {
                            Text(
                                text = "No eligible active destination account available.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                            ) {
                                eligibleDestinations.forEach { acc ->
                                    FilterChip(
                                        selected = acc.id == state.destinationAccountId,
                                        onClick = { onDestinationSelect(acc.id) },
                                        label = { Text(acc.name) }
                                    )
                                }
                            }
                        }
                    }

                    if (state.flowType == FlowType.EXPENSE || state.flowType == FlowType.INCOME) {
                        Text(
                            text = "Category",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showCategoryPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = selectedCategoryName ?: "Select Category",
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = "Choose category"
                            )
                        }
                    }

                    Text(
                        text = if (state.editingScheduleId == null) {
                            "First Due Date"
                        } else {
                            "Next Due Date"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { showDueDatePicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
                        Text(
                            text = formatEpochDay(state.dueDateEpochDay),
                            modifier = Modifier.weight(1f)
                        )
                        Text("Change")
                    }

                    OutlinedTextField(
                        value = state.note,
                        onValueChange = onNoteChange,
                        label = { Text("Description / note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (state.errorMessage != null) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(ArgentalSpacing.sm)
                            )
                        }
                    }

                    if (state.editingScheduleId != null) {
                        Text(
                            text = "Editing a commitment updates future occurrences only and never modifies previously recorded transactions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !state.isSubmitting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onSave,
                        enabled = !state.isSubmitting,
                        modifier = Modifier.weight(2f)
                    ) {
                        Text(if (state.isSubmitting) "Saving..." else "Save Commitment")
                    }
                }
            }
        }
    }

    if (showCategoryPicker) {
        RecurringCategoryPickerDialog(
            groups = categoryGroups,
            selectedCategoryId = state.categoryId,
            onSelectCategory = { cat ->
                onCategorySelect(cat.id)
                showCategoryPicker = false
            },
            onDismiss = { showCategoryPicker = false }
        )
    }

    if (showDueDatePicker) {
        RecurringDatePickerDialog(
            initialEpochDay = state.dueDateEpochDay,
            maxEpochDay = null,
            onDateSelected = { picked ->
                onDueDateSelect(picked)
                showDueDatePicker = false
            },
            onDismiss = { showDueDatePicker = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurringCategoryPickerDialog(
    groups: List<CategoryGroup>,
    selectedCategoryId: String?,
    onSelectCategory: (CategoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Category") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                groups.forEach { group ->
                    item(key = group.parent.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = group.parent.name,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                group.parent.economicClassification?.let {
                                    Text(
                                        text = it.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (group.subcategories.isEmpty()) {
                                FilterChip(
                                    selected = group.parent.id == selectedCategoryId,
                                    onClick = { onSelectCategory(group.parent) },
                                    label = { Text(group.parent.name) }
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                                    verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                                ) {
                                    group.subcategories.forEach { sub ->
                                        FilterChip(
                                            selected = sub.id == selectedCategoryId,
                                            onClick = { onSelectCategory(sub) },
                                            label = { Text(sub.name) }
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun CommitmentDetailDialog(
    item: RecurringCommitmentItem,
    payments: List<ConfirmedCommitmentPaymentItem>,
    currency: SupportedCurrency,
    onConfirmClick: () -> Unit,
    onEditClick: () -> Unit,
    onPauseResumeClick: () -> Unit,
    onDeactivateClick: () -> Unit,
    onReactivateClick: () -> Unit,
    onPermanentDeleteClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val schedule = item.schedule
    val status = item.evaluation.effectiveStatus

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${schedule.frequency.displayName} • ${flowLabel(schedule.flowType)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = schedule.title,
                    style = MaterialTheme.typography.headlineSmall
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                DetailLine("Status", status.displayName)
                DetailLine(
                    "Expected Amount",
                    MoneyFormatter.format(Money(schedule.amountMinorUnits), currency)
                )
                DetailLine("Next Due Date", formatEpochDay(schedule.nextDueEpochDay))
                if (schedule.frequency == RecurrenceFrequency.MONTHLY ||
                    schedule.frequency == RecurrenceFrequency.QUARTERLY ||
                    schedule.frequency == RecurrenceFrequency.YEARLY
                ) {
                    DetailLine("Billing Day Anchor", "Day ${schedule.anchorDayOfMonth}")
                }
                DetailLine(
                    "Account",
                    item.sourceAccount?.let {
                        if (it.isArchived) "${it.name} (Archived)" else it.name
                    } ?: "Unknown Account"
                )
                if (item.destinationAccount != null) {
                    DetailLine(
                        "Destination",
                        if (item.destinationAccount.isArchived) {
                            "${item.destinationAccount.name} (Archived)"
                        } else {
                            item.destinationAccount.name
                        }
                    )
                }
                if (item.categoryDisplayPath != null) {
                    DetailLine("Category", item.categoryDisplayPath!!)
                }
                item.economicClassification?.let {
                    DetailLine("Classification", it.displayName)
                }
                schedule.lastConfirmedEpochDay?.let { lastPaidDay ->
                    DetailLine("Last Confirmed Paid", formatEpochDay(lastPaidDay))
                }
                if (schedule.note.isNotBlank()) {
                    DetailLine("Note", schedule.note)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Confirmed Payments (${payments.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (payments.isEmpty()) {
                    Text(
                        text = "No payments confirmed yet for this commitment.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    payments.take(5).forEach { payment ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatEpochDay(payment.transaction.occurredDateEpochDay),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = MoneyFormatter.format(
                                    Money(payment.transaction.amountMinorUnits),
                                    currency
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (status != RecurringScheduleStatus.INACTIVE) {
                    if (status == RecurringScheduleStatus.ACTIVE) {
                        Button(
                            onClick = onConfirmClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Confirm Payment")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        FilledTonalButton(
                            onClick = onEditClick,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Edit")
                        }
                        FilledTonalButton(
                            onClick = onPauseResumeClick,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (status == RecurringScheduleStatus.PAUSED) "Resume" else "Pause")
                        }
                    }
                    OutlinedButton(
                        onClick = onDeactivateClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Deactivate", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Button(
                        onClick = onReactivateClick,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Reactivate")
                    }
                    if (item.canDeletePermanently) {
                        OutlinedButton(
                            onClick = onPermanentDeleteClick,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Delete Permanently", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Text(
                            text = "Permanent deletion is unavailable because ${item.confirmedPaymentsCount} confirmed payment record(s) must be preserved for audit history.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun ConfirmRecurringPaymentDialog(
    state: RecurringDialogState.ConfirmPayment,
    currency: SupportedCurrency,
    todayEpochDay: Long,
    onAmountChange: (String) -> Unit,
    onDateSelect: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Confirm Payment") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                DetailLine("Type", flowLabel(state.flowType))
                DetailLine("Account", state.sourceAccountLabel)
                state.destinationAccountLabel?.let { DetailLine("Destination", it) }
                state.categoryLabel?.let { DetailLine("Category", it) }
                DetailLine("Scheduled Due", formatEpochDay(state.expectedDueEpochDay))
                DetailLine(
                    "Scheduled Amount",
                    MoneyFormatter.format(Money(state.scheduledAmountMinorUnits), currency)
                )

                OutlinedTextField(
                    value = state.actualAmountInput,
                    onValueChange = onAmountChange,
                    label = { Text("Actual payment amount (${currency.code})") },
                    prefix = { Text(currency.symbol) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (currency.decimalPlaces == 0) {
                            KeyboardType.Number
                        } else {
                            KeyboardType.Decimal
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Payment Date",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                ) {
                    FilterChip(
                        selected = state.actualPaymentEpochDay == todayEpochDay,
                        onClick = { onDateSelect(todayEpochDay) },
                        label = { Text("Today") }
                    )
                    if (state.expectedDueEpochDay <= todayEpochDay &&
                        state.expectedDueEpochDay != todayEpochDay
                    ) {
                        FilterChip(
                            selected = state.actualPaymentEpochDay == state.expectedDueEpochDay,
                            onClick = { onDateSelect(state.expectedDueEpochDay) },
                            label = { Text("Due Date") }
                        )
                    }
                    FilterChip(
                        selected = state.actualPaymentEpochDay != todayEpochDay &&
                            state.actualPaymentEpochDay != state.expectedDueEpochDay,
                        onClick = { showDatePicker = true },
                        label = { Text(formatEpochDay(state.actualPaymentEpochDay)) }
                    )
                }

                OutlinedTextField(
                    value = state.note,
                    onValueChange = onNoteChange,
                    label = { Text("Transaction note") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (state.errorMessage != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(ArgentalSpacing.sm)
                        )
                    }
                }

                Text(
                    text = "Confirming records a real transaction in the ledger, updates your account balance, and advances this schedule to its next occurrence.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !state.isSubmitting
            ) {
                Text(if (state.isSubmitting) "Confirming..." else "Confirm Payment")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.isSubmitting
            ) {
                Text("Cancel")
            }
        }
    )

    if (showDatePicker) {
        RecurringDatePickerDialog(
            initialEpochDay = state.actualPaymentEpochDay,
            maxEpochDay = todayEpochDay,
            onDateSelected = { picked ->
                onDateSelect(picked)
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurringDatePickerDialog(
    initialEpochDay: Long,
    maxEpochDay: Long?,
    onDateSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val clampedInitial = if (maxEpochDay != null) {
        initialEpochDay.coerceAtMost(maxEpochDay)
    } else {
        initialEpochDay
    }
    val initialMillis = remember(clampedInitial) {
        LocalDate.ofEpochDay(clampedInitial)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
    }
    val maxYear = remember(maxEpochDay) {
        maxEpochDay?.let { LocalDate.ofEpochDay(it).year }
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = remember(maxEpochDay, maxYear) {
            if (maxEpochDay == null) {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean = true
                    override fun isSelectableYear(year: Int): Boolean = true
                }
            } else {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                        val epochDay = Instant.ofEpochMilli(utcTimeMillis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay()
                        return epochDay <= maxEpochDay
                    }

                    override fun isSelectableYear(year: Int): Boolean =
                        maxYear == null || year <= maxYear
                }
            }
        }
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val day = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                            .toEpochDay()
                        onDateSelected(if (maxEpochDay != null) day.coerceAtMost(maxEpochDay) else day)
                    } else {
                        onDismiss()
                    }
                }
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

@Composable
private fun DetailLine(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.9f)
        )
        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.2f)
        )
    }
}

private fun flowLabel(flowType: FlowType): String {
    return when (flowType) {
        FlowType.EXPENSE -> "Expense"
        FlowType.INCOME -> "Income"
        FlowType.INTERNAL_TRANSFER -> "Transfer"
        FlowType.DEBT_PRINCIPAL_REPAYMENT -> "Debt Repayment"
        FlowType.RECONCILIATION_ADJUSTMENT -> "Reconciliation"
    }
}

private fun formatEpochDay(epochDay: Long): String {
    return LocalDate.ofEpochDay(epochDay).format(SHORT_DATE_FORMATTER)
}
