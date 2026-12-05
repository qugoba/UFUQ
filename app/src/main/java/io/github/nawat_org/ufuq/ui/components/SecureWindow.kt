package io.github.nawat_org.ufuq.ui.components

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import io.github.nawat_org.ufuq.R

/**
 * Blocks screenshots, screen recording and the Recents preview while this is in the composition
 * (`FLAG_SECURE`, SPEC §6H.4). Counted, so moving from the vault grid to the vault player never
 * clears the flag in between.
 */
@Composable
fun SecureWindow() {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val window = activity.window
        val decor = window.decorView
        val holders = (decor.getTag(R.id.secure_window_holders) as? Int ?: 0) + 1
        decor.setTag(R.id.secure_window_holders, holders)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            val left = (decor.getTag(R.id.secure_window_holders) as? Int ?: 1) - 1
            decor.setTag(R.id.secure_window_holders, left)
            if (left <= 0) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
