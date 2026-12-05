package io.github.nawat_org.ufuq.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.ui.screens.downloads.DownloadsRoute
import io.github.nawat_org.ufuq.ui.screens.history.HistoryRoute
import io.github.nawat_org.ufuq.ui.screens.home.HomeRoute
import io.github.nawat_org.ufuq.ui.screens.settings.SettingsRoute
import io.github.nawat_org.ufuq.ui.screens.vault.VaultPlayerRoute
import io.github.nawat_org.ufuq.ui.screens.vault.VaultPlayerViewModel
import io.github.nawat_org.ufuq.ui.screens.vault.VaultRoute

/** Bottom navigation destinations (DESIGN_BRIEF §7C.1). */
private enum class Destination(val route: String, @StringRes val label: Int, @DrawableRes val icon: Int) {
    Home("home", R.string.nav_home, R.drawable.ic_home),
    Downloads("downloads", R.string.nav_downloads, R.drawable.ic_download),
    History("history", R.string.nav_history, R.drawable.ic_history),
    Vault("vault", R.string.nav_vault, R.drawable.ic_lock),
}

private const val SETTINGS_ROUTE = "settings"
private const val VAULT_PLAYER_ROUTE = "vault/play/{${VaultPlayerViewModel.ARG_ID}}"

/** Full-screen destinations: no bottom bar. */
private val FULL_SCREEN_ROUTES = setOf(SETTINGS_ROUTE, VAULT_PLAYER_ROUTE)

/** [sharedUrl]: a link from the share sheet's "Open app", shown on Home; [onSharedUrlShown] clears it. */
@Composable
fun UfuqApp(sharedUrl: String? = null, onSharedUrlShown: () -> Unit = {}) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    // Switching tabs keeps each tab's state and doesn't grow the back stack.
    fun openTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(sharedUrl) {
        if (sharedUrl != null && currentRoute != Destination.Home.route) openTab(Destination.Home.route)
    }

    Scaffold(
        // Each screen's own Scaffold handles the top inset; this one only makes room for the bottom bar.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (currentRoute !in FULL_SCREEN_ROUTES) {
                NavigationBar {
                    Destination.entries.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = { openTab(destination.route) },
                            icon = { Icon(painterResource(destination.icon), contentDescription = null) },
                            label = { Text(stringResource(destination.label)) },
                            // Stitch: the active pill uses primary-container (design/DESIGN.md).
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = Destination.Home.route, modifier = Modifier.padding(padding)) {
            composable(Destination.Home.route) {
                HomeRoute(
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                    sharedUrl = sharedUrl,
                    onSharedUrlShown = onSharedUrlShown,
                )
            }
            composable(Destination.Downloads.route) {
                DownloadsRoute(
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                    onGoHome = { openTab(Destination.Home.route) },
                    onOpenVault = { openTab(Destination.Vault.route) },
                )
            }
            composable(Destination.History.route) { HistoryRoute(onOpenSettings = { navController.navigate(SETTINGS_ROUTE) }) }
            composable(Destination.Vault.route) {
                VaultRoute(
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                    onPlay = { item -> navController.navigate("vault/play/${item.id}") },
                )
            }
            composable(VAULT_PLAYER_ROUTE) { VaultPlayerRoute(onBack = { navController.popBackStack() }) }
            composable(SETTINGS_ROUTE) { SettingsRoute(onBack = { navController.popBackStack() }) }
        }
    }
}
