package com.argental.finance.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.argental.finance.domain.model.FlowType
import com.argental.finance.ui.screens.accounts.AccountsScreen
import com.argental.finance.ui.screens.analytics.AnalyticsScreen
import com.argental.finance.ui.screens.categories.CategoriesScreen
import com.argental.finance.ui.screens.csv.CsvImportExportScreen
import com.argental.finance.ui.screens.home.HomeScreen
import com.argental.finance.ui.screens.onboarding.OnboardingScreen
import com.argental.finance.ui.screens.quickadd.QuickAddScreen
import com.argental.finance.ui.screens.reconciliation.ReconciliationScreen
import com.argental.finance.ui.screens.recurring.RecurringSchedulesScreen
import com.argental.finance.ui.screens.transactions.TransactionsScreen

@Composable
fun ArgentalNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    var pendingTransactionsAccountFilterId by rememberSaveable { mutableStateOf<String?>(null) }

    val switchTopLevelTab: (BottomNavDestination) -> Unit = { destination ->
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = BottomNavDestination.Home.route,
        enterTransition = { fadeIn(animationSpec = tween(durationMillis = 180)) },
        exitTransition = { fadeOut(animationSpec = tween(durationMillis = 160)) },
        popEnterTransition = { fadeIn(animationSpec = tween(durationMillis = 180)) },
        popExitTransition = { fadeOut(animationSpec = tween(durationMillis = 160)) },
        modifier = modifier
    ) {
        composable(route = BottomNavDestination.Home.route) {
            HomeScreen(
                onOpenTransactions = { switchTopLevelTab(BottomNavDestination.Transactions) },
                onOpenAccounts = { switchTopLevelTab(BottomNavDestination.Accounts) },
                onOpenBudgetSetup = { fromHome ->
                    navController.navigate(OnboardingRoute.createRoute(fromHome = fromHome)) {
                        launchSingleTop = true
                    }
                },
                onOpenRecurringSchedules = { confirmScheduleId ->
                    navController.navigate(
                        RecurringSchedulesRoute.createRoute(confirmScheduleId = confirmScheduleId)
                    ) {
                        launchSingleTop = true
                    }
                }
            )
        }
        composable(route = BottomNavDestination.Transactions.route) {
            TransactionsScreen(
                onOpenCategories = {
                    navController.navigate(CategoriesRoute.route) {
                        launchSingleTop = true
                    }
                },
                onOpenRecurringSchedules = {
                    navController.navigate(RecurringSchedulesRoute.createRoute()) {
                        launchSingleTop = true
                    }
                },
                onOpenCsvTransfer = {
                    navController.navigate(CsvTransferRoute.route) {
                        launchSingleTop = true
                    }
                },
                externalAccountFilterId = pendingTransactionsAccountFilterId,
                onExternalAccountFilterConsumed = {
                    pendingTransactionsAccountFilterId = null
                }
            )
        }
        composable(route = BottomNavDestination.Analytics.route) {
            AnalyticsScreen()
        }
        composable(route = BottomNavDestination.Accounts.route) {
            AccountsScreen(
                onOpenReconciliation = { accountId ->
                    navController.navigate(ReconciliationRoute.createRoute(accountId)) {
                        launchSingleTop = true
                    }
                }
            )
        }
        composable(
            route = QuickAddRoute.route,
            arguments = listOf(
                navArgument(QuickAddRoute.argFlowType) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument(QuickAddRoute.argSourceAccountId) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument(QuickAddRoute.argDestinationAccountId) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument(QuickAddRoute.argAmountMinorUnits) {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument(QuickAddRoute.argOccurredDateEpochDay) {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            ),
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideInVertically(animationSpec = tween(durationMillis = 240)) { it / 6 }
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 180)) +
                    slideOutVertically(animationSpec = tween(durationMillis = 220)) { it / 6 }
            },
            popEnterTransition = { fadeIn(animationSpec = tween(durationMillis = 180)) },
            popExitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 180)) +
                    slideOutVertically(animationSpec = tween(durationMillis = 220)) { it / 6 }
            }
        ) { backStackEntry ->
            val rawFlowType = backStackEntry.arguments?.getString(QuickAddRoute.argFlowType)
            val prefillFlowType = rawFlowType?.let { name ->
                runCatching { FlowType.valueOf(name) }
                    .getOrNull()
                    ?.takeIf { it != FlowType.RECONCILIATION_ADJUSTMENT }
            }
            val prefillSourceAccountId =
                backStackEntry.arguments?.getString(QuickAddRoute.argSourceAccountId)
            val prefillDestinationAccountId =
                backStackEntry.arguments?.getString(QuickAddRoute.argDestinationAccountId)
            val rawAmount = backStackEntry.arguments?.getLong(QuickAddRoute.argAmountMinorUnits) ?: -1L
            val prefillAmountMinorUnits = rawAmount.takeIf { it > 0L }
            val rawOccurredDate =
                backStackEntry.arguments?.getLong(QuickAddRoute.argOccurredDateEpochDay) ?: -1L
            val prefillOccurredDateEpochDay = rawOccurredDate.takeIf { it >= 0L }

            QuickAddScreen(
                onClose = { navController.popBackStack() },
                prefillFlowType = prefillFlowType,
                prefillSourceAccountId = prefillSourceAccountId,
                prefillDestinationAccountId = prefillDestinationAccountId,
                prefillAmountMinorUnits = prefillAmountMinorUnits,
                prefillOccurredDateEpochDay = prefillOccurredDateEpochDay
            )
        }
        composable(
            route = ReconciliationRoute.route,
            arguments = listOf(
                navArgument(ReconciliationRoute.argAccountId) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            ),
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(durationMillis = 220),
                        initialOffset = { it / 4 }
                    )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        targetOffset = { it / 4 }
                    )
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        initialOffset = { it / 4 }
                    )
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 220),
                        targetOffset = { it / 4 }
                    )
            }
        ) { backStackEntry ->
            val accountId = backStackEntry.arguments?.getString(ReconciliationRoute.argAccountId)
            ReconciliationScreen(
                initialAccountId = accountId,
                onNavigateBack = { navController.popBackStack() },
                onOpenQuickAdd = { flowType, sourceId, destId, amountMinor, occurredDateEpochDay ->
                    navController.navigate(
                        QuickAddRoute.createRoute(
                            flowType = flowType,
                            sourceAccountId = sourceId,
                            destinationAccountId = destId,
                            amountMinorUnits = amountMinor,
                            occurredDateEpochDay = occurredDateEpochDay
                        )
                    ) {
                        launchSingleTop = true
                    }
                },
                onOpenTransactionsForAccount = { filterAccountId ->
                    pendingTransactionsAccountFilterId = filterAccountId
                    switchTopLevelTab(BottomNavDestination.Transactions)
                }
            )
        }
        composable(
            route = RecurringSchedulesRoute.route,
            arguments = listOf(
                navArgument(RecurringSchedulesRoute.argConfirmScheduleId) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            ),
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(durationMillis = 220),
                        initialOffset = { it / 4 }
                    )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        targetOffset = { it / 4 }
                    )
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        initialOffset = { it / 4 }
                    )
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 220),
                        targetOffset = { it / 4 }
                    )
            }
        ) { backStackEntry ->
            val confirmScheduleId =
                backStackEntry.arguments?.getString(RecurringSchedulesRoute.argConfirmScheduleId)
            RecurringSchedulesScreen(
                onNavigateBack = { navController.popBackStack() },
                initialConfirmScheduleId = confirmScheduleId
            )
        }
        composable(
            route = CategoriesRoute.route,
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(durationMillis = 220),
                        initialOffset = { it / 4 }
                    )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        targetOffset = { it / 4 }
                    )
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        initialOffset = { it / 4 }
                    )
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 220),
                        targetOffset = { it / 4 }
                    )
            }
        ) {
            CategoriesScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(
            route = CsvTransferRoute.route,
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(durationMillis = 220),
                        initialOffset = { it / 4 }
                    )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        targetOffset = { it / 4 }
                    )
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        initialOffset = { it / 4 }
                    )
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 220),
                        targetOffset = { it / 4 }
                    )
            }
        ) {
            CsvImportExportScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(
            route = OnboardingRoute.route,
            arguments = listOf(
                navArgument(OnboardingRoute.argFromHome) {
                    type = NavType.BoolType
                    defaultValue = false
                }
            ),
            enterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 200)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(durationMillis = 220),
                        initialOffset = { it / 4 }
                    )
            },
            exitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        targetOffset = { it / 4 }
                    )
            },
            popEnterTransition = {
                fadeIn(animationSpec = tween(durationMillis = 180)) +
                    slideIntoContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 200),
                        initialOffset = { it / 4 }
                    )
            },
            popExitTransition = {
                fadeOut(animationSpec = tween(durationMillis = 160)) +
                    slideOutOfContainer(
                        towards = AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(durationMillis = 220),
                        targetOffset = { it / 4 }
                    )
            }
        ) { backStackEntry ->
            val fromHome = backStackEntry.arguments?.getBoolean(OnboardingRoute.argFromHome) ?: false
            OnboardingScreen(
                onFinished = { navController.popBackStack() },
                canNavigateBack = fromHome,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
