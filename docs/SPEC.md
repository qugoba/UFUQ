# Ufuq — Technical Specification

Sections 2–6 of the original spec, kept with their numbers so references like §6I.2 stay valid.
The non-negotiable rules are in [CONTRIBUTING.md](../CONTRIBUTING.md); test results and decisions are in
[PROGRESS.md](PROGRESS.md); UI work is in [DESIGN_BRIEF.md](DESIGN_BRIEF.md).

---

## 2. Tech Stack & Core Libraries
- **Language:** Kotlin 2.x with Coroutines and Flow. AGP 9+ has built-in Kotlin support: do **not** apply `org.jetbrains.kotlin.android` in the app module (it is only declared `apply false` at the root to pin the Kotlin version).
- **Versions:** pinned in `gradle/libs.versions.toml`. Re-verify compatibility (build + tests) before bumping anything.
- **Build locale:** `gradle.properties` runs Gradle and the Kotlin daemon with `-Duser.language=en -Duser.country=US`. With an Arabic system locale, Room's code generator writes Arabic-Indic digits (e.g. `١`) into generated Kotlin and the build fails.
- **UI Framework:** Jetpack Compose with Material Design 3 (Dynamic Color support, Single-Activity architecture).
- **Architecture:** Clean Architecture + MVVM with Unidirectional Data Flow (`StateFlow`).
- **Dependency Injection:** Dagger Hilt.
- **Core Media Engine (Maven Central):** `io.github.junkfood02.youtubedl-android` (modules: `library`, `ffmpeg`, `aria2c`), minimum **`0.18.1`** (bundles QuickJS, yt-dlp 2025.11.12, Python 3.12, FFmpeg 7.1.1). Earlier versions have no JS runtime, and YouTube fails with "No supported JavaScript runtime" / HTTP 403. Source: `github.com/yausername/youtubedl-android` (the `JunkFood02/youtubedl-android` fork is stale at 0.17.2), still published under the `io.github.junkfood02` group. Do **not** use the legacy `com.github.yausername` JitPack artifacts.
- **SDK Levels:** `minSdk 24` (the library's minimum), `targetSdk 35`, `compileSdk` = latest stable (37.2; Compose 1.13 requires at least 37.1).
- **Background Execution:** `WorkManager` (`CoroutineWorker` promoted to a foreground service via `setForeground`, with `ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)` on API 29+).
- **Privacy & Encryption:** Google Tink (`tink-android`, `StreamingAead`), Android Keystore, `androidx.biometric:biometric`, Media3 ExoPlayer (`media3-exoplayer`, `media3-ui`) for in-app playback of vault files.
- **Engine Updates:** the app's own updater (§3) replaces only the `yt-dlp` code. Python, FFmpeg and QuickJS only change when the `youtubedl-android` dependency is bumped, so plan regular app releases too. The library copies its bundled yt-dlp only when no copy exists, so an app update does **not** replace an older yt-dlp on the device; the automatic updates in §3 cover this.
- **Local Persistence:**
  - **Room:** download queue, task statuses, completed history, and custom command templates.
  - **DataStore:** preferences (default resolution, audio format, download directory, `maxConcurrentDownloads`, `aria2c` toggle, `historyEnabled`, `autoUpdateEngine`, vault auto-lock policy).

---

## 3. Critical Engine Requirement: YouTube JavaScript Runtime (EJS)
Since `yt-dlp 2025.11.12`, YouTube extraction needs an external JavaScript runtime (QuickJS or Deno) to solve the signature/`n` challenges.

- `youtubedl-android 0.18.1` ships QuickJS as `libqjs.so` in `nativeLibraryDir`, and `YoutubeDL.executeImpl` adds `--js-runtimes quickjs:<nativeLibraryDir>/libqjs.so` to **every** request. Don't add a second `--js-runtimes`: yt-dlp keeps one path per runtime name and the library's (added last) wins. Deno is **not** bundled.
- The bundled yt-dlp and the official zipimport builds contain the `yt_dlp_ejs` solver scripts, so no `--remote-components` option is needed.
- The bundled QuickJS is `2025-04-26`, the first version with the optimizations yt-dlp requires (older builds take minutes per challenge).
- **Don't rely on the bundled yt-dlp for YouTube:** it got streams without solving a challenge, from clients YouTube may close at any time (PROGRESS.md, 2026-11-30). The app therefore updates yt-dlp automatically.
- **Automatic yt-dlp updates** (`autoUpdateEngine`, default on): before the first extraction, then at most once every 7 days when the app is opened (`ProcessLifecycleOwner`, no background service). The first extraction waits up to 20 s for the first update, once per app process, then continues with the installed version while the update finishes. A failed update is retried the next time the app is opened. The last check time is stored in `noBackupFilesDir`, next to yt-dlp, so a restored backup can't make an old yt-dlp look current. Phase 3 adds the switch and an "Update engine" button (`EngineUpdateScheduler.updateNow()`). Updates contact GitHub, which sees the user's IP address.
- **Don't use the library's `updateYoutubeDL`:** no checksum, no timeout, and it deletes the old file before copying the new one, so an interrupted update can leave a broken yt-dlp. `YtDlpDownloader` checks the release's `SHA2-256SUMS`, and `IdleGate` renames the file into place only while no yt-dlp process started by `YoutubeDLWrapper` runs. The checksum catches damaged downloads, not a compromised release.
- `JsRuntimeConfig` only verifies and logs the runtime (`EngineReport`); it configures nothing.

---

## 4. Package Structure
```text
io.github.nawat_org.ufuq/
├── data/
│   ├── local/
│   │   ├── db/         # Room database, DAO, DownloadTaskEntity
│   │   └── prefs/      # SettingsStore (DataStore)
│   ├── engine/         # YoutubeDLWrapper, JsRuntimeConfig, EngineReport, EngineUpdateScheduler, YtDlpDownloader,
│   │                   # IdleGate, UpdateCheckFile, DownloadCommand, YtDlpOutputParser, YtDlpInfoParser, ProcessTreeKiller
│   ├── storage/        # TaskWorkspace (per-task folders), MediaExporter (Download/Ufuq)
│   ├── cookies/        # CookieStore, NetscapeCookies, CookieSites, TinkCookieCipher (Phase 5)
│   ├── vault/          # VaultKeyManager, VaultCrypto, VaultIndex, VaultRepository, EncryptedDataSource (Phase 4.5)
│   └── repository/     # DownloadRepositoryImpl, MediaInfoRepositoryImpl, InMemoryProgressStore, ConcurrencyController
├── di/                 # Hilt modules
├── domain/
│   ├── model/          # MediaInfo, FormatItem, MediaUrl, DownloadTask, DownloadStatus, DownloadProgress
│   ├── repository/     # Repository interfaces
│   └── usecase/        # FetchMediaInfoUseCase, EnqueueDownloadUseCase, PauseResumeUseCase, UpdateEngineUseCase
├── worker/             # DownloadWorker, NotificationHelper, DownloadActionReceiver, WifiLockController
└── ui/
    ├── main/           # MainActivity, NavHost
    ├── share/          # Transparent ShareActivity + ModalBottomSheet for ACTION_SEND
    ├── screens/        # home, queue, history, vault, settings, cookies
    └── theme/          # Material 3 theme from design/DESIGN.md (Color, Type, Shape, Dimens)
```
Outside the app: `scripts/check_16kb_alignment.py` (§5A), `app/schemas/` (Room schema history).

---

## 5. Build Packaging & Android 14/15 Compliance

### A. APK Size & Native Binary Packaging
- ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86_64`), so each device gets only its own Python/FFmpeg/QuickJS binaries.
- **Release file names:** `./gradlew copyReleaseApks` copies the split APKs to `app/build/outputs/named-apk/release/ufuq-v<version>-<abi>.apk` (debug builds add `-debug`), the names Obtainium and GitHub Releases use. AGP 9 has no supported way to rename its own outputs.
- **Release signing:** GitHub Releases use the developer's key from `keystore.properties` in the project root (git-ignored: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without it release APKs are unsigned and named `…-unsigned.apk`, which F-Droid wants (it builds and signs itself; metadata in `fastlane/metadata/android/`). `-Pufuq.debugSignedRelease=true` signs with the debug key (`…-debugsigned.apk`), only for trying R8 builds on a phone. R8 rules: `app/proguard-rules.pro`.
- Legacy JNI packaging is required, because the binaries are executed from `nativeLibraryDir`:
  ```kotlin
  packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.zip.so" } }
  ```
  Do **not** use the deprecated `android:extractNativeLibs="true"`. `*.zip.so` files are ZIP archives; stripping them only produces errors.
- **16 KB page size:** every 64-bit native library, including those inside the `lib*.zip.so` archives, must have LOAD segments aligned to at least 16 KB (0x4000), or it can't load on 16 KB devices (Android 15+). Run `python scripts/check_16kb_alignment.py <apks>` after every native dependency bump and test on a 16 KB emulator image. The check has no exceptions. 32-bit libraries don't matter (16 KB devices are 64-bit).
- **libwebp swap (youtubedl-android 0.18.1):** the library's `libffmpeg.zip.so` ships 4 KB-aligned libwebp libraries, and FFmpeg can't start on 16 KB devices because `libavcodec` needs two of them (PROGRESS 2026-12-11). The build fixes it, from source, so F-Droid builds get it too (needs the NDK pinned in `libs.versions.toml`):
  - `buildWebpStubs` compiles `native/webp-stub/webp.c` and `webpmux.c` with the NDK's clang into `libwebp.so` and `libwebpmux.so` (same SONAMEs, 16 KB aligned) for every ABI. They export only the 15 libwebp *encoder* functions `libavcodec` imports, and all fail cleanly. WebP thumbnails are decoded by FFmpeg's own decoder, so nothing Ufuq uses changes.
  - As the last step of `merge<Variant>NativeLibs`, `SwapWebpInFfmpeg` (end of `app/build.gradle.kts`) rewrites each merged `libffmpeg.zip.so`: drops `libwebp*`, `libwebpdecoder*`, `libwebpdemux*`, `libsharpyuv*`, adds the two stubs, and copies every other entry raw with commons-compress, which keeps the Unix symlink entries the library's `ZipUtils` relies on. The library unpacks FFmpeg again whenever the zip's size changes, so app updates pick up the new libraries.
  - The build fails if a youtubedl-android update changes the libwebp entries, makes any kept library need a removed one, or imports a libwebp function the stubs lack. Then re-check this section; drop the swap once upstream ships aligned libraries (yausername/youtubedl-android#365).
- Initialize `YoutubeDL` and `FFmpeg` (and `Aria2c` when enabled) on `Dispatchers.IO`.

### B. Foreground Services & Android 15 Six-Hour `dataSync` Limit
- Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (runtime-requested on API 33+), `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, and `WRITE_EXTERNAL_STORAGE` with `maxSdkVersion="28"`.
- WorkManager's service is declared as `dataSync`:
  ```xml
  <service android:name="androidx.work.impl.foreground.SystemForegroundService"
      android:foregroundServiceType="dataSync" tools:node="merge" />
  ```
- **Android 15 `dataSync` limit:** about 6 hours per 24 hours, shared by all the app's `dataSync` services, reset when the user brings the app to the foreground. When it runs out, Android calls `onTimeout()`; failing to stop crashes the app. Starting another one afterwards throws `ForegroundServiceStartNotAllowedException`, and apps targeting 35 can't start one from `BOOT_COMPLETED`.
  - WorkManager 2.12 implements `Service.onTimeout(startId, fgsType)` and stops the workers; don't override the service. `DownloadWorker` catches the cancellation, checks `stopReason == WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT` (API 35+ only; `stopReason` needs API 31), kills the process tree, keeps the `.part` files, sets `PAUSED` and posts a notification with Resume.
  - **Background start restriction (Android 12+):** `setForeground()` throws `ForegroundServiceStartNotAllowedException` when the app is in the background without an exemption (e.g. auto-resume after reconnect, §6I.8). The worker catches it, sets `PAUSED` and posts a "Tap to resume" notification.
  - User-initiated data transfer jobs are a `JobScheduler` API (34+), not a WorkManager feature; evaluate them for long batch queues.

### C. Backups
`dataExtractionRules` (API 31+) and `fullBackupContent` (older) exclude: `cookies/`, `vault/`, `vault-tmp/`, `ytdlp-cache/`, `tasks/` (internal and external), and the Room database (`ufuq.db` with `-shm`, `-wal`, `-journal`), which holds task URLs and titles. yt-dlp and the update check time live in `noBackupFilesDir`.

---

## 6. Core Technical Workflows

### A. Two-Step Extraction & Download Execution
1. **Metadata extraction:** run yt-dlp with `--dump-json` through `YoutubeDLWrapper.execute` on `Dispatchers.IO`, keep the raw JSON (`ExtractedMedia.rawInfoJson`) and parse title, uploader, thumbnail, duration and streams (combined, video-only, audio-only, with codec, bitrate and size). Don't use the library's `getInfo()`: it hides the raw JSON and can't be cancelled.
   - **URLs are untrusted input** (share intent, clipboard): the library appends them to yt-dlp's command line, so text starting with `-` could become an option (e.g. `--exec`). Accept only `http(s)` URLs (`MediaUrl`) and put `--` right before the URL (`YoutubeDLWrapper.newRequest(url)`).
2. **Download:** `DownloadCommand` builds the options: the format selector (e.g. `-f bv*[height<=1080]+ba/b[height<=1080]`), the task folders, the speed rules of §6I, `--embed-thumbnail --add-metadata`, `--no-mtime` (otherwise galleries sort the file by upload date) and `-o "%(title).150B [%(id)s].%(ext)s"` (the byte limit keeps Arabic titles under the 255-byte name limit). `--add-metadata` rewrites the file with FFmpeg, so the saved size differs slightly from the source.
   - **Audio:** download the original stream (M4A/Opus) without conversion. Only when the user picks another format pass `-x --audio-format <mp3|m4a|opus|flac|wav>`.

### B. Concurrency Control (2–3 Active Downloads)
- Don't rely on WorkManager to limit parallel downloads. `ConcurrencyController` gates yt-dlp/FFmpeg runs to `maxConcurrentDownloads` (default 2, maximum 3) to avoid thermal throttling and memory pressure while muxing.
- Unlike a fixed `Semaphore`, it follows the setting while downloads run. Waiting downloads are not served in order. A worker waits for a slot before it becomes a foreground service.

### C. Pause, Resume & Cancel Semantics
yt-dlp can't be suspended, so each action stops the process and keeps or deletes files.
- **Process control:** don't use the library's process ids or `destroyProcessById` (it passes our id to `pstree` as if it were a PID, so FFmpeg, aria2c and QuickJS survive). `ProcessTreeKiller` reads `/proc`, finds every process whose command line contains the task folder path (`TaskWorkspace.processMarker`) and kills it with all descendants, children first. Every yt-dlp run for a task must have the task folder on its command line (the `-P` options do this).
- **Status changes are compare-and-set** (`DownloadTaskDao.transition`): the user's action is written first, then the work is cancelled, and the worker reads the status to decide what to do with the files.
- **Pause:** set `PAUSED`, cancel the unique work (`download-<taskId>`); the worker kills the process tree and keeps the task folder.
- **Resume:** set `QUEUED` and enqueue again (`ExistingWorkPolicy.REPLACE`); `--continue` resumes from the `.part` files. Also allowed for `FAILED` tasks (Retry).
- **Cancel:** set `CANCELED`, cancel the work, wait up to 10 s for it to stop, kill leftover processes, delete the task folder. The row stays with status `CANCELED` (vault tasks: §6H.5).
- **Other stops** (lost network, system stop): the task goes back to `QUEUED`, and WorkManager runs it again when its `CONNECTED` constraint is met. The `dataSync` limit and a refused foreground start set `PAUSED` (§5B).

### D. Two-Stage Storage Strategy (Preventing Gallery Pollution)
Never download into shared storage: `.part` files and unmerged streams would show up in Gallery and Music apps.
1. **Working folder:** `<getExternalFilesDir(null) or filesDir>/tasks/<taskId>/` with `tmp/` (`-P temp:`), `output/` (`-P home:`) and `info.json`. Not `cacheDir`: Android may clear it and destroy paused downloads.
2. **Export:** after yt-dlp exits with code 0, copy the finished file to `Download/Ufuq` through `MediaStore.Downloads` with `IS_PENDING` (API 29+), or by a direct write plus `MediaScannerConnection.scanFile` on API 24–28 (needs `WRITE_EXTERNAL_STORAGE`). Check free space first; the copy briefly needs the space twice. Then delete the task folder. **This copy is the only export path**; there is no `File.renameTo` shortcut.
3. **Startup cleanup:** on app start, delete task folders whose task is not `QUEUED`/`FETCHING`/`DOWNLOADING`/`MUXING`/`PAUSED`/`PENDING_VAULT_ENCRYPTION`/`ENCRYPTING`. Never touch `vault-tmp/` or `vault/` here; the vault has its own cleanup (§6H.5).

### E. Progress Tracking Architecture (Avoid Room Write Amplification)
- Never write progress to Room. Live numbers (phase, downloaded/total bytes, smoothed speed, ETA) stay in memory in `InMemoryProgressStore` (`StateFlow<Map<String, DownloadProgress>>`), published at most every 500 ms per task; phase changes are published at once. Notifications update at most once a second.
- Room is written only on status changes: `QUEUED`, `FETCHING`, `DOWNLOADING`, `MUXING`, `PAUSED`, `PENDING_VAULT_ENCRYPTION`, `ENCRYPTING`, `COMPLETED`, `FAILED`, `CANCELED`.

### F. Cookies & Authenticated Content (Opt-In, Phase 5)
Lets users download content that requires login (private/followers-only posts, age-restricted videos, members-only content), using the user's **own** account.

1. **Two import methods (Settings → Cookies):**
   - **In-app login (WebView, opt-in only):** a minimal `WebView` login screen for a chosen site (YouTube, Instagram, Facebook, X, TikTok + custom URL). After login, read cookies with `CookieManager.getInstance().getCookie(url)` and convert them to **Netscape `cookies.txt`**.
     - `getCookie(url)` returns only `name=value; name2=value2` for that exact URL, without domain, path, expiry, Secure or HttpOnly; don't try to recover them.
     - Query every URL the site needs (e.g. `https://www.youtube.com`, `https://youtube.com`, `https://accounts.google.com`; `https://www.instagram.com`, `https://instagram.com`) and de-duplicate by name.
     - Fill the missing fields with safe defaults: domain `.<registrable domain>` with include-subdomains `TRUE`, path `/`, secure `TRUE` for https, expiry now + 1 year (Unix seconds; `0` marks a session cookie that some loaders drop).
     - Write the `# Netscape HTTP Cookie File` header and tab-separated lines; unit-test the writer against yt-dlp's format. The WebView exists only on this screen, is destroyed on exit, and is never used for browsing or extraction. Use a Chrome user agent so sites don't block the login.
   - **Import `cookies.txt`:** pick a file with `ACTION_OPEN_DOCUMENT`, validate the Netscape format, merge it into the store.
2. **Storage & security:** all profiles in one file, `filesDir/cookies/store`, encrypted with AES-256-GCM (Tink); the keyset (`cookies/key`) is wrapped by an Android Keystore key that needs no unlock, because background downloads use cookies (`TinkCookieCipher`). Never external storage, never logged, excluded from backups together with the login WebView's own `app_webview/`. A store that can't be decrypted (key lost) starts empty. Before a request, the profile is written as a plain copy to `cookies/run/<uuid>.txt` and deleted after the process exits; leftovers are deleted at app start. Never put cookie values in error reports, logs or debug output; redact `Cookie:` headers.
3. **Usage:** add `--cookies <path>` to extraction and download **only** when the URL's site has an enabled profile (`CookieStore.withCookieFile`). A site is the registrable domain, with aliases (`youtu.be` → `youtube.com`, `twitter.com` → `x.com`; `CookieSites`). yt-dlp may rewrite the file at exit: each run gets its own copy, and changed values of the profile's own site are merged back. Cached extractions are dropped when cookies change.
4. **UI:** Settings → Cookies lists profiles (domain, cookie count, import date) with "Login with WebView", "Import cookies.txt", per-profile switches and "Clear all cookies" (also `CookieManager.removeAllCookies`). When a download fails with a login/age/private error ("Sign in to confirm", "login required", "This video is private"), offer to add cookies for that site.
5. **One-time warning dialog:** cookies give the app the same access as being logged in (only use your own accounts); YouTube may rate-limit or flag accounts used this way (recommend a secondary account); YouTube rotates session cookies, so cookies exported from a normal browser tab may stop working quickly (the in-app login avoids this); cookies expire, so log in again when downloads start failing.

### G. History Toggle ("Pause History", Phase 4.5)
- **Setting:** `historyEnabled` (default `true`). Settings → Privacy: "Save download history" switch and "Clear history".
- **When OFF:** on `COMPLETED`, after export, delete the task row and its cached thumbnail. Active tasks stay in Room only while needed for resume and are removed when they finish, fail permanently or are canceled. Home hides "Recent downloads"; History shows "History is paused" with "Enable history". Don't keep the last pasted URL or clipboard suggestion after use.
- **Turning OFF** asks "Also clear existing history?".
- **Clear history** deletes rows and cached thumbnails after confirmation; it deletes the files themselves only if the user ticks "Also delete files" (via `MediaStore`, only files the app created).
- Downloaded files stay in `Download/Ufuq` and visible in the Gallery; hidden files need the Vault.

### H. Encrypted Vault (Locked, Hidden From Other Apps, Phase 4.5)
1. **Entry points:** "Save to encrypted vault" in the format picker / share sheet, "Move to vault" on a History item, and the Vault tab (4th bottom-nav item).
2. **Storage:**
   - Encrypted files live in `filesDir/vault/` (internal, never external storage, never `MediaStore`) with random UUID names; no original names or extensions on disk.
   - Titles, durations, sizes, MIME types and thumbnails are in an encrypted vault index (Tink-encrypted file or separate SQLCipher DB), never in the main Room DB. Thumbnails are encrypted too.
   - `vault/`, `vault-tmp/` and the index are excluded from backups (§5C).
3. **Cryptography:**
   - Content: Tink `StreamingAead` (`AES256_GCM_HKDF_1MB`), so large videos stream and seek.
   - Key: the Tink keyset is encrypted with an AES-256 Android Keystore key created with `setUserAuthenticationParameters(timeout, AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL)` (API 30+; legacy calls below) and `setInvalidatedByBiometricEnrollment(false)`. Use StrongBox when available. Auth-bound AES keys need authentication for encryption too, so creating the vault also asks the user to authenticate.
   - **Tink wiring (Tink 1.24):** `AndroidKeysetManager` / `AndroidKeystoreKmsClient.generateNewAeadKey` create keys **without** user authentication; don't use them. Create the key with `AndroidKeystore.generateNewKeyWithSpec(spec)` (own auth-bound `KeyGenParameterSpec`). In time-bound mode, after `BiometricPrompt` succeeds, use `AndroidKeystore.getAead(alias)` with `TinkProtoKeysetFormat.serializeEncryptedKeyset` / `parseEncryptedKeyset`. In per-use mode (timeout `0`) Tink can't take a `CryptoObject`, so wrap the keyset manually with an AES/GCM `Cipher` passed through `BiometricPrompt.CryptoObject`.
   - Require a secure lock screen (`KeyguardManager.isDeviceSecure`); otherwise explain and block vault creation.
4. **Unlock / lock:**
   - Unlock with `BiometricPrompt` or device PIN/pattern. The decrypted keyset lives in memory only while unlocked.
   - **Keystore auth mode:** time-bound key (recommended): ~30 s validity (`setUserAuthenticationParameters(30, …)` on API 30+, `setUserAuthenticationValidityDurationSeconds(30)` on 24–29), plain `authenticate(promptInfo)`, unwrap right after success; device-credential fallback works on all levels. Per-use key (timeout `0`): the unwrap `Cipher` must go through `BiometricPrompt.CryptoObject`, or it throws `UserNotAuthenticatedException`; `CryptoObject` + `DEVICE_CREDENTIAL` needs API 30+, so this mode is biometric-only on 24–29.
   - Handle `KeyPermanentlyInvalidatedException` (e.g. screen lock removed): the vault files are unrecoverable; say so.
   - Auto-lock (default: immediately when the app goes to background via `ProcessLifecycleOwner`; options 1 min / 5 min) and "Lock now". On lock, drop key references and close players.
   - `FLAG_SECURE` on all vault screens and the vault player.
5. **Downloading into the vault:**
   - Vault tasks use `filesDir/vault-tmp/<taskId>` (internal), are stream-encrypted into `vault/`, and the plaintext folder is deleted. Never export vault downloads to `Downloads` or `MediaStore`.
   - **Vault tasks in Room:** title is the generic "Private download", `thumbnailUrl` is null, and the row is deleted right after encryption succeeds (`ENCRYPTING` → done) or when the task is canceled. Notifications use the generic title, no thumbnail and `VISIBILITY_SECRET`. Vault tasks never appear in History.
   - **Known limit:** the source URL must stay in the Room row while the task is queued, downloading, paused or pending encryption (needed to resume). The database is excluded from backups (§5C), but the URL is readable on a rooted device during that window.
   - If the vault is locked when a vault download finishes, set `PENDING_VAULT_ENCRYPTION`, keep the plaintext in `vault-tmp/<taskId>` and show "Unlock to finish saving". On the next unlock, encrypt every pending task before showing the grid.
   - **Vault cleanup:** delete a `vault-tmp/<taskId>` folder only after its encrypted file is written and verified, or when its task is `CANCELED`/permanently `FAILED`. Never delete folders of `PENDING_VAULT_ENCRYPTION` tasks.
6. **Moving a file in:** stream-encrypt into `vault/`, verify by decrypting the header and size, then delete the original via `MediaStore` (only files the app created; otherwise `MediaStore.createDeleteRequest` on API 30+) and remove its History row.
7. **Viewing:** Media3 ExoPlayer through a custom `DataSource` on Tink's seekable decrypting channel. Store the **plaintext size**, MIME type and duration in the index at encryption time; `DataSource.open()` must honor `DataSpec.position`/`length` against the plaintext size, not `File.length()`. Map `DataSpec.position` to `channel.position(...)`. Never write decrypted content to disk, cache or a `FileProvider` URI; no "Open with another app".
8. **Exporting out:** "Export" decrypts a copy to `Download/Ufuq` after confirming "This file will become visible to other apps", then optionally removes it from the vault.
9. **Warnings when creating the vault:** no recovery (uninstalling, clearing data or removing the screen lock destroys the key and all vault files); the vault protects against other apps and casual access, not a rooted device.
10. **Tests:** encrypt → decrypt round trip, seeking in the middle of a large stream, wrong-key failure, and no plaintext left in `vault-tmp` after a successful save.

### I. Speed Engine ("make downloads fly")
Goal: minimum time from link to file, and the full throughput the connection allows. Benchmark each item on real links (debug-only timing logs: extraction, transfer, mux).

1. **Solve YouTube throttling first:** without the JS runtime (§3) YouTube throttles streams to about playback speed. Also pass `--throttled-rate 100K` so yt-dlp re-extracts when a stream gets throttled.
2. **Zero-wait extraction:**
   - Start extraction the moment a URL arrives (share intent, paste or clipboard detection), before the user taps anything, and cache the result per URL in memory. Extraction takes 13–22 s on a real phone (PROGRESS.md), so this is the biggest perceived-speed gain.
   - Save the JSON as the task's `info.json` (used only if younger than 3 hours, since stream URLs expire) and download with `--load-info-json`, so the download doesn't extract again. If that download fails with a `DownloadError`, yt-dlp retries from the JSON's `webpage_url` by itself.
   - `--cache-dir <filesDir>/ytdlp-cache` is **mandatory** on every request (the library adds `--no-cache-dir` otherwise). It stores some player data, but repeated extractions showed no consistent speedup; `--load-info-json` is the real saving.
   - Extraction runs `--dump-single-json --flat-playlist --no-playlist`: one JSON object, either a video's info (reused by `--load-info-json` as before) or a playlist with flat entries (title, link, duration). "Video in a playlist" links stay on the video. The playlist picker queues each chosen entry as its own task with a height-limited selector (`PlaylistFormats`); entries yt-dlp already extracted (e.g. posts with several videos) keep their own JSON.
3. **Downloader per format:**
   - Fragmented HLS/DASH: native downloader with `-N 8` (passed always; it only affects fragmented formats).
   - YouTube https formats: yt-dlp already uses 10 MiB chunks, so `--http-chunk-size` adds nothing.
   - SponsorBlock (Phase 5, YouTube only, picker switch remembered in settings): `--sponsorblock-remove sponsor,selfpromo,interaction`; cuts by stream copy at keyframes, nothing is re-encoded.
   - Direct single-file media on other sites with range support: `aria2c -x 8 -s 8 -k 1M`, selected as `--downloader libaria2c.so` plus `--downloader dash,m3u8:native` (the library only adds aria2c's CA certificate and progress options for that exact name). Wired behind the opt-in Settings switch (off by default, `DownloadCommand`); never for YouTube (`DownloadCommand.isYouTube`).
4. **Parallel video + audio (experimental, Phase 5):** run two yt-dlp processes (`-f <videoId>` and `-f <audioId>`, both with `--load-info-json`), then merge. Preferred merge: a third run with `-f <videoId>+<audioId> --load-info-json`; single-format runs must use `-o "<name>.f%(format_id)s.%(ext)s"` in the merge run's `temp:` folder so it reuses them (from source; not run on a device yet). Direct FFmpeg (`<nativeLibraryDir>/libffmpeg.so`) needs `LD_LIBRARY_PATH=<noBackupFilesDir>/youtubedl-android/packages/{python,ffmpeg,aria2c}/usr/lib`, which the library keeps private. Keep the single-process path as fallback. **Implemented** behind Settings → Engine → "Parallel video and audio" (off by default): only when the selector starts with an exact `<video>+<audio>` pair and the info JSON is fresh. The two stream runs (`DownloadCommand.streamOptions`) have no post-processing; their progress is summed (`ParallelProgress`). A failed stream run is ignored, and the normal run that follows merges, or downloads and continues what is missing.
5. **No unnecessary CPU work:** never re-encode video; pick pairs that merge as a stream copy (H.264 + AAC → MP4, VP9/AV1 + Opus → MKV/WebM). MP3 conversion is optional because it re-encodes.
6. **Export:** always the `MediaStore` copy of §6D.2. (The `File.renameTo` shortcut was dropped: unverified, and `Android/data` bypasses FUSE while `Download/` doesn't.)
7. **Wi-Fi lock:** on API 29–33 only, hold a `WIFI_MODE_FULL_HIGH_PERF` lock (`WifiLockController`) while any download runs, released when none runs. From API 34 Android replaces it with low-latency mode, which works only with the screen on and the app in the foreground, so no lock on 34+ unless a device test shows a benefit. Below 29: decide after testing.
8. **Resilience on unstable connections:**
   - Always pass `--retries infinite --fragment-retries 10 --retry-sleep linear=1::2 --continue`. Fragment retries are finite because yt-dlp retries fragments on every `HTTPError`, including 403: an expired URL would otherwise retry forever and the fallback in item 2 would never run.
   - The worker has a `NetworkType.CONNECTED` constraint, so downloads stopped by a lost network continue when it returns.
   - Settings → Advanced: "Force IPv4" (`--force-ipv4`) for networks with broken IPv6.
9. **Pipeline the queue:** while one task downloads, extract the next queued one so it starts instantly.
10. **Speed display:** speed smoothed with an exponential moving average (~2 s window), downloaded/total size, ETA from the smoothed speed, and the phase (Extracting, Downloading video, Downloading audio, Merging, Saving), in the app and the notification. With aria2c (no yt-dlp progress), compute speed from the growing file once a second.
