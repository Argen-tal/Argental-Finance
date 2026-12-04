package com.argental.finance.ui.screens.categories

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.data.repository.CategoryGroup
import com.argental.finance.domain.model.EconomicClassification
import com.argental.finance.domain.model.FlowType
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing

@Composable
fun CategoriesScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CategoriesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = ArgentalSpacing.md),
        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
    ) {
        item(key = "header") {
            Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
            CategoriesHeader(
                onNavigateBack = onNavigateBack,
                onCreateParentClick = viewModel::openCreateParentDialog
            )
        }

        item(key = "filters") {
            CategoryFilterBar(
                selectedFlowType = uiState.selectedFlowType,
                showArchived = uiState.showArchived,
                onSelectFlowType = viewModel::selectFlowType,
                onToggleShowArchived = viewModel::toggleShowArchived
            )
        }

        if (uiState.feedbackMessage != null) {
            item(key = "feedback") {
                CategoryFeedbackBanner(
                    message = uiState.feedbackMessage!!,
                    onDismiss = viewModel::dismissFeedback
                )
            }
        }

        if (uiState.categoryGroups.isEmpty()) {
            item(key = "empty_categories") {
                SectionCard(title = "No Categories") {
                    Text(
                        text = if (uiState.selectedFlowType == FlowType.EXPENSE) {
                            "No expense categories match the current filter. Create a parent category to organize spending."
                        } else {
                            "No income categories match the current filter. Create a parent category to organize income sources."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(ArgentalSpacing.md))
                    FilledTonalButton(onClick = viewModel::openCreateParentDialog) {
                        Text("Create Parent Category")
                    }
                }
            }
        } else {
            items(
                items = uiState.categoryGroups,
                key = { it.parent.id }
            ) { group ->
                ParentCategoryGroupCard(
                    group = group,
                    onAddSubcategoryClick = { viewModel.openCreateSubcategoryDialog(group.parent) },
                    onRenameClick = { category -> viewModel.openRenameDialog(category) },
                    onArchiveToggleClick = { category ->
                        viewModel.setArchived(category, !category.isArchived)
                    },
                    onDeleteClick = { category -> viewModel.requestDeleteCategory(category) }
                )
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(80.dp))
        }
    }

    when (val dialog = uiState.dialogState) {
        CategoryDialogState.None -> Unit

        is CategoryDialogState.CreateParent -> {
            CreateParentCategoryDialog(
                state = dialog,
                onNameChange = viewModel::updateCreateParentName,
                onClassificationSelect = viewModel::updateCreateParentClassification,
                onDismiss = viewModel::dismissDialog,
                onConfirm = viewModel::submitCreateParent
            )
        }

        is CategoryDialogState.CreateSubcategory -> {
            CreateSubcategoryDialog(
                state = dialog,
                onNameChange = viewModel::updateCreateSubcategoryName,
                onDismiss = viewModel::dismissDialog,
                onConfirm = viewModel::submitCreateSubcategory
            )
        }

        is CategoryDialogState.RenameCategory -> {
            RenameCategoryDialog(
                state = dialog,
                onNameChange = viewModel::updateRenameInput,
                onDismiss = viewModel::dismissDialog,
                onConfirm = viewModel::submitRename
            )
        }

        is CategoryDialogState.ConfirmDelete -> {
            AlertDialog(
                onDismissRequest = viewModel::dismissDialog,
                title = { Text("Delete Category") },
                text = {
                    Text(
                        "Delete \"${dialog.category.name}\"? Categories with subcategories or existing transaction history cannot be deleted — archive them instead."
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::confirmDeleteCategory) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissDialog) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}

@Composable
private fun CategoriesHeader(
    onNavigateBack: () -> Unit,
    onCreateParentClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
        ) {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to Transactions"
                )
            }
            Text(
                text = "Categories",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        FilledTonalButton(onClick = onCreateParentClick) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(ArgentalSpacing.xs))
            Text("New Parent")
        }
    }
}

@Composable
private fun CategoryFilterBar(
    selectedFlowType: FlowType,
    showArchived: Boolean,
    onSelectFlowType: (FlowType) -> Unit,
    onToggleShowArchived: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
            FilterChip(
                selected = selectedFlowType == FlowType.EXPENSE,
                onClick = { onSelectFlowType(FlowType.EXPENSE) },
                label = { Text("Expense") }
            )
            FilterChip(
                selected = selectedFlowType == FlowType.INCOME,
                onClick = { onSelectFlowType(FlowType.INCOME) },
                label = { Text("Income") }
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
        ) {
            Text(
                text = "Archived",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Switch(
                checked = showArchived,
                onCheckedChange = { onToggleShowArchived() }
            )
        }
    }
}

