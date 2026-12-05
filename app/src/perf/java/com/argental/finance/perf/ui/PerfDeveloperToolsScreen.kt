package com.argental.finance.perf.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.argental.finance.perf.data.DemoSeederInspection
import com.argental.finance.ui.components.SectionCard
import com.argental.finance.ui.theme.ArgentalSpacing
import com.argental.finance.ui.theme.ArgentalTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SEEDED_AT_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerfDeveloperToolsScreen(
    onOpenMainApp: () -> Unit,
    viewModel: PerfDeveloperToolsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    if (state.showLoadConfirmation) {
        LoadDemoDatasetConfirmationDialog(
            plan = state.plan,
            onConfirm = viewModel::confirmLoadDemoDataset,
            onDismiss = viewModel::dismissLoadConfirmation
        )
    }

    if (state.showResetConfirmation) {
        ResetDemoDatasetConfirmationDialog(
            onConfirm = viewModel::confirmResetDemoDataset,
            onDismiss = viewModel::dismissResetConfirmation
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Argental Perf — Developer Tools",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Perf Variant Only (com.argental.finance.perf)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = viewModel::refreshStatus,
                        enabled = !state.isProcessing
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh status"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(ArgentalSpacing.md),
            verticalArrangement = Arrangement.spacedBy(ArgentalSpacing.md)
        ) {
            item(key = "synthetic_notice") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "All records generated by this tool are synthetic Nigerian Naira (NGN) " +
                            "test data designed to exercise Phase 10 Analytics & Liquid Runway. " +
                            "This utility exists exclusively in the Perf build and never modifies " +
                            "the main com.argental.finance installation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(ArgentalSpacing.md)
                    )
                }
            }

            if (state.resultMessage != null) {
                item(key = "result_banner") {
                    ResultBannerCard(
                        message = state.resultMessage!!,
                        isError = state.isResultError,
                        onDismiss = viewModel::dismissResultBanner
                    )
                }
            }

            item(key = "dataset_overview") {
                SectionCard(title = "DATASET SPECIFICATION") {
                    DetailRow(label = "Dataset", value = state.plan.datasetName)
                    DetailRow(label = "Coverage", value = state.plan.coverageLabel)
                    DetailRow(label = "Currency", value = "${state.plan.currency.code} (${state.plan.currency.symbol})")
                    DetailRow(label = "Accounts", value = "${state.plan.accounts.size} (Cash, Bank, Mobile Money, Credit, Loan)")
                    DetailRow(label = "Categories", value = "${state.plan.categoryRoles.size} category & subcategory roles")
                    DetailRow(
                        label = "Transactions",
                        value = "~${state.plan.expectedPostedTransactionCount} (includes transfers, debt splits, 0-spend month & ${state.plan.reconciliationCount} reconciliation)"
                    )
                }
            }

            item(key = "database_inspection") {
                InspectionStatusCard(
                    isLoading = state.isLoadingStatus,
                    inspection = state.inspection
                )
            }

            item(key = "actions") {
                SectionCard(title = "ACTIONS") {
                    val inspection = state.inspection
                    val canLoad = !state.isProcessing &&
                        !state.isLoadingStatus &&
                        inspection is DemoSeederInspection.NotLoaded
                    val canReset = !state.isProcessing &&
                        !state.isLoadingStatus &&
                        (inspection is DemoSeederInspection.Loaded ||
                            inspection is DemoSeederInspection.PartiallyModified)

                    Button(
                        onClick = viewModel::requestLoadConfirmation,
                        enabled = canLoad,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isProcessing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
                            Text("Working...")
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
                            Text(
                                text = when (inspection) {
                                    is DemoSeederInspection.Loaded -> "Demo Dataset Already Loaded"
                                    else -> "Load Demo Dataset"
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

                    OutlinedButton(
                        onClick = viewModel::requestResetConfirmation,
                        enabled = canReset,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
                        Text("Reset Demo Data Only")
                    }

                    Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(ArgentalSpacing.sm))

                    OutlinedButton(
                        onClick = onOpenMainApp,
                        enabled = !state.isProcessing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(ArgentalSpacing.sm))
                        Text("Open Argental Perf")
                    }
                }
            }
        }
    }
}

