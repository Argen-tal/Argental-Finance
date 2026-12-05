package com.argental.finance.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.argental.finance.ui.screens.accounts.AccountsScreen
import com.argental.finance.ui.screens.analytics.AnalyticsScreen
import com.argental.finance.ui.screens.categories.CategoriesScreen
import com.argental.finance.ui.screens.home.HomeScreen
import com.argental.finance.ui.screens.onboarding.OnboardingScreen
import com.argental.finance.ui.screens.quickadd.QuickAddScreen
import com.argental.finance.ui.screens.transactions.TransactionsScreen

@Composable
fun ArgentalNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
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
                }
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
        composable(
            route = QuickAddRoute.route,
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
        ) {
            QuickAddScreen(
                onClose = { navController.popBackStack() }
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
