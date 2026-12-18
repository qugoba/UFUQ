package io.github.nawat_org.ufuq.ui.main

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/**
 * The app's own language, independent of the phone's (Settings → Language).
 *
 * Android 13+ keeps it itself (`LocaleManager`, with `locales_config.xml`) and restarts the screens.
 * Older versions have no per-app language: the choice is kept in a small preferences file, read
 * synchronously when a context is created, and every activity and the application wrap their base
 * context with it ([wrap]). No AppCompat needed.
 */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    ARABIC("ar"),
    ENGLISH("en"),
    ;

    companion object {
        private const val PREFS = "app_language"
        private const val KEY_TAG = "tag"

        fun current(context: Context): AppLanguage {
            val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.getSystemService(LocaleManager::class.java)?.applicationLocales?.takeIf { !it.isEmpty }?.get(0)?.language
            } else {
                storedTag(context)
            }
            return entries.firstOrNull { it.tag != null && it.tag == tag } ?: SYSTEM
        }

        /** Applies [language] and redraws [activity] in it. */
        @android.annotation.SuppressLint("AppBundleLocaleChanges")
        fun set(activity: Activity, language: AppLanguage) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Android restarts the activities itself.
                activity.getSystemService(LocaleManager::class.java)?.applicationLocales =
                    LocaleList.forLanguageTags(language.tag.orEmpty())
                return
            }
            activity.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
                if (language.tag == null) remove(KEY_TAG) else putString(KEY_TAG, language.tag)
            }
            // Notifications use the application's resources: switch them now, not at the next start.
            // (Lint's AppBundleLocaleChanges is about Play's split APKs; Ufuq ships whole APKs.)
            val locale = language.tag?.let(Locale::forLanguageTag) ?: systemLocale()
            Locale.setDefault(locale)
            val app = activity.applicationContext.resources
            val config = Configuration(app.configuration).apply { setLocale(locale) }
            @Suppress("DEPRECATION")
            app.updateConfiguration(config, app.displayMetrics)
            activity.recreate()
        }

        /** Below Android 13: [base] with the chosen language. Use in `attachBaseContext`. */
        fun wrap(base: Context): Context {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
            val tag = storedTag(base) ?: return base
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
            return base.createConfigurationContext(config)
        }

        /**
         * Below Android 13 the window keeps the phone's text direction even when [wrap] changed the
         * language (seen on Android 12: English text laid out right to left). Call after
         * `super.onCreate`.
         */
        fun applyLayoutDirection(activity: Activity) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU || storedTag(activity) == null) return
            activity.window.decorView.layoutDirection = activity.resources.configuration.layoutDirection
        }

        private fun storedTag(context: Context): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null)

        private fun systemLocale(): Locale = android.content.res.Resources.getSystem().configuration.locales[0]
    }
}
