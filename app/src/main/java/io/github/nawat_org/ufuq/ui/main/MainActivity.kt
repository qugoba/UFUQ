package io.github.nawat_org.ufuq.ui.main

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import javax.inject.Inject

/**
 * The single activity (SPEC §2); screens are Compose destinations in [UfuqApp]. A FragmentActivity
 * because `BiometricPrompt` (vault unlock, §6H.4) needs one.
 */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject
    lateinit var settings: SettingsStore

    /** A link handed over by the share sheet's "Open app"; Home shows it once, then clears it. */
    private val sharedUrl = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Not again after a configuration change: Home already has the link.
        if (savedInstanceState == null) sharedUrl.value = intent.getStringExtra(EXTRA_URL)
        setContent {
            SettingsTheme(settings) {
                UfuqApp(sharedUrl = sharedUrl.value, onSharedUrlShown = { sharedUrl.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_URL)?.let { sharedUrl.value = it }
    }

    companion object {
        /** Untrusted like any link: this activity is exported, so Home validates it as a MediaUrl. */
        private const val EXTRA_URL = "io.github.nawat_org.ufuq.extra.URL"

        fun intentWithUrl(context: Context, url: String): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_URL, url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