@Composable
private fun InspectionStatusCard(
    isLoading: Boolean,
    inspection: DemoSeederInspection?
) {
    val semanticColors = ArgentalTheme.semanticColors
    SectionCard(title = "PERF DATABASE INSPECTION") {
        if (isLoading || inspection == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    text = "Inspecting Argental Perf database...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            return@SectionCard
        }

        val (statusTitle, statusColor, statusDetail) = when (inspection) {
            is DemoSeederInspection.NotLoaded -> Triple(
                "Not Loaded",
                semanticColors.neutralMuted,
                "Ready to load the 12-month synthetic dataset into Argental Perf."
            )
            is DemoSeederInspection.Loaded -> {
                val formattedDate = remember(inspection.manifest.loadedAtEpochMillis) {
                    Instant.ofEpochMilli(inspection.manifest.loadedAtEpochMillis)
                        .atZone(ZoneId.systemDefault())
                        .format(SEEDED_AT_FORMATTER)
                }
                Triple(
                    "Loaded",
                    semanticColors.positive,
                    "Seeded on $formattedDate • ${inspection.manifest.createdAccountIds.size} demo accounts, " +
                        "${inspection.manifest.totalCreatedTransactionCount} demo transactions tracked."
                )
            }
            is DemoSeederInspection.PartiallyModified -> Triple(
                "Partially Modified",
                semanticColors.caution,
                "${inspection.missingDemoAccounts} demo account(s) and " +
                    "${inspection.missingDemoTransactions} demo transaction(s) are missing. " +
                    "Use \"Reset Demo Data Only\" before reloading."
            )
            is DemoSeederInspection.IncompatibleData -> Triple(
                "Incompatible Existing Data",
                MaterialTheme.colorScheme.error,
                inspection.reason
            )
        }

        Text(
            text = statusTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = statusColor
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
        Text(
            text = statusDetail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(ArgentalSpacing.sm))
        DetailRow(label = "Primary Currency", value = inspection.primaryCurrency.code)
        DetailRow(label = "Total Accounts in Perf", value = inspection.existingAccountCount.toString())
        DetailRow(label = "Total Transactions in Perf", value = inspection.existingTransactionCount.toString())
        if (inspection is DemoSeederInspection.Loaded) {
            DetailRow(label = "User-Created Accounts", value = inspection.userAccountCount.toString())
            DetailRow(label = "User-Created Transactions", value = inspection.userTransactionCount.toString())
        }
    }
}

@Composable
private fun ResultBannerCard(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit
) {
    val semanticColors = ArgentalTheme.semanticColors
    val accent = if (isError) MaterialTheme.colorScheme.error else semanticColors.positive
    val container = if (isError) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(ArgentalSpacing.md),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(ArgentalSpacing.sm)
        ) {
            Icon(
                imageVector = if (isError) Icons.Filled.ErrorOutline else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isError) "Action Could Not Complete" else "Success",
                    style = MaterialTheme.typography.labelLarge,
                    color = accent
                )
                Spacer(modifier = Modifier.height(ArgentalSpacing.xs))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = ArgentalSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = ArgentalSpacing.md)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun LoadDemoDatasetConfirmationDialog(
    plan: com.argental.finance.perf.data.DemoDatasetPlan,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Load ${plan.datasetName}?") },
        text = {
            Text(
                "This will post ${plan.accounts.size} demo accounts and " +
                    "~${plan.expectedPostedTransactionCount} synthetic ${plan.currency.code} " +
                    "transactions covering ${plan.coverageLabel} through Argental's accounting " +
                    "repository into Argental Perf only.\n\n" +
                    "Existing user-created records will not be deleted, and any error triggers a full rollback."
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Load Dataset")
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
private fun ResetDemoDatasetConfirmationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reset demo data only?") },
        text = {
            Text(
                "This removes only the accounts, transactions, reconciliation audit record, and " +
                    "newly created categories tracked by the Demo Data Seeder.\n\n" +
                    "User-created accounts, user-created transactions, and standard categories will " +
                    "remain intact."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text("Reset Demo Data")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
