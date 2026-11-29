package app.komorebi.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.komorebi.KomorebiApplication
import app.komorebi.WebLaunch
import app.komorebi.ui.home.HomeScreen
import app.komorebi.ui.player.PlayerScreen
import app.komorebi.ui.plugins.PluginsScreen
import app.komorebi.ui.reader.ReaderScreen
import app.komorebi.ui.settings.SettingsScreen
import app.komorebi.ui.tour.TourScreen
import app.komorebi.ui.update.AppUpdateController
import app.komorebi.ui.update.AppUpdateDialogs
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
 * App shell: bottom nav over the four main destinations (spec §9.1), with
 * the onboarding tour (#8) as a full-screen overlay until `tour_done` is
 * set. The web session (#10) and the native reader/player (F3) open on top
 * of this shell. `webLaunch` carries a notification tap (§9.6): it navigates
 * to the item's web session once, then calls back to consume it.
 */
@Composable
fun KomorebiApp(webLaunch: WebLaunch? = null, onWebLaunchConsumed: () -> Unit = {}) {
    val context = LocalContext.current
    val prefs = (context.applicationContext as KomorebiApplication).prefs
    // Initial true: no tour flash for users who already finished it; on a
    // fresh install DataStore flips it to false within the first frame.
    val tourDone by prefs.tourDone.collectAsState(initial = true)
    // §9.6: unread updates badge on the Novedades tab.
    val unreadUpdates by (context.applicationContext as KomorebiApplication).database
        .updateEventDao()
        .observeUnreadCount()
        .collectAsState(initial = 0)
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // §11 (issue #17): one update controller for the whole app — the
    // throttled open-check lives at the root, the manual button in Settings
    // shares it.
    val updateScope = rememberCoroutineScope()
    val updateController = remember {
        AppUpdateController(
            context = context.applicationContext,
            prefs = prefs,
            scope = updateScope,
        )
    }
    LaunchedEffect(Unit) { updateController.autoCheckIfDue() }

    // Notification tap → straight to the item's web session (§9.6 deep-link).
    LaunchedEffect(webLaunch) {
        webLaunch?.let { launch ->
            val itemPart = launch.itemId?.let { "&itemId=$it" }.orEmpty()
            navController.navigate(
                "web/${Uri.encode(launch.pluginId)}?url=${Uri.encode(launch.url)}$itemPart",
            )
            onWebLaunchConsumed()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    Destination.entries.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                navController.navigate(destination.route) { launchSingleTop = true }
                            },
                            icon = {
                                if (destination == Destination.Updates && unreadUpdates > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge {
                                                Text(unreadUpdates.coerceAtMost(99).toString())
                                            }
                                        },
                                    ) {
                                        Icon(
                                            destination.icon,
                                            contentDescription = destination.label,
                                        )
                                    }
                                } else {
                                    Icon(
                                        destination.icon,
                                        contentDescription = destination.label,
                                    )
                                }
                            },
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
                composable(Destination.Updates.route) {
                    UpdatesScreen(
                        onOpenItem = { pluginId, url, itemId ->
                            navController.navigate(
                                "web/${Uri.encode(pluginId)}" +
                                    "?url=${Uri.encode(url)}&itemId=$itemId",
                            )
                        },
                    )
                }
                composable(Destination.Plugins.route) {
                    PluginsScreen(
                        onOpenPlugin = { pluginId, url ->
                            navController.navigate(
                                "web/${Uri.encode(pluginId)}?url=${Uri.encode(url)}",
                            )
                        },
                    )
                }
                composable(Destination.Settings.route) {
                    SettingsScreen(
                        onCheckForUpdates = { updateController.check(manual = true) },
                    )
                }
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
                        onOpenReader = { pid, pageUrl ->
                            navController.navigate(
                                "reader/$pid?url=${Uri.encode(pageUrl)}",
                            )
                        },
                        onOpenPlayer = { pid, pageUrl ->
                            navController.navigate(
                                "player/$pid?url=${Uri.encode(pageUrl)}",
                            )
                        },
                    )
                }
                composable(
                    route = "reader/{pluginId}?url={url}&itemId={itemId}",
                    arguments = listOf(
                        navArgument("pluginId") { type = NavType.StringType },
                        navArgument("url") { type = NavType.StringType },
                        navArgument("itemId") {
                            type = NavType.LongType
                            defaultValue = -1L
                        },
                    ),
                ) { entry ->
                    ReaderScreen(
                        pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                        url = Uri.decode(entry.arguments?.getString("url").orEmpty()),
                        itemId = entry.arguments?.getLong("itemId")?.takeIf { it > 0 },
                        onBack = { navController.popBackStack() },
                        onFallbackToWeb = { pid, pageUrl, iid ->
                            // §12: extraction failed → the embed session
                            // replaces the reader (back never lands on a
                            // dead reader).
                            navController.navigate(
                                "web/$pid?url=$pageUrl&itemId=${iid ?: -1L}",
                            ) {
                                popUpTo("reader/{pluginId}?url={url}&itemId={itemId}") {
                                    inclusive = true
                                }
                                launchSingleTop = true
                            }
                        },
                    )
                }
                composable(
                    route = "player/{pluginId}?url={url}&itemId={itemId}",
                    arguments = listOf(
                        navArgument("pluginId") { type = NavType.StringType },
                        navArgument("url") { type = NavType.StringType },
                        navArgument("itemId") {
                            type = NavType.LongType
                            defaultValue = -1L
                        },
                    ),
                ) { entry ->
                    PlayerScreen(
                        pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                        url = Uri.decode(entry.arguments?.getString("url").orEmpty()),
                        itemId = entry.arguments?.getLong("itemId")?.takeIf { it > 0 },
                        onBack = { navController.popBackStack() },
                        onFallbackToWeb = { pid, pageUrl, iid ->
                            // §12: sniffing failed → the embed session with
                            // the site's own player replaces this screen.
                            navController.navigate(
                                "web/$pid?url=$pageUrl&itemId=${iid ?: -1L}",
                            ) {
                                popUpTo("player/{pluginId}?url={url}&itemId={itemId}") {
                                    inclusive = true
                                }
                                launchSingleTop = true
                            }
                        },
                    )
                }
            }
        }

        // §9.2: the tour covers the whole shell (nav bar included) until the
        // flag flips; Settings can replay it by clearing `tour_done`.
        if (!tourDone) {
            Surface(modifier = Modifier.fillMaxSize()) {
                TourScreen(onDone = {})
            }
        }

        // §11 (issue #17): update dialogs float above everything — they
        // follow the controller's state wherever in the shell you are.
        AppUpdateDialogs(updateController)
    }
}
