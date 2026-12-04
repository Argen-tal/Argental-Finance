package com.argental.finance.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.argental.finance.ui.screens.accounts.AccountsScreen
import com.argental.finance.ui.screens.analytics.AnalyticsScreen
import com.argental.finance.ui.screens.categories.CategoriesScreen
import com.argental.finance.ui.screens.home.HomeScreen
import com.argental.finance.ui.screens.quickadd.QuickAddScreen
import com.argental.finance.ui.screens.transactions.TransactionsScreen

@Composable
fun ArgentalNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val navigateToTopLevel: (BottomNavDestination) -> Unit = { destination ->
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
        modifier = modifier
    ) {
        composable(route = BottomNavDestination.Home.route) {
            HomeScreen(
                onOpenTransactions = { navigateToTopLevel(BottomNavDestination.Transactions) },
                onOpenAccounts = { navigateToTopLevel(BottomNavDestination.Accounts) }
            )
        }
        composable(route = BottomNavDestination.Transactions.route) {
            TransactionsScreen(
                onOpenCategories = {
                    navController.navigate(CategoriesRoute.route) {
                        launchSingleTop = true
                    }
                }
            )
        }
        composable(route = BottomNavDestination.Analytics.route) {
            AnalyticsScreen()
        }
        composable(route = BottomNavDestination.Accounts.route) {
            AccountsScreen()
        }
        composable(route = QuickAddRoute.route) {
            QuickAddScreen(
                onClose = { navController.popBackStack() }
            )
        }
        composable(route = CategoriesRoute.route) {
            CategoriesScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
