package com.argental.finance.ui.screens.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.repository.CategoryActionResult
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.data.repository.CategoryRepository
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface CategoryDialogState {
    data object None : CategoryDialogState

    data class CreateParent(
        val flowType: FlowType,
        val name: String = "",
        val economicClassification: EconomicClassification? =
            if (flowType == FlowType.EXPENSE) EconomicClassification.VARIABLE_ESSENTIAL else null,
        val errorMessage: String? = null
    ) : CategoryDialogState

    data class CreateSubcategory(
        val parent: CategoryEntity,
        val name: String = "",
        val errorMessage: String? = null
    ) : CategoryDialogState

    data class RenameCategory(
        val category: CategoryEntity,
        val nameInput: String = category.name,
        val errorMessage: String? = null
    ) : CategoryDialogState

    data class ConfirmDelete(
        val category: CategoryEntity
    ) : CategoryDialogState
}

data class CategoriesUiState(
    val selectedFlowType: FlowType = FlowType.EXPENSE,
    val showArchived: Boolean = false,
    val categoryGroups: List<CategoryGroup> = emptyList(),
    val dialogState: CategoryDialogState = CategoryDialogState.None,
    val feedbackMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val categoryRepository: CategoryRepository
) : ViewModel() {

    private val _selectedFlowType = MutableStateFlow(FlowType.EXPENSE)
    private val _showArchived = MutableStateFlow(false)
    private val _dialogState = MutableStateFlow<CategoryDialogState>(CategoryDialogState.None)
    private val _feedbackMessage = MutableStateFlow<String?>(null)

    private val observedGroups = combine(
        _selectedFlowType,
        _showArchived
    ) { flowType, showArchived ->
        flowType to showArchived
    }.flatMapLatest { (flowType, showArchived) ->
        categoryRepository.observeCategoryGroups(
            flowType = flowType,
            includeArchived = showArchived
        )
    }

    val uiState: StateFlow<CategoriesUiState> = combine(
        _selectedFlowType,
        _showArchived,
        observedGroups,
        _dialogState,
        _feedbackMessage
    ) { flowType, showArchived, groups, dialogState, feedback ->
        CategoriesUiState(
            selectedFlowType = flowType,
            showArchived = showArchived,
            categoryGroups = groups,
            dialogState = dialogState,
            feedbackMessage = feedback
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CategoriesUiState()
    )

    init {
        viewModelScope.launch {
            categoryRepository.ensureDefaultCategoriesSeeded()
        }
    }

    fun selectFlowType(flowType: FlowType) {
        if (flowType != FlowType.EXPENSE && flowType != FlowType.INCOME) return
        _selectedFlowType.value = flowType
    }

    fun toggleShowArchived() {
        _showArchived.value = !_showArchived.value
    }

    fun openCreateParentDialog() {
        val currentFlow = _selectedFlowType.value
        _dialogState.value = CategoryDialogState.CreateParent(
            flowType = currentFlow,
            economicClassification = if (currentFlow == FlowType.EXPENSE) {
                EconomicClassification.VARIABLE_ESSENTIAL
            } else {
                null
            }
        )
    }

    fun updateCreateParentName(name: String) {
        val current = _dialogState.value as? CategoryDialogState.CreateParent ?: return
        _dialogState.value = current.copy(name = name, errorMessage = null)
    }

    fun updateCreateParentClassification(classification: EconomicClassification) {
        val current = _dialogState.value as? CategoryDialogState.CreateParent ?: return
        if (current.flowType != FlowType.EXPENSE) return
        _dialogState.value = current.copy(
            economicClassification = classification,
            errorMessage = null
        )
    }

    fun submitCreateParent() {
        val current = _dialogState.value as? CategoryDialogState.CreateParent ?: return
        viewModelScope.launch {
            when (
                val result = categoryRepository.createParentCategory(
                    name = current.name,
                    flowType = current.flowType,
                    economicClassification = current.economicClassification
                )
            ) {
                is CategoryActionResult.Success -> {
                    _dialogState.value = CategoryDialogState.None
                    _feedbackMessage.value = "Category \"${result.value.name}\" created."
                }
                is CategoryActionResult.Failure -> {
                    _dialogState.value = current.copy(errorMessage = result.error.message)
                }
            }
        }
    }

    fun openCreateSubcategoryDialog(parent: CategoryEntity) {
        if (parent.parentCategoryId != null) return
        if (parent.isArchived) {
            _feedbackMessage.value = "Unarchive \"${parent.name}\" before adding subcategories."
            return
        }
        _dialogState.value = CategoryDialogState.CreateSubcategory(parent = parent)
    }

    fun updateCreateSubcategoryName(name: String) {
        val current = _dialogState.value as? CategoryDialogState.CreateSubcategory ?: return
        _dialogState.value = current.copy(name = name, errorMessage = null)
    }

    fun submitCreateSubcategory() {
        val current = _dialogState.value as? CategoryDialogState.CreateSubcategory ?: return
        viewModelScope.launch {
            when (
                val result = categoryRepository.createSubcategory(
                    parentCategoryId = current.parent.id,
                    name = current.name
                )
            ) {
                is CategoryActionResult.Success -> {
                    _dialogState.value = CategoryDialogState.None
                    _feedbackMessage.value = "Subcategory \"${result.value.name}\" added under \"${current.parent.name}\"."
                }
                is CategoryActionResult.Failure -> {
                    _dialogState.value = current.copy(errorMessage = result.error.message)
                }
            }
        }
    }

    fun openRenameDialog(category: CategoryEntity) {
        _dialogState.value = CategoryDialogState.RenameCategory(category = category)
    }

    fun updateRenameInput(name: String) {
        val current = _dialogState.value as? CategoryDialogState.RenameCategory ?: return
        _dialogState.value = current.copy(nameInput = name, errorMessage = null)
    }

    fun submitRename() {
        val current = _dialogState.value as? CategoryDialogState.RenameCategory ?: return
        viewModelScope.launch {
            when (
                val result = categoryRepository.renameCategory(
                    categoryId = current.category.id,
                    newName = current.nameInput
                )
            ) {
                is CategoryActionResult.Success -> {
                    _dialogState.value = CategoryDialogState.None
                    _feedbackMessage.value = "Renamed to \"${result.value.name}\"."
                }
                is CategoryActionResult.Failure -> {
                    _dialogState.value = current.copy(errorMessage = result.error.message)
                }
            }
        }
    }

    fun setArchived(category: CategoryEntity, isArchived: Boolean) {
        viewModelScope.launch {
            when (val result = categoryRepository.setArchived(category.id, isArchived)) {
                is CategoryActionResult.Success -> {
                    _feedbackMessage.value = if (isArchived) {
                        "\"${category.name}\" archived."
                    } else {
                        "\"${category.name}\" restored."
                    }
                }
                is CategoryActionResult.Failure -> {
                    _feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun requestDeleteCategory(category: CategoryEntity) {
        _dialogState.value = CategoryDialogState.ConfirmDelete(category = category)
    }

    fun confirmDeleteCategory() {
        val current = _dialogState.value as? CategoryDialogState.ConfirmDelete ?: return
        viewModelScope.launch {
            when (val result = categoryRepository.deleteUnusedCategory(current.category.id)) {
                is CategoryActionResult.Success -> {
                    _dialogState.value = CategoryDialogState.None
                    _feedbackMessage.value = "\"${current.category.name}\" deleted."
                }
                is CategoryActionResult.Failure -> {
                    _dialogState.value = CategoryDialogState.None
                    _feedbackMessage.value = result.error.message
                }
            }
        }
    }

    fun dismissDialog() {
        _dialogState.value = CategoryDialogState.None
    }

    fun dismissFeedback() {
        _feedbackMessage.value = null
    }
}
