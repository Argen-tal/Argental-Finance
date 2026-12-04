package com.argental.finance.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.argental.finance.ui.screens.accounts.AccountsScreen
import com.argental.finance.ui.screens.analytics.AnalyticsScreen
import com.argental.finance.ui.screens.categories.CategoriesScreen
import com.argental.finance.ui.screens.home.HomeScreen
import com.argental.finance.ui.screens.quickadd.QuickAddShellScreen
import com.argental.finance.ui.screens.transactions.TransactionsScreen

@Composable
fun ArgentalNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = BottomNavDestination.Home.route,
        modifier = modifier
    ) {
        composable(route = BottomNavDestination.Home.route) {
            HomeScreen()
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
            QuickAddShellScreen(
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
