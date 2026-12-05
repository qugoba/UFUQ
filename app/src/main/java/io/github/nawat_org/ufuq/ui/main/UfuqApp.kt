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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import android.net.Uri
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.nawat_org.ufuq.R
import io.github.nawat_org.ufuq.ui.screens.cookies.CookieLoginRoute
import io.github.nawat_org.ufuq.ui.screens.cookies.CookiesRoute
import io.github.nawat_org.ufuq.ui.screens.cookies.LoginSite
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
private const val ARG_SITE = "site"
private const val ARG_URL = "url"
private const val COOKIES_ROUTE = "cookies?$ARG_SITE={$ARG_SITE}"
private const val COOKIE_LOGIN_ROUTE = "cookies/login?$ARG_SITE={$ARG_SITE}&$ARG_URL={$ARG_URL}"
private const val KEY_SAVED_SITE = "saved_site"

/** Full-screen destinations: no bottom bar. */
private val FULL_SCREEN_ROUTES = setOf(SETTINGS_ROUTE, VAULT_PLAYER_ROUTE, COOKIES_ROUTE, COOKIE_LOGIN_ROUTE)

/** The Cookies screen; [site] (from a "Login required" error) is offered for login first. */
private fun cookiesRoute(site: String?) = if (site == null) "cookies" else "cookies?$ARG_SITE=${Uri.encode(site)}"

/**
 * [sharedUrl]: a link from the share sheet's "Open app", shown on Home; [onSharedUrlShown] clears it.
 * [cookiesSite]: the share sheet's "Add cookies" for that site; [onCookiesSiteShown] clears it.
 */
@Composable
fun UfuqApp(
    sharedUrl: String? = null,
    onSharedUrlShown: () -> Unit = {},
    cookiesSite: String? = null,
    onCookiesSiteShown: () -> Unit = {},
) {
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
    LaunchedEffect(cookiesSite) {
        if (cookiesSite != null) {
            navController.navigate(cookiesRoute(cookiesSite))
            onCookiesSiteShown()
        }
    }
    val openCookies: (String?) -> Unit = { site -> navController.navigate(cookiesRoute(site)) }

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
                    onAddCookies = openCookies,
                )
            }
            composable(Destination.Downloads.route) {
                DownloadsRoute(
                    onOpenSettings = { navController.navigate(SETTINGS_ROUTE) },
                    onGoHome = { openTab(Destination.Home.route) },
                    onOpenVault = { openTab(Destination.Vault.route) },
                    onAddCookies = openCookies,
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
            composable(SETTINGS_ROUTE) {
                SettingsRoute(onBack = { navController.popBackStack() }, onOpenCookies = { openCookies(null) })
            }
            composable(
                COOKIES_ROUTE,
                arguments = listOf(navArgument(ARG_SITE) { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { entry ->
                val savedSite by entry.savedStateHandle.getStateFlow<String?>(KEY_SAVED_SITE, null).collectAsState()
                CookiesRoute(
                    onBack = { navController.popBackStack() },
                    onLogin = { site ->
                        navController.navigate("cookies/login?$ARG_SITE=${Uri.encode(site.site)}&$ARG_URL=${Uri.encode(site.loginUrl)}")
                    },
                    suggestedSite = entry.arguments?.getString(ARG_SITE),
                    savedSite = savedSite,
                    onSavedShown = { entry.savedStateHandle[KEY_SAVED_SITE] = null },
                )
            }
            composable(
                COOKIE_LOGIN_ROUTE,
                arguments = listOf(
                    navArgument(ARG_SITE) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(ARG_URL) { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                val site = entry.arguments?.getString(ARG_SITE)?.let { LoginSite.forSite(it, entry.arguments?.getString(ARG_URL)) }
                if (site == null) {
                    LaunchedEffect(Unit) { navController.popBackStack() }
                } else {
                    CookieLoginRoute(
                        site = site,
                        onClose = { navController.popBackStack() },
                        onSaved = { saved ->
                            navController.previousBackStackEntry?.savedStateHandle?.set(KEY_SAVED_SITE, saved)
                            navController.popBackStack()
                        },
                    )
                }
            }
        }
    }
}
