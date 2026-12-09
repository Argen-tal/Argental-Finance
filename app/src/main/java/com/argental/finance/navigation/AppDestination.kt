package com.argental.finance.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Home
import androidx.compose.ui.graphics.vector.ImageVector
import com.argental.finance.domain.model.FlowType

enum class BottomNavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    Home(
        route = "home",
        label = "Home",
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    Transactions(
        route = "transactions",
        label = "Transactions",
        selectedIcon = Icons.AutoMirrored.Filled.ReceiptLong,
        unselectedIcon = Icons.AutoMirrored.Outlined.ReceiptLong
    ),
    Analytics(
        route = "analytics",
        label = "Analytics",
        selectedIcon = Icons.Filled.Analytics,
        unselectedIcon = Icons.Outlined.Analytics
    ),
    Accounts(
        route = "accounts",
        label = "Accounts",
        selectedIcon = Icons.Filled.AccountBalanceWallet,
        unselectedIcon = Icons.Outlined.AccountBalanceWallet
    )
}

object QuickAddRoute {
    const val argFlowType: String = "flowType"
    const val argSourceAccountId: String = "sourceAccountId"
    const val argDestinationAccountId: String = "destinationAccountId"
    const val argAmountMinorUnits: String = "amountMinorUnits"
    const val argOccurredDateEpochDay: String = "occurredDateEpochDay"
    const val route: String =
        "quick_add?flowType={$argFlowType}&sourceAccountId={$argSourceAccountId}&destinationAccountId={$argDestinationAccountId}&amountMinorUnits={$argAmountMinorUnits}&occurredDateEpochDay={$argOccurredDateEpochDay}"

    fun createRoute(
        flowType: FlowType? = null,
        sourceAccountId: String? = null,
        destinationAccountId: String? = null,
        amountMinorUnits: Long? = null,
        occurredDateEpochDay: Long? = null
    ): String {
        val params = buildList {
            if (flowType != null && flowType != FlowType.RECONCILIATION_ADJUSTMENT) {
                add("$argFlowType=${flowType.name}")
            }
            if (!sourceAccountId.isNullOrBlank()) {
                add("$argSourceAccountId=$sourceAccountId")
            }
            if (!destinationAccountId.isNullOrBlank()) {
                add("$argDestinationAccountId=$destinationAccountId")
            }
            if (amountMinorUnits != null && amountMinorUnits > 0L) {
                add("$argAmountMinorUnits=$amountMinorUnits")
            }
            if (occurredDateEpochDay != null && occurredDateEpochDay >= 0L) {
                add("$argOccurredDateEpochDay=$occurredDateEpochDay")
            }
        }
        return if (params.isEmpty()) "quick_add" else "quick_add?${params.joinToString("&")}"
    }
}

object CategoriesRoute {
    const val route: String = "categories"
}

object OnboardingRoute {
    const val argFromHome: String = "fromHome"
    const val route: String = "onboarding?fromHome={$argFromHome}"

    fun createRoute(fromHome: Boolean = false): String = "onboarding?fromHome=$fromHome"
}

object ReconciliationRoute {
    const val argAccountId: String = "accountId"
    const val route: String = "reconciliation?accountId={$argAccountId}"

    fun createRoute(accountId: String? = null): String {
        return if (accountId.isNullOrBlank()) {
            "reconciliation"
        } else {
            "reconciliation?accountId=$accountId"
        }
    }
}

object RecurringSchedulesRoute {
    const val argConfirmScheduleId: String = "confirmScheduleId"
    const val route: String = "recurring_schedules?confirmScheduleId={$argConfirmScheduleId}"

    fun createRoute(confirmScheduleId: String? = null): String {
        return if (confirmScheduleId.isNullOrBlank()) {
            "recurring_schedules"
        } else {
            "recurring_schedules?confirmScheduleId=$confirmScheduleId"
        }
    }
}

object CsvTransferRoute {
    const val route: String = "csv_transfer"
}
