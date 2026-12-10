package com.example.vevyl.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.example.vevyl.presentation.ai.AIAssistantScreen
import com.example.vevyl.presentation.budget.BudgetScreen
import com.example.vevyl.presentation.category.CategoryScreen
import com.example.vevyl.presentation.dashboard.DashboardScreen
import com.example.vevyl.presentation.settings.ModelManagementScreen
import com.example.vevyl.presentation.settings.SettingsScreen
import com.example.vevyl.presentation.transactions.TransactionsScreen
import com.example.vevyl.presentation.wallet.WalletScreen
import kotlinx.serialization.Serializable

@Composable
fun VevylNavGraph(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = Screen.Home,
        modifier = modifier
    ) {
        composable<Screen.Home> {
            DashboardScreen(
                onNavigateToAddTransaction = { navController.navigate(Screen.Transactions) },
                onNavigateToWallets = { navController.navigate(WalletRoute) },
                onNavigateToCategories = { navController.navigate(CategoryRoute) },
                onNavigateToAI = { navController.navigate(Screen.AIAssistant) }
            )
        }

        composable<Screen.Transactions> {
            TransactionsScreen()
        }

        composable<Screen.Budget> {
            BudgetScreen()
        }

        composable<Screen.AIAssistant> {
            AIAssistantScreen(
                onNavigateToModelManagement = { navController.navigate(ModelManagementRoute) }
            )
        }

        composable<Screen.Settings> {
            SettingsScreen(
                onNavigateToModelManagement = { navController.navigate(ModelManagementRoute) }
            )
        }

        composable<WalletRoute> {
            WalletScreen()
        }

        composable<CategoryRoute> {
            CategoryScreen()
        }

        composable<ModelManagementRoute> {
            ModelManagementScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
}

@Serializable
object WalletRoute

@Serializable
object CategoryRoute

@Serializable
object ModelManagementRoute
