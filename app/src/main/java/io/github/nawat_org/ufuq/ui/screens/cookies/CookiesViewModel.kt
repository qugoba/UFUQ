package io.github.nawat_org.ufuq.ui.screens.cookies

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nawat_org.ufuq.data.cookies.Cookie
import io.github.nawat_org.ufuq.data.cookies.CookieProfile
import io.github.nawat_org.ufuq.data.cookies.CookieStore
import io.github.nawat_org.ufuq.data.local.prefs.SettingsStore
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CookiesUiState(
    val profiles: List<CookieProfile> = emptyList(),
    val warningAccepted: Boolean = false,
)

sealed interface CookiesEvent {
    class Imported(val sites: Int) : CookiesEvent
    data object ImportFailed : CookiesEvent
    class Saved(val site: String) : CookiesEvent
    data object Cleared : CookiesEvent
}

/** Settings → Cookies (SPEC §6F.4, Stitch 07) and the login screen. Never logs cookies (rule 10). */
@HiltViewModel
class CookiesViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val cookies: CookieStore,
    private val settings: SettingsStore,
) : ViewModel() {

    val uiState: StateFlow<CookiesUiState> = combine(cookies.profiles, settings.cookieWarningAccepted) { profiles, accepted ->
        CookiesUiState(profiles, accepted)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CookiesUiState())

    private val events = Channel<CookiesEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    init {
        viewModelScope.launch { cookies.refresh() }
    }

    fun acceptWarning() {
        viewModelScope.launch { settings.acceptCookieWarning() }
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            val event = try {
                val text = withContext(Dispatchers.IO) { readSmallText(uri) }
                CookiesEvent.Imported(cookies.import(text).size)
            } catch (e: IllegalArgumentException) {
                CookiesEvent.ImportFailed
            } catch (e: IOException) {
                CookiesEvent.ImportFailed
            } catch (e: SecurityException) {
                CookiesEvent.ImportFailed
            }
            events.send(event)
        }
    }

    fun setEnabled(site: String, enabled: Boolean) {
        viewModelScope.launch { cookies.setEnabled(site, enabled) }
    }

    fun remove(site: String) {
        viewModelScope.launch { cookies.remove(site) }
    }

    /** The login WebView's own cookies are cleared by the screen, on the main thread. */
    fun clearAll() {
        viewModelScope.launch {
            cookies.clearAll()
            events.send(CookiesEvent.Cleared)
        }
    }

    fun saveLogin(site: String, found: List<Cookie>, onSaved: () -> Unit) {
        viewModelScope.launch {
            cookies.saveLogin(site, found)
            events.send(CookiesEvent.Saved(site))
            onSaved()
        }
    }

    // Cookie files are small; a large file is not one.
    private fun readSmallText(uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open the file")
        return stream.use { input ->
            val bytes = input.readNBytesCompat(MAX_FILE_BYTES + 1)
            if (bytes.size > MAX_FILE_BYTES) throw IllegalArgumentException("Too large for a cookies file")
            bytes.decodeToString()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_FILE_BYTES = 2 * 1024 * 1024
    }
}