@Composable
private fun CategoryFeedbackBanner(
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
                .padding(horizontal = ArgentalSpacing.md, vertical = ArgentalSpacing.sm),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ParentCategoryGroupCard(
    group: CategoryGroup,
    onAddSubcategoryClick: () -> Unit,
    onRenameClick: (CategoryEntity) -> Unit,
    onArchiveToggleClick: (CategoryEntity) -> Unit,
    onDeleteClick: (CategoryEntity) -> Unit
) {
    val parent = group.parent
    var parentMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = ArgentalSpacing.md, end = ArgentalSpacing.xs, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = parent.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        if (parent.flowType == FlowType.EXPENSE && parent.economicClassification != null) {
                            ClassificationBadge(classification = parent.economicClassification)
                        }
                        if (parent.isSystem) {
                            SystemProtectedBadge()
                        }
                        if (parent.isArchived) {
                            ArchivedBadge()
                        }
                    }
                }

                if (!parent.isArchived) {
                    IconButton(onClick = onAddSubcategoryClick) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add subcategory under ${parent.name}"
                        )
                    }
                }

                Box {
                    IconButton(onClick = { parentMenuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Actions for ${parent.name}"
                        )
                    }
                    DropdownMenu(
                        expanded = parentMenuExpanded,
                        onDismissRequest = { parentMenuExpanded = false }
                    ) {
                        if (!parent.isArchived) {
                            DropdownMenuItem(
                                text = { Text("Add Subcategory") },
                                onClick = {
                                    parentMenuExpanded = false
                                    onAddSubcategoryClick()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            onClick = {
                                parentMenuExpanded = false
                                onRenameClick(parent)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (parent.isArchived) "Unarchive" else "Archive") },
                            enabled = !parent.isSystem,
                            onClick = {
                                parentMenuExpanded = false
                                onArchiveToggleClick(parent)
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Delete",
                                    color = if (parent.isSystem) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            },
                            enabled = !parent.isSystem,
                            onClick = {
                                parentMenuExpanded = false
                                onDeleteClick(parent)
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (group.subcategories.isEmpty()) {
                Text(
                    text = "No subcategories yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        horizontal = ArgentalSpacing.md,
                        vertical = ArgentalSpacing.sm
                    )
                )
            } else {
                group.subcategories.forEachIndexed { index, sub ->
                    SubcategoryRow(
                        subcategory = sub,
                        onRenameClick = { onRenameClick(sub) },
                        onArchiveToggleClick = { onArchiveToggleClick(sub) },
                        onDeleteClick = { onDeleteClick(sub) }
                    )
                    if (index < group.subcategories.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = ArgentalSpacing.md),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubcategoryRow(
    subcategory: CategoryEntity,
    onRenameClick: () -> Unit,
    onArchiveToggleClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ArgentalSpacing.md, end = ArgentalSpacing.xs, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.Label,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.size(ArgentalSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = subcategory.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
            ) {
                if (subcategory.flowType == FlowType.EXPENSE && subcategory.economicClassification != null) {
                    Text(
                        text = "Inherits ${classificationLabel(subcategory.economicClassification)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (subcategory.isSystem) {
                    SystemProtectedBadge()
                }
                if (subcategory.isArchived) {
                    ArchivedBadge()
                }
            }
        }

        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "Actions for ${subcategory.name}"
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Rename") },
                    onClick = {
                        menuExpanded = false
                        onRenameClick()
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (subcategory.isArchived) "Unarchive" else "Archive") },
                    enabled = !subcategory.isSystem,
                    onClick = {
                        menuExpanded = false
                        onArchiveToggleClick()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Delete",
                            color = if (subcategory.isSystem) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    },
                    enabled = !subcategory.isSystem,
                    onClick = {
                        menuExpanded = false
                        onDeleteClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun ClassificationBadge(classification: EconomicClassification) {
    val (containerColor, contentColor) = when (classification) {
        EconomicClassification.FIXED_COMMITTED ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        EconomicClassification.VARIABLE_ESSENTIAL ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        EconomicClassification.DISCRETIONARY ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        contentColor = contentColor
    ) {
        Text(
            text = classificationLabel(classification),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SystemProtectedBadge() {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = "System protected",
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = "System",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun ArchivedBadge() {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Text(
            text = "Archived",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateParentCategoryDialog(
    state: CategoryDialogState.CreateParent,
    onNameChange: (String) -> Unit,
    onClassificationSelect: (EconomicClassification) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val flowLabel = if (state.flowType == FlowType.EXPENSE) "Expense" else "Income"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New $flowLabel Parent Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("Category name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (state.flowType == FlowType.EXPENSE) {
                    Text(
                        text = "Economic classification (inherited by all subcategories)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.xs)
                    ) {
                        EconomicClassification.entries.forEach { classification ->
                            FilterChip(
                                selected = state.economicClassification == classification,
                                onClick = { onClassificationSelect(classification) },
                                label = { Text(classificationLabel(classification)) }
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Income categories track inflows and do not use expense classifications.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun CreateSubcategoryDialog(
    state: CategoryDialogState.CreateSubcategory,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Subcategory") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                Text(
                    text = "Parent: ${state.parent.name}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val inheritedDescription = if (
                    state.parent.flowType == FlowType.EXPENSE &&
                    state.parent.economicClassification != null
                ) {
                    "Inherits Expense • ${classificationLabel(state.parent.economicClassification)}"
                } else {
                    "Inherits Income flow"
                }

                Text(
                    text = inheritedDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("Subcategory name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun RenameCategoryDialog(
    state: CategoryDialogState.RenameCategory,
    onNameChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)) {
                OutlinedTextField(
                    value = state.nameInput,
                    onValueChange = onNameChange,
                    label = { Text("Category name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.errorMessage != null) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun classificationLabel(classification: EconomicClassification): String {
    return when (classification) {
        EconomicClassification.FIXED_COMMITTED -> "Fixed / Committed"
        EconomicClassification.VARIABLE_ESSENTIAL -> "Variable Essential"
        EconomicClassification.DISCRETIONARY -> "Discretionary"
    }
}
