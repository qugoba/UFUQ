package io.github.nawat_org.ufuq.worker

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds a high-performance Wi-Fi lock while any download runs, on API 29–33 only (§6I.7, developer
 * decision). From API 34 Android turns this lock into a low-latency lock that does nothing with the
 * screen off.
 */
@Singleton
class WifiLockController @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private var holders = 0
    private var lock: WifiManager.WifiLock? = null

    @Synchronized
    fun acquire() {
        if (Build.VERSION.SDK_INT !in Build.VERSION_CODES.Q..Build.VERSION_CODES.TIRAMISU) return
        holders++
        if (holders > 1) return
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return
        @Suppress("DEPRECATION") // Deprecated in API 34, which never reaches this line.
        lock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Ufuq:downloads").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    @Synchronized
    fun release() {
        if (Build.VERSION.SDK_INT !in Build.VERSION_CODES.Q..Build.VERSION_CODES.TIRAMISU) return
        holders = (holders - 1).coerceAtLeast(0)
        if (holders == 0) {
            lock?.takeIf { it.isHeld }?.release()
            lock = null
        }
    }
}
