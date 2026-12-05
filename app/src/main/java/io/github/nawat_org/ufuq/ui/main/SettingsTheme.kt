package io.github.nawat_org.ufuq.ui.main

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import io.github.nawat_org.ufuq.data.local.prefs.ThemeMode
import io.github.nawat_org.ufuq.ui.theme.UfuqTheme

/** [UfuqTheme] with the user's theme and wallpaper-color choices, for every activity. */
@Composable
fun SettingsTheme(settings: SettingsStore, content: @Composable () -> Unit) {
    val themeMode by settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val dynamicColor by settings.dynamicColor.collectAsStateWithLifecycle(initialValue = false)
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    UfuqTheme(darkTheme = dark, dynamicColor = dynamicColor, content = content)
}
