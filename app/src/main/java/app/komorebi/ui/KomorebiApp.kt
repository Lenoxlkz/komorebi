package app.komorebi.ui

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.komorebi.ui.home.HomeScreen
import app.komorebi.ui.plugins.PluginsScreen
import app.komorebi.ui.settings.SettingsScreen
import app.komorebi.ui.updates.UpdatesScreen
import app.komorebi.ui.web.WebSessionScreen

/** Bottom navigation destinations (spec §9.1). */
private enum class Destination(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Inicio", Icons.Filled.Home),
    Updates("updates", "Novedades", Icons.Filled.Notifications),
    Plugins("plugins", "Plugins", Icons.Filled.Build),
    Settings("settings", "Ajustes", Icons.Filled.Settings),
}

/**
 * App shell: bottom nav over the four main destinations (spec §9.1).
 * The tour (#8), the web session (#6/#7) and the native reader/player (F3)
 * will open on top of this shell.
 */
@Composable
fun KomorebiApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            navController.navigate(destination.route) { launchSingleTop = true }
                        },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Destination.Home.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(Destination.Home.route) {
                HomeScreen(
                    onOpenItem = { item ->
                        val url = item.lastUrl ?: item.url
                        navController.navigate(
                            "web/${Uri.encode(item.pluginId)}" +
                                "?url=${Uri.encode(url)}&itemId=${item.id}",
                        )
                    },
                )
            }
            composable(Destination.Updates.route) { UpdatesScreen() }
            composable(Destination.Plugins.route) {
                PluginsScreen(
                    onOpenPlugin = { plugin ->
                        navController.navigate(
                            "web/${Uri.encode(plugin.id)}?url=${Uri.encode(plugin.baseUrl)}",
                        )
                    },
                )
            }
            composable(Destination.Settings.route) { SettingsScreen() }
            composable(
                route = "web/{pluginId}?url={url}&itemId={itemId}",
                arguments = listOf(
                    navArgument("pluginId") { type = NavType.StringType },
                    navArgument("url") { type = NavType.StringType },
                    navArgument("itemId") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
            ) { entry ->
                WebSessionScreen(
                    pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                    url = Uri.decode(entry.arguments?.getString("url").orEmpty()),
                    itemId = entry.arguments?.getLong("itemId")?.takeIf { it > 0 },
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
