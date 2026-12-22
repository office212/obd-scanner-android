package app.obdscanner.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.obdscanner.R
import app.obdscanner.ui.AppViewModel
import app.obdscanner.ui.connection.ConnectionScreen
import app.obdscanner.ui.dashboard.DashboardScreen
import app.obdscanner.ui.diagnostics.DiagnosticsScreen
import app.obdscanner.ui.fuel.FuelScreen
import app.obdscanner.ui.hud.HudScreen
import app.obdscanner.ui.more.AboutScreen
import app.obdscanner.ui.more.MoreScreen
import app.obdscanner.ui.performance.PerformanceScreen
import app.obdscanner.ui.settings.SettingsScreen
import app.obdscanner.ui.terminal.TerminalScreen
import app.obdscanner.ui.trips.TripDetailScreen
import app.obdscanner.ui.trips.TripsScreen
import app.obdscanner.ui.vehicles.VehicleEditScreen
import app.obdscanner.ui.vehicles.VehiclesScreen

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab("dashboard", R.string.nav_dashboard, Icons.Filled.Speed),
    Tab("trips", R.string.nav_trips, Icons.Filled.Route),
    Tab("fuel", R.string.nav_fuel, Icons.Filled.LocalGasStation),
    Tab("diagnostics", R.string.nav_diagnostics, Icons.Filled.BuildCircle),
    Tab("more", R.string.nav_more, Icons.Filled.MoreHoriz),
)

@Composable
fun AppNav(app: AppViewModel, startRoute: String = "dashboard") {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBar = remember(route) { route == null || tabs.any { it.route == route } }
    Scaffold(
        bottomBar = {
            if (showBar) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = {
                            nav.navigate(t.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, null) },
                        label = { Text(stringResource(t.label), maxLines = 1) },
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        NavHost(nav, startDestination = startRoute, modifier = Modifier.padding(pad)) {
            composable("dashboard") { DashboardScreen(app, onOpenConnection = { nav.navigate("connection") }, onCustomize = { nav.navigate("settings") }) }
            composable("trips") { TripsScreen(onOpenTrip = { nav.navigate("trip/$it") }) }
            composable("trip/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                TripDetailScreen(it.arguments!!.getLong("id"), onBack = { nav.popBackStack() })
            }
            composable("fuel") { FuelScreen() }
            composable("diagnostics") { DiagnosticsScreen(app) }
            composable("more") { MoreScreen(navigate = { r -> nav.navigate(r) }) }
            composable("vehicles") { VehiclesScreen(app, onBack = { nav.popBackStack() }, onEdit = { nav.navigate("vehicle/$it") }) }
            composable("vehicle/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
                VehicleEditScreen(it.arguments!!.getLong("id"), onBack = { nav.popBackStack() })
            }
            composable("connection") { ConnectionScreen(app, onBack = { nav.popBackStack() }) }
            composable("settings") { SettingsScreen(app, onBack = { nav.popBackStack() }) }
            composable("terminal") { TerminalScreen(app, onBack = { nav.popBackStack() }) }
            composable("performance") { PerformanceScreen(app, onBack = { nav.popBackStack() }) }
            composable("hud") { HudScreen(app, onBack = { nav.popBackStack() }) }
            composable("about") { AboutScreen(app.container.dtcKnowledge.curatedCount, app.container.dtcKnowledge.titleCount, onBack = { nav.popBackStack() }) }
        }
    }
}
