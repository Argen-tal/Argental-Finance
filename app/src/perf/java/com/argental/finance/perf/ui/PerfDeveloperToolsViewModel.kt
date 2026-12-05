package com.argental.finance.perf.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.di.DefaultDispatcher
import com.argental.finance.perf.data.DemoDataSeeder
import com.argental.finance.perf.data.DemoDatasetPlan
import com.argental.finance.perf.data.DemoDatasetSpec
import com.argental.finance.perf.data.DemoResetActionResult
import com.argental.finance.perf.data.DemoSeedActionResult
import com.argental.finance.perf.data.DemoSeederInspection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class PerfDeveloperToolsUiState(
    val plan: DemoDatasetPlan = DemoDatasetSpec.build(),
    val isLoadingStatus: Boolean = true,
    val isProcessing: Boolean = false,
    val inspection: DemoSeederInspection? = null,
    val showLoadConfirmation: Boolean = false,
    val showResetConfirmation: Boolean = false,
    val resultMessage: String? = null,
    val isResultError: Boolean = false
)

@HiltViewModel
class PerfDeveloperToolsViewModel @Inject constructor(
    private val seeder: DemoDataSeeder,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val _uiState = MutableStateFlow(PerfDeveloperToolsUiState())
    val uiState: StateFlow<PerfDeveloperToolsUiState> = _uiState.asStateFlow()

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingStatus = true) }
            val inspection = withContext(defaultDispatcher) {
                seeder.inspectStatus()
            }
            _uiState.update {
                it.copy(
                    isLoadingStatus = false,
                    inspection = inspection
                )
            }
        }
    }

    fun requestLoadConfirmation() {
        if (_uiState.value.isProcessing) return
        _uiState.update { it.copy(showLoadConfirmation = true, resultMessage = null) }
    }

    fun dismissLoadConfirmation() {
        _uiState.update { it.copy(showLoadConfirmation = false) }
    }

    fun confirmLoadDemoDataset() {
        if (_uiState.value.isProcessing) return
        _uiState.update {
            it.copy(
                showLoadConfirmation = false,
                isProcessing = true,
                resultMessage = null,
                isResultError = false
            )
        }
        viewModelScope.launch {
            val result = withContext(defaultDispatcher) {
                seeder.loadDemoDataset()
            }
            val updatedInspection = withContext(defaultDispatcher) {
                seeder.inspectStatus()
            }
            val (message, isError) = when (result) {
                is DemoSeedActionResult.Success -> {
                    "Loaded ${result.manifest.createdAccountIds.size} accounts and " +
                        "${result.manifest.totalCreatedTransactionCount} transactions " +
                        "(including ${result.manifest.createdReconciliationTransactionIds.size} " +
                        "reconciliation adjustment) across ${result.plan.coverageLabel}. " +
                        "All ledger balances verified consistent." to false
                }
                is DemoSeedActionResult.AlreadyLoaded -> {
                    "Demo dataset is already loaded (${result.manifest.totalCreatedTransactionCount} " +
                        "transactions tracked). No duplicate records were created." to false
                }
                is DemoSeedActionResult.Failure -> {
                    result.message to true
                }
            }
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    isLoadingStatus = false,
                    inspection = updatedInspection,
                    resultMessage = message,
                    isResultError = isError
                )
            }
        }
    }

    fun requestResetConfirmation() {
        if (_uiState.value.isProcessing) return
        _uiState.update { it.copy(showResetConfirmation = true, resultMessage = null) }
    }

    fun dismissResetConfirmation() {
        _uiState.update { it.copy(showResetConfirmation = false) }
    }

    fun confirmResetDemoDataset() {
        if (_uiState.value.isProcessing) return
        _uiState.update {
            it.copy(
                showResetConfirmation = false,
                isProcessing = true,
                resultMessage = null,
                isResultError = false
            )
        }
        viewModelScope.launch {
            val result = withContext(defaultDispatcher) {
                seeder.resetDemoDataset()
            }
            val updatedInspection = withContext(defaultDispatcher) {
                seeder.inspectStatus()
            }
            val (message, isError) = when (result) {
                is DemoResetActionResult.Success -> {
                    "Removed ${result.removedTransactions} demo transaction(s), " +
                        "${result.removedAccounts} demo account(s), and " +
                        "${result.removedCategories} demo-only category record(s). " +
                        "User-created data was left untouched." to false
                }
                is DemoResetActionResult.NothingToReset -> {
                    "No demo-seeded dataset manifest was found to reset." to false
                }
                is DemoResetActionResult.Failure -> {
                    result.message to true
                }
            }
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    isLoadingStatus = false,
                    inspection = updatedInspection,
                    resultMessage = message,
                    isResultError = isError
                )
            }
        }
    }

    fun dismissResultBanner() {
        _uiState.update { it.copy(resultMessage = null, isResultError = false) }
    }
}
