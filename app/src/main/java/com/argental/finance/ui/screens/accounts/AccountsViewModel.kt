package com.argental.finance.ui.screens.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.core.money.Money
import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.repository.AccountActionResult
import com.argental.finance.data.repository.AccountRepository
import com.argental.finance.domain.accounting.AccountPositionSummary
import com.argental.finance.domain.model.AccountType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface AccountDialogState {
    data object None : AccountDialogState

    data class CreateAccount(
        val name: String = "",
        val selectedType: AccountType = AccountType.BANK,
        val openingBalanceInput: String = "",
        val errorMessage: String? = null
    ) : AccountDialogState

    data class RenameAccount(
        val account: AccountEntity,
        val nameInput: String = account.name,
        val errorMessage: String? = null
    ) : AccountDialogState

    data class ConfirmDelete(
        val account: AccountEntity
    ) : AccountDialogState

    data object SelectPrimaryCurrency : AccountDialogState
}

data class AccountsUiState(
    val primaryCurrency: SupportedCurrency = SupportedCurrency.DEFAULT,
    val canChangePrimaryCurrency: Boolean = true,
    val positionSummary: AccountPositionSummary = AccountPositionSummary(
        liquidCash = Money.ZERO,
        totalAssets = Money.ZERO,
        totalLiabilities = Money.ZERO,
        netWorth = Money.ZERO
    ),
    val assetAccounts: List<AccountEntity> = emptyList(),
    val liabilityAccounts: List<AccountEntity> = emptyList(),
    val archivedAccounts: List<AccountEntity> = emptyList(),
    val showArchived: Boolean = false,
    val dialogState: AccountDialogState = AccountDialogState.None,
    val feedbackMessage: String? = null
)

@HiltViewModel
class AccountsViewModel @Inject constructor(
    private val accountRepository: AccountRepository
) : ViewModel() {

    private val showArchived = MutableStateFlow(false)
    private val dialogState = MutableStateFlow<AccountDialogState>(AccountDialogState.None)
    private val feedbackMessage = MutableStateFlow<String?>(null)

    private val controlsFlow = combine(
        showArchived,
        dialogState,
        feedbackMessage
    ) { archivedVisible, dialog, feedback ->
        Triple(archivedVisible, dialog, feedback)
    }

    val uiState: StateFlow<AccountsUiState> = combine(
        accountRepository.observeAllAccounts(),
        accountRepository.observeActivePositionSummary(),
        accountRepository.observePrimaryCurrency(),
        controlsFlow
    ) { allAccounts, summary, currency, (archivedVisible, dialog, feedback) ->
        val active = allAccounts.filter { !it.isArchived }
        AccountsUiState(
            primaryCurrency = currency,
            canChangePrimaryCurrency = allAccounts.isEmpty(),
            positionSummary = summary,
            assetAccounts = active.filter { it.type.isAsset },
            liabilityAccounts = active.filter { it.type.isLiability },
            archivedAccounts = allAccounts.filter { it.isArchived },
            showArchived = archivedVisible,
            dialogState = dialog,
            feedbackMessage = feedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = AccountsUiState()
    )

    fun openCreateDialog() {
        dialogState.value = AccountDialogState.CreateAccount()
    }

    fun updateCreateName(name: String) {
        val current = dialogState.value as? AccountDialogState.CreateAccount ?: return
        dialogState.value = current.copy(name = name, errorMessage = null)
    }

    fun updateCreateType(type: AccountType) {
        val current = dialogState.value as? AccountDialogState.CreateAccount ?: return
        dialogState.value = current.copy(selectedType = type, errorMessage = null)
    }

    fun updateCreateOpeningBalance(input: String) {
        val current = dialogState.value as? AccountDialogState.CreateAccount ?: return
        dialogState.value = current.copy(openingBalanceInput = input, errorMessage = null)
    }

    fun submitCreateAccount() {
        val current = dialogState.value as? AccountDialogState.CreateAccount ?: return
        val currency = uiState.value.primaryCurrency
        val parsedBalance = if (current.openingBalanceInput.isBlank()) {
            Money.ZERO
        } else {
            Money.parseDecimalInput(current.openingBalanceInput, currency)
        }

        if (parsedBalance == null) {
            dialogState.value = current.copy(
                errorMessage = "Enter a valid amount (up to ${currency.decimalPlaces} decimal places)."
            )
            return
        }
        if (parsedBalance.isNegative) {
            dialogState.value = current.copy(
                errorMessage = "Opening balance cannot be negative."
            )
            return
        }

        viewModelScope.launch {
            when (
                val result = accountRepository.createAccount(
                    name = current.name,
                    type = current.selectedType,
                    openingBalanceMinorUnits = parsedBalance.minorUnits
                )
            ) {
                is AccountActionResult.Success -> {
                    dialogState.value = AccountDialogState.None
                }
                is AccountActionResult.Failure -> {
                    dialogState.value = current.copy(errorMessage = result.error.message)
                }
            }
        }
    }

    fun openRenameDialog(account: AccountEntity) {
        dialogState.value = AccountDialogState.RenameAccount(account = account)
    }

    fun updateRenameInput(name: String) {
        val current = dialogState.value as? AccountDialogState.RenameAccount ?: return
        dialogState.value = current.copy(nameInput = name, errorMessage = null)
    }

    fun submitRenameAccount() {
        val current = dialogState.value as? AccountDialogState.RenameAccount ?: return
        viewModelScope.launch {
            when (val result = accountRepository.renameAccount(current.account.id, current.nameInput)) {
                is AccountActionResult.Success -> {
                    dialogState.value = AccountDialogState.None
                }
                is AccountActionResult.Failure -> {
                    dialogState.value = current.copy(errorMessage = result.error.message)
                }
            }
        }
    }

    fun setAccountArchived(accountId: String, archived: Boolean) {
        viewModelScope.launch {
            when (val result = accountRepository.setArchived(accountId, archived)) {
                is AccountActionResult.Success -> Unit
                is AccountActionResult.Failure -> {
                    feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun requestDeleteAccount(account: AccountEntity) {
        dialogState.value = AccountDialogState.ConfirmDelete(account)
    }

    fun confirmDeleteAccount() {
        val current = dialogState.value as? AccountDialogState.ConfirmDelete ?: return
        viewModelScope.launch {
            when (val result = accountRepository.deleteUnusedAccount(current.account.id)) {
                is AccountActionResult.Success -> {
                    dialogState.value = AccountDialogState.None
                }
                is AccountActionResult.Failure -> {
                    dialogState.value = AccountDialogState.None
                    feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun openCurrencySelector() {
        if (uiState.value.canChangePrimaryCurrency) {
            dialogState.value = AccountDialogState.SelectPrimaryCurrency
        } else {
            feedbackMessage.value = "Primary currency is locked once accounts have been created."
        }
    }

    fun selectPrimaryCurrency(currency: SupportedCurrency) {
        viewModelScope.launch {
            when (val result = accountRepository.setPrimaryCurrency(currency)) {
                is AccountActionResult.Success -> {
                    dialogState.value = AccountDialogState.None
                }
                is AccountActionResult.Failure -> {
                    dialogState.value = AccountDialogState.None
                    feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun toggleShowArchived() {
        showArchived.value = !showArchived.value
    }

    fun dismissDialog() {
        dialogState.value = AccountDialogState.None
    }

    fun dismissFeedback() {
        feedbackMessage.value = null
    }
}
