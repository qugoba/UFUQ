package io.github.nawat_org.ufuq.data.cookies

import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Encrypts the cookie store at rest (SPEC §6F.2). */
interface CookieCipher {
    fun encrypt(plaintext: ByteArray): ByteArray

    /** @throws java.security.GeneralSecurityException if the data or the key is wrong. */
    fun decrypt(ciphertext: ByteArray): ByteArray
}

/** What the Cookies screen lists for one site. */
data class CookieProfile(val site: String, val cookieCount: Int, val importedAt: Long, val enabled: Boolean)

/**
 * The user's cookies, one profile per site (SPEC §6F.2–3). Everything lives in one encrypted file in
 * `filesDir/cookies/`; nothing is logged, and backups exclude the folder.
 *
 * yt-dlp needs a plain cookies.txt, so [withCookieFile] writes a copy for one run, merges back what
 * yt-dlp changed and deletes it.
 */
class CookieStore(
    private val rootProvider: () -> File,
    private val cipher: CookieCipher,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Profile(val site: String, val cookies: List<Cookie>, val importedAt: Long, val enabled: Boolean) {
        fun summary() = CookieProfile(site, cookies.size, importedAt, enabled)
    }

    private val mutex = Mutex()
    private var cache: Map<String, Profile>? = null
    private val profileState = MutableStateFlow<List<CookieProfile>>(emptyList())

    /** Newest import first. Filled after the first call that reads the store, e.g. [refresh]. */
    val profiles: StateFlow<List<CookieProfile>> = profileState.asStateFlow()

    private val root get() = rootProvider()
    private val storeFile get() = File(root, STORE_FILE)
    private val runDir get() = File(root, RUN_DIR)

    suspend fun refresh() {
        locked { }
    }

    /**
     * Adds the cookies of a cookies.txt file, grouped by site.
     *
     * @return the sites that got cookies.
     * @throws IllegalArgumentException if the text isn't a Netscape cookie file.
     */
    suspend fun import(text: String): List<String> {
        val parsed = NetscapeCookies.parse(text)
        val bySite = parsed.groupBy { CookieSites.siteOf(it.host) }
            .filterKeys { it != null }
            .mapKeys { it.key!! }
        require(bySite.isNotEmpty()) { "No cookies for a known site" }
        locked { profiles ->
            bySite.forEach { (site, cookies) ->
                val old = profiles[site]?.cookies.orEmpty()
                profiles[site] = Profile(site, NetscapeCookies.merge(old, cookies), now(), enabled = true)
            }
        }
        return bySite.keys.toList()
    }

    /** Replaces [site]'s cookies with those read from the login screen. */
    suspend fun saveLogin(site: String, cookies: List<Cookie>) {
        require(cookies.isNotEmpty()) { "No cookies" }
        locked { profiles -> profiles[site] = Profile(site, cookies, now(), enabled = true) }
    }

    suspend fun setEnabled(site: String, enabled: Boolean) {
        locked { profiles -> profiles[site]?.let { profiles[site] = Profile(it.site, it.cookies, it.importedAt, enabled) } }
    }

    suspend fun remove(site: String) {
        locked { profiles -> profiles.remove(site) }
    }

    suspend fun clearAll() {
        locked { profiles -> profiles.clear() }
    }

    /** Whether an enabled profile would be used for [url]. */
    suspend fun hasCookiesFor(url: String): Boolean {
        val site = CookieSites.siteOfUrl(url) ?: return false
        return locked { profiles -> profiles[site]?.enabled == true }
    }

    /**
     * Runs [block] with a plain cookies.txt for [url]'s site, or null when there is no enabled
     * profile for it (SPEC §6F.3). yt-dlp may rewrite the file when it exits, so afterwards the
     * changed cookies are merged back; the copy is always deleted.
     */
    suspend fun <T> withCookieFile(url: String, block: suspend (File?) -> T): T {
        val site = CookieSites.siteOfUrl(url)
        val profile = site?.let { s -> locked { profiles -> profiles[s] } }?.takeIf { it.enabled }
            ?: return block(null)
        val copy = withContext(Dispatchers.IO) {
            File(runDir.apply { mkdirs() }, "${UUID.randomUUID()}.txt").apply { writeText(NetscapeCookies.write(profile.cookies)) }
        }
        try {
            return block(copy)
        } finally {
            withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
                val updated = runCatching { NetscapeCookies.parse(copy.readText()) }.getOrNull()
                copy.delete()
                if (updated != null) mergeBack(profile, updated)
            }
        }
    }

    // Only cookies of the profile's own site come back; yt-dlp may also have stored others it met.
    private suspend fun mergeBack(used: Profile, updated: List<Cookie>) {
        val known = used.cookies.mapTo(HashSet()) { it.key }
        val ours = updated.filter { it.key in known || CookieSites.siteOf(it.host) == used.site }
        val merged = NetscapeCookies.merge(used.cookies, ours)
        if (merged == used.cookies) return
        locked { profiles ->
            // The user may have removed or replaced the profile meanwhile.
            val current = profiles[used.site] ?: return@locked
            if (current.importedAt != used.importedAt) return@locked
            profiles[used.site] = Profile(current.site, NetscapeCookies.merge(current.cookies, ours), current.importedAt, current.enabled)
        }
    }

    /** Copies left by a run that was killed with the app. Call at startup, before any download. */
    fun deleteLeftoverCopies() {
        runDir.listFiles()?.forEach { it.delete() }
    }

    /** Runs [block] on the loaded profiles; if it changed them, saves and publishes them. */
    private suspend fun <T> locked(block: (MutableMap<String, Profile>) -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            val current = cache ?: load().also {
                cache = it
                publish(it)
            }
            val working = LinkedHashMap(current)
            val result = block(working)
            if (!sameProfiles(current, working)) {
                save(working)
                cache = working
                publish(working)
            }
            result
        }
    }

    private fun sameProfiles(a: Map<String, Profile>, b: Map<String, Profile>): Boolean =
        a.size == b.size && a.all { (site, profile) -> b[site] === profile }

    private fun publish(profiles: Map<String, Profile>) {
        profileState.value = profiles.values.map { it.summary() }.sortedByDescending { it.importedAt }
    }

    /** A store that can't be decrypted (e.g. the key was lost) is treated as empty. */
    private fun load(): Map<String, Profile> {
        val file = storeFile
        if (!file.isFile) return emptyMap()
        return try {
            decode(cipher.decrypt(file.readBytes()).decodeToString())
        } catch (e: Exception) {
            if (e is IOException) throw e
            file.delete()
            emptyMap()
        }
    }

    private fun save(profiles: Map<String, Profile>) {
        val dir = root.apply { mkdirs() }
        if (profiles.isEmpty()) {
            storeFile.delete()
            return
        }
        val partial = File(dir, "$STORE_FILE.partial")
        partial.writeBytes(cipher.encrypt(encode(profiles).encodeToByteArray()))
        if (!partial.renameTo(storeFile)) {
            storeFile.delete()
            if (!partial.renameTo(storeFile)) throw IOException("Could not save cookies")
        }
    }

    private fun encode(profiles: Map<String, Profile>): String = JsonArray(
        profiles.values.map { p ->
            JsonObject(
                mapOf(
                    "site" to JsonPrimitive(p.site),
                    "importedAt" to JsonPrimitive(p.importedAt),
                    "enabled" to JsonPrimitive(p.enabled),
                    "cookies" to JsonPrimitive(NetscapeCookies.write(p.cookies)),
                ),
            )
        },
    ).toString()

    private fun decode(text: String): Map<String, Profile> =
        Json.parseToJsonElement(text).jsonArray.associate { element ->
            val o = element.jsonObject
            val site = o.getValue("site").jsonPrimitive.content
            site to Profile(
                site = site,
                cookies = NetscapeCookies.parse(o.getValue("cookies").jsonPrimitive.content),
                importedAt = o.getValue("importedAt").jsonPrimitive.long,
                enabled = o.getValue("enabled").jsonPrimitive.boolean,
            )
        }

    companion object {
        private const val STORE_FILE = "store"
        private const val RUN_DIR = "run"
    }
}
