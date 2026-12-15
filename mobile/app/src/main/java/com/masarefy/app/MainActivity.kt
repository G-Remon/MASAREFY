package com.masarefy.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.masarefy.app.ui.screens.AlertsScreen
import com.masarefy.app.ui.screens.AuthScreen
import com.masarefy.app.ui.screens.HomeScreen
import com.masarefy.app.ui.screens.MoreScreen
import com.masarefy.app.ui.screens.PlanScreen
import com.masarefy.app.ui.screens.PurchaseScreen
import com.masarefy.app.ui.screens.ReportScreen
import com.masarefy.app.ui.screens.ReviewScreen
import com.masarefy.app.ui.screens.SettingsScreen
import com.masarefy.app.ui.screens.SetupScreen
import com.masarefy.app.ui.screens.TransactionFormScreen
import com.masarefy.app.ui.screens.TransactionsScreen
import com.masarefy.app.ui.screens.TransferScreen
import com.masarefy.app.ui.theme.MasarefyTheme
import com.masarefy.app.ui.theme.LocalBrand

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as MasarefyApp).container
        val openAlerts = intent?.getStringExtra("open") == "alerts"
        setContent {
            MasarefyTheme {
                val token by container.session.token.collectAsState(initial = "…")
                LaunchedEffect(Unit) { container.client.unauthorized.collect { container.session.logout() } }
                when (token) {
                    "…" -> Unit // لسه بنقرا الجلسة
                    null -> AuthScreen(container)
                    else -> MainNav(container, openAlerts)
                }
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "الرئيسية", Icons.Outlined.Home),
    Tab("transactions", "المعاملات", Icons.Outlined.ReceiptLong),
    Tab("plan", "التخطيط", Icons.Outlined.EventNote),
    Tab("more", "المزيد", Icons.Outlined.MoreHoriz),
)

object Routes {
    const val HOME = "home"; const val TX = "transactions"; const val PLAN = "plan"; const val MORE = "more"
    const val ADD_TX = "tx/new"; const val EDIT_TX = "tx/{id}"; const val REVIEW = "review"; const val SETUP = "setup"
    const val PURCHASE = "purchase"; const val ALERTS = "alerts"; const val SETTINGS = "settings"; const val TRANSFER = "transfer"
    const val REPORT = "report"
    fun editTx(id: String) = "tx/$id"
}

@Composable
private fun MainNav(container: AppContainer, openAlerts: Boolean) {
    val nav = rememberNavController()
    val back by nav.currentBackStackEntryAsState()
    val current = back?.destination?.route
    LaunchedEffect(openAlerts) { if (openAlerts) nav.navigate(Routes.ALERTS) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (current in tabs.map { it.route }) BottomBar(nav, current)
        },
    ) { pad ->
        NavHost(nav, startDestination = Routes.HOME, modifier = Modifier.padding(pad)) {
            composable(Routes.HOME) { HomeScreen(container, nav) }
            composable(Routes.TX) { TransactionsScreen(container, nav) }
            composable(Routes.PLAN) { PlanScreen(container) }
            composable(Routes.MORE) { MoreScreen(container, nav) }
            composable(Routes.ADD_TX) { TransactionFormScreen(container, nav, null) }
            composable(Routes.EDIT_TX, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                TransactionFormScreen(container, nav, it.arguments?.getString("id"))
            }
            composable(Routes.REVIEW) { ReviewScreen(container, nav) }
            composable(Routes.SETUP) { SetupScreen(container, nav) }
            composable(Routes.PURCHASE) { PurchaseScreen(container, nav) }
            composable(Routes.ALERTS) { AlertsScreen(container, nav) }
            composable(Routes.SETTINGS) { SettingsScreen(container, nav) }
            composable(Routes.TRANSFER) { TransferScreen(container, nav) }
            composable(Routes.REPORT) { ReportScreen(container, nav) }
        }
    }
}

@Composable
private fun BottomBar(nav: NavHostController, current: String?) {
    val b = LocalBrand.current
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        tabs.forEach { t ->
            NavigationBarItem(
                selected = current == t.route,
                onClick = {
                    nav.navigate(t.route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true; restoreState = true
                    }
                },
                icon = { Icon(t.icon, null) },
                label = { Text(t.label) },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = b.brand, selectedTextColor = b.brand, indicatorColor = b.brandSoft),
            )
        }
    }
}
