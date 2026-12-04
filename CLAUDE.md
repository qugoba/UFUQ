# CLAUDE.md — Ufuq (أُفُق): Native Android Media Downloader Specification

## 1. Project Overview, Licensing & Distribution
Build a fast, lightweight, ad-free Android video and audio downloader following the native architecture of **Seal** and **YTDLnis**.

- **App name:** **أُفُق** (Arabic) / **Ufuq** (English, Latin script). Use "أُفُق" in Arabic UI strings and "Ufuq" in English strings, file paths, the repo and the package name.
- **Publisher:** **آفاق جديدة · New Horizons** (the developer's team). Show "من آفاق جديدة / by New Horizons" on the About screen and in the README.
- **Package name:** **`io.github.Anas.ufuq`** (confirmed by the developer; used for `namespace`, `applicationId` and the source folders). Package segments must be valid Java identifiers (no hyphens).
- **Public folder name:** `<AppName>` everywhere in this spec means `Ufuq` (e.g. `Downloads/Ufuq`).
- **Logo ("dusk bird"):** a bird shaped like a downward chevron (= download arrow) gliding toward a half sun setting on the horizon, with two reflection lines below. Colors: background `#E8743B` (dusk orange), sun and reflections `#FFD08A`, bird and horizon `#3A1F12`. Source SVGs live in `design/logo/`:
  - `ufuq-logo.svg`: full icon (README, store listing, About screen).
  - `ufuq-adaptive-background.svg` + `ufuq-adaptive-foreground.svg`: Android adaptive icon layers (foreground already scaled into the 66dp safe zone of the 108dp canvas). Convert to Vector Drawables (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`) and wire them in `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`.
  - `ufuq-monochrome.svg`: single-color layer for Android 13+ themed icons (`<monochrome>` in the adaptive icon XML).
  - Also use the bird + horizon shape (monochrome) as the notification small icon (`ic_stat_ufuq`, white on transparent).

- **Zero Bloat:** No embedded WebView browsers for browsing or extraction (the only WebView is the opt-in cookie-login screen, see §6F), no analytics, no ad SDKs, and no persistent idle background services.
- **Compliance:** Target only publicly accessible media streams supported by `yt-dlp`. Do not implement DRM circumvention (Widevine/PlayReady).
- **License:** **GPL-3.0** (mandatory due to `youtubedl-android` licensing; the full source code will be open-source).
- **Distribution Target:** GitHub Releases (Obtainium-compatible) and F-Droid. Do not optimize for Google Play Store distribution, as Play policies prohibit YouTube downloaders.

---

## 2. Tech Stack & Core Libraries
- **Language:** Kotlin 2.x with Coroutines and Flow. AGP 9+ has built-in Kotlin support: do **not** apply `org.jetbrains.kotlin.android` in the app module (it is only declared `apply false` at the root to pin the Kotlin version).
- **Verified versions:** the pinned versions live in `gradle/libs.versions.toml`. This set passes `assembleDebug` and `lintDebug` together (2026-12-04) and runs on an Android 15 emulator and an Android 12 phone; release/R8 builds are not tested yet. Re-verify before bumping.
- **Build locale:** `gradle.properties` runs Gradle and the Kotlin daemon with `-Duser.language=en`. With an Arabic system locale, Room's code generator writes Arabic-Indic digits (e.g. `١`) into generated Kotlin and the build fails. Keep these flags.
- **UI Framework:** Jetpack Compose with Material Design 3 (Dynamic Color support, Single-Activity architecture).
- **Architecture:** Clean Architecture + MVVM with Unidirectional Data Flow (`StateFlow`).
- **Dependency Injection:** Dagger Hilt.
- **Core Media Engine (Maven Central):** `io.github.junkfood02.youtubedl-android` (modules: `library`, `ffmpeg`, `aria2c`) — minimum version **`0.18.1`** (Nov 2025; bundles QuickJS, yt-dlp 2025.11.12, Python 3.12, FFmpeg 7.1.1). Versions before 0.18.1 have no JS runtime and YouTube fails with "No supported JavaScript runtime" / HTTP 403. Source lives in `github.com/yausername/youtubedl-android` (the `JunkFood02/youtubedl-android` fork is stale at 0.17.2) but is still published under the `io.github.junkfood02` group. Do **not** use the legacy `com.github.yausername` JitPack artifacts.
- **SDK Levels:** `minSdk 24` (matches the library's `minSdk 24`), `targetSdk 35`, `compileSdk` = latest stable (37.2 as of 2026-11; Compose 1.13 requires at least 37.1).
- **Background Execution:** Android `WorkManager` 2.10+ (`CoroutineWorker` promoted to Foreground Service via `setForeground`, passing `ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)` on API 29+).
- **Privacy & Encryption:** Google Tink (`com.google.crypto.tink:tink-android`, `StreamingAead`), Android Keystore, `androidx.biometric:biometric`, Media3 ExoPlayer (`androidx.media3:media3-exoplayer`, `media3-ui`) for in-app playback of vault files. Verify latest stable versions.
- **Engine Updates:** The app's own updater (§3) replaces only the `yt-dlp` code. The bundled Python, FFmpeg and JS runtime only change when the `youtubedl-android` dependency is bumped, so plan for regular app releases as well. The library copies its bundled yt-dlp only when no copy exists yet, so an app update does **not** replace an older yt-dlp already on the device. The automatic updates in §3 cover this.
- **Local Persistence:**
  - **Room Database:** Persistent download queue metadata, discrete task statuses, completed history, and custom command templates.
  - **Jetpack DataStore:** User preferences (default resolution, audio format, download directory, concurrent download cap, optional `aria2c` toggle, `historyEnabled`, `autoUpdateEngine`, vault auto-lock policy).

---

## 3. Critical Engine Requirement: YouTube JavaScript Runtime (EJS)
Starting with `yt-dlp 2025.11.12`, YouTube extraction requires an external JavaScript runtime (e.g., **QuickJS** or **Deno**) to solve JS signature/n-parameter challenges; running without one is deprecated and will break YouTube downloads.

**Resolved (verified 2026-11-27 against the library source):** `youtubedl-android 0.18.1` ships QuickJS as `libqjs.so` in `nativeLibraryDir`, and `YoutubeDL.executeImpl` automatically adds `--js-runtimes quickjs:<nativeLibraryDir>/libqjs.so` to **every** request (`getInfo` and `execute`). No extra wiring is needed; do not add a second `--js-runtimes` option. Deno is **not** bundled.
- The yt-dlp 2025.11.12 file inside the 0.18.1 AAR contains the `yt_dlp_ejs` solver scripts (checked in the AAR), so no `--remote-components` option is needed. The official zipimport builds bundle them too; confirmed with 2026.11.23 (`yt_dlp_ejs` 0.8.0).
- **Speed:** yt-dlp warns that QuickJS builds older than `2025-04-26` can take *minutes* per challenge. The bundled arm64 build reports exactly `2025-04-26`, so it has those optimizations. Real phone speed is still unmeasured; only an x86_64 emulator has been tested.
- **Phase 1 result (Android 15 x86_64 emulator, 2026-11-30):** after updating to yt-dlp 2026.11.23 (`yt_dlp_ejs` 0.8.0), QuickJS solved YouTube's challenge, and samples of 1080p video and audio downloaded. The bundled 2025.11.12 also downloaded them, but **without** solving a challenge: yt-dlp skipped some `web` formats because YouTube forces SABR there, so the streams must have come from another client (probably `android_sdkless`). That may stop working at any time, so don't rely on the bundled version for YouTube. The app therefore updates yt-dlp automatically (see below).
- **Automatic yt-dlp updates (developer decision, 2026-11-30; `autoUpdateEngine` in DataStore, default on):** before the first extraction, then at most once every 7 days when the app is opened (`ProcessLifecycleOwner`, no background service). The first extraction waits for the first update for up to 20 s, once per app process, then continues with the installed version while the update finishes. A failed update is tried again the next time the app is opened. The last check time is stored in `noBackupFilesDir`, next to yt-dlp, so a restored backup can't make an old yt-dlp look current. Phase 3 adds the on/off switch and the manual "Update engine" button (`EngineUpdateScheduler.updateNow()`). Updates contact GitHub, which sees the user's IP address.
- **Don't use the library's `updateYoutubeDL`:** it has no checksum, its release request has no timeout, and it deletes the old file before copying the new one, so an interrupted update can leave a broken yt-dlp that the library won't repair. `YtDlpDownloader` checks the file against the release's `SHA2-256SUMS`, and `IdleGate` renames it into place only while no yt-dlp process started by `YoutubeDLWrapper` is running. **Run every yt-dlp call through `YoutubeDLWrapper.execute`**, including Phase 2 downloads. The checksum catches damaged downloads, not a compromised release.
- **Open risk:** a future yt-dlp may stop supporting the bundled Python or QuickJS. There is no startup check or rollback after an update yet.
- **Open decision:** if the connection drops while yt-dlp downloads YouTube's player code (about 0.8 MB), it only warns `n challenge solving failed` and returns fewer formats. This happened in 2 of 6 logged emulator runs on an unstable connection; QuickJS solved the challenge in the other 4. Decide whether to retry the extraction when this warning appears. If it is slow, passing another `quickjs:<path>` does **not** work: yt-dlp keeps one path per runtime name and the library appends its own `--js-runtimes` last, so the library's path wins. Options to evaluate then: override `libqjs.so` with a newer build at packaging time, or bundle a higher-priority runtime (`deno`/`node`).
- `JsRuntimeConfig` (§4) therefore only verifies and logs the runtime; it does not configure it.

---

## 4. Package Structure
```text
io.github.Anas.ufuq/
├── data/
│   ├── local/
│   │   ├── db/         # Room Database, DAOs, DownloadTaskEntity
│   │   └── prefs/      # Jetpack DataStore preferences
│   ├── engine/         # YoutubeDLWrapper, JsRuntimeConfig, EngineUpdateScheduler, YtDlpDownloader, IdleGate, DownloadCommand, YtDlpOutputParser, ProcessTreeKiller
│   ├── storage/        # TaskWorkspace (per-task folders), MediaExporter (Download/Ufuq)
│   ├── cookies/        # CookieStore, NetscapeCookieWriter/Parser, CookieProfileRepository
│   ├── vault/          # VaultKeyManager, VaultCrypto (Tink StreamingAead), VaultIndex, VaultRepository, EncryptedDataSource
│   └── repository/     # DownloadRepositoryImpl, InMemoryProgressStore, ConcurrencyController
├── di/                 # Hilt modules
├── domain/
│   ├── model/          # MediaInfo, FormatItem, DownloadTask, DownloadStatus, DownloadProgress
│   ├── repository/     # Repository interfaces
│   └── usecase/        # FetchMediaInfoUseCase, EnqueueDownloadUseCase, PauseResumeUseCase, UpdateEngineUseCase
├── worker/
│   ├── DownloadWorker.kt       # CoroutineWorker with ForegroundInfo & timeout handling
│   ├── NotificationHelper.kt   # Progress, pause/cancel actions, completion notifications
│   ├── DownloadActionReceiver.kt  # Notification buttons (not exported)
│   └── WifiLockController.kt   # §6I.7
└── ui/
    ├── main/           # MainActivity, NavHost
    ├── share/          # Transparent ShareActivity + ModalBottomSheet for ACTION_SEND
    ├── screens/
    │   ├── home/       # URL input, clipboard auto-detect, quick paste, format picker
    │   ├── queue/      # Active/paused downloads observing in-memory StateFlow progress
    │   ├── history/    # Completed files with open/share intents
    │   ├── vault/      # VaultLockScreen (BiometricPrompt), VaultGrid, VaultPlayer (Media3)
    │   ├── settings/   # Format defaults, concurrency limit, aria2c opt-in, privacy & vault, OTA yt-dlp updater
    │   └── cookies/    # Cookie profiles list, WebView login screen, cookies.txt import
    └── theme/          # Material 3 theme built from design/DESIGN.md (Color, Type, Shape, Dimens)
```

---

## 5. Build Packaging & Android 14/15 Compliance

### A. APK Size & Native Binary Packaging (AGP 8+)
- Enable ABI splits (`arm64-v8a`, `armeabi-v7a`, `x86_64`) in `app/build.gradle.kts` so each device installs only its matching native Python/FFmpeg/JS binaries.
- Configure legacy JNI packaging in `app/build.gradle.kts` (required for executing native `youtubedl-android` binaries):
  ```kotlin
  packaging {
      jniLibs {
          useLegacyPackaging = true
      }
  }
  ```
  Do **not** use the deprecated `android:extractNativeLibs="true"` attribute in `AndroidManifest.xml`.
- Initialize `YoutubeDL`, `FFmpeg`, and (if enabled) `Aria2c` asynchronously on `Dispatchers.IO`.

### B. Foreground Services & Android 15 Six-Hour `dataSync` Limit
- Declare permissions in `AndroidManifest.xml`: `INTERNET`, `POST_NOTIFICATIONS` (runtime-requested on API 33+), `FOREGROUND_SERVICE`, and `FOREGROUND_SERVICE_DATA_SYNC`.
- Explicitly declare WorkManager's foreground service type in `AndroidManifest.xml`:
  ```xml
  <service
      android:name="androidx.work.impl.foreground.SystemForegroundService"
      android:foregroundServiceType="dataSync"
      tools:node="merge" />
  ```
- **Android 15 (API 35) `dataSync` Quota Handling:** Android 15 enforces a cumulative 6-hour limit per 24 hours on `dataSync` foreground services and invokes `onTimeout()` once exhausted; failing to stop causes a fatal crash (`RemoteServiceException`). The limit is shared by all the app's `dataSync` services and resets when the user brings the app to the foreground. Starting another one after it is exhausted throws `ForegroundServiceStartNotAllowedException`, and apps targeting 35 can't start one from `BOOT_COMPLETED`.
  - Handle worker cancellation/timeout gracefully inside `DownloadWorker` (catch `CancellationException`, then inspect `stopReason`, e.g. `WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT` — verify the exact constant in the WorkManager version used): destroy the active `yt-dlp` subprocess cleanly, keep `.part` files intact in the task's working directory, transition the task to `PAUSED` in Room, and surface an actionable notification allowing the user to resume.
  - WorkManager 2.12.0 (checked in the published artifact) implements `Service.onTimeout(startId, fgsType)` in `SystemForegroundService` and stops the affected workers, so the worker only has to react to cancellation; it must not override the service.
  - **Background start restriction (Android 12+):** `setForeground()` throws `ForegroundServiceStartNotAllowedException` when the app is in the background and has no exemption. This affects auto-resume on reconnect (§6I.8) and the queue pipeline (§6I.9). Catch it, keep the task `QUEUED`/`PAUSED`, and post a "Tap to resume" notification instead of crashing.
  - Evaluate whether long batch queues should also expose a fallback or user-initiated data transfer job strategy where appropriate (UIDT jobs are a `JobScheduler` API on 34+, not a WorkManager feature).

---

## 6. Core Technical Workflows

### A. Two-Step Extraction & Download Execution
1. **Metadata Extraction (`getInfo`):**
   - Execute `YoutubeDL.getInstance().getInfo(request)` on `Dispatchers.IO`.
   - Parse title, uploader, thumbnail URL, duration, and available streams (combined, video-only, audio-only with codec, bitrate, and estimated size).
   - `getInfo()` returns only a parsed `VideoInfo` (no raw JSON) and runs without a process ID, so it can't be cancelled with `destroyProcessById`. Because §6I.2 needs the raw JSON, call `execute(request, processId)` with `--dump-json` instead, save `response.out`, and parse that.
   - **URLs are untrusted input** (share intent, clipboard): the library appends them to the yt-dlp command line, so text starting with `-` could be parsed as an option (e.g. `--exec`). Accept only `http(s)` URLs and add `--` right before the URL (`addCommands(listOf("--"))`).
2. **Download Execution (`execute`):**
   - Build `YoutubeDLRequest(url)` with the selected format selector (e.g., `-f bestvideo[height<=1080]+bestaudio/best`).
   - **Acceleration:** Follow the Speed Engine rules in §6I (automatic downloader choice per format: `-N 8` for fragmented formats, `--http-chunk-size 10M` for YouTube, aria2c only for direct non-YouTube files).
   - **Audio Extraction:** Default: download the original audio stream (M4A/Opus) without conversion. Only when the user picks another format pass `-x --audio-format <mp3|flac|…>`. Always add `--embed-thumbnail --add-metadata`.
   - `--add-metadata` rewrites the file with FFmpeg, so the saved size differs slightly from the source size. Phase 2 also passes `--no-mtime` (otherwise galleries sort the file by upload date) and `-o "%(title).150B [%(id)s].%(ext)s"` (byte limit keeps Arabic titles under the 255-byte name limit). The full option list is in `DownloadCommand`.

### B. Concurrency Control (2–3 Active Downloads)
- Do **not** rely on `WorkManager` alone to limit parallel downloads.
- Gate active `yt-dlp`/`FFmpeg` execution in `DownloadRepository` (or a dedicated `DownloadConcurrencyManager`) using a Kotlin Coroutines `Semaphore` configured to the user's limit (default `2`, maximum `3`) to prevent CPU thermal throttling and memory pressure during `FFmpeg` muxing.
- **Implemented as `ConcurrencyController`** (not a fixed `Semaphore`) so the limit (`maxConcurrentDownloads` in DataStore) can change while downloads run. Waiting downloads are not served in order (no FIFO); a worker waits for a slot before it becomes a foreground service.

### C. Pause, Resume & Cancel Semantics
`yt-dlp` does not support native process suspension. Implement explicit lifecycle controls:
- **Process ID:** Always start downloads with `YoutubeDL.getInstance().execute(request, processId = taskId, callback)` so the process can be targeted later.
- **Don't use the library's process ids or `destroyProcessById`:** it passes our id string to `pstree` as if it were an OS PID, so child processes (FFmpeg, aria2c, QuickJS) survive a pause or cancel. Instead `ProcessTreeKiller` reads `/proc`, finds every process whose command line contains the task's folder path (`TaskWorkspace.processMarker`), and kills it with all descendants, children first. Every yt-dlp run for a task must therefore have the task folder on its command line (the `-P` options do this).
- **Status changes are compare-and-set in Room** (`DownloadTaskDao.transition`): the user's action is written first, then the work is cancelled, and the worker reads the status to decide what to do with the files. This prevents a pause or cancel from racing with completion.
- **Pause:** set `PAUSED`, cancel the unique work (`download-<taskId>`); the worker kills the process tree and keeps the task folder.
- **Resume:** set `QUEUED` and enqueue again (`ExistingWorkPolicy.REPLACE`); yt-dlp's `--continue` resumes from the `.part` files. Also allowed for `FAILED` tasks (Retry).
- **Cancel:** set `CANCELED`, cancel the work, wait up to 10 s for it to finish, kill leftover processes, delete the task folder. The row is kept with status `CANCELED`.
- **Other stops** (lost network, system stop): the task goes back to `QUEUED` and WorkManager runs it again when its `CONNECTED` constraint is met (§6I.8). The `dataSync` time limit (Android 15+) and a refused foreground-service start (Android 12+) set `PAUSED` and post a notification with Resume.

### D. Two-Stage Storage Strategy (Preventing Gallery Pollution)
Never download directly into public shared storage, as `.part` files and unmuxed `FFmpeg` streams will pollute the Android Gallery and Music apps.
1. **Stage 1 (App-Specific Working Dir):** Download and mux inside `<workDir>/<taskId>` where `workDir = context.getExternalFilesDir(null)/tasks` (fallback: `context.filesDir/tasks`), using `-P temp:<workDir>/<taskId>/tmp` and `-P home:<workDir>/<taskId>/output`. Do **not** use `cacheDir`: the system may wipe it under low storage, destroying paused `.part` files, and it is often too small for large videos.
2. **Stage 2 (Export):** After `yt-dlp` exits with code `0`, copy the final file to `Downloads/<AppName>` (via `MediaStore.Downloads` with `IS_PENDING` on API 29+; direct write plus `MediaScannerConnection.scanFile` on API 24–28, which needs `WRITE_EXTERNAL_STORAGE` with `maxSdkVersion="28"`), then delete `<workDir>/<taskId>`. Check free space before export, since the copy temporarily doubles disk usage.
3. **Startup Cleanup:** On app start, delete working directories whose tasks are not `QUEUED`/`DOWNLOADING`/`MUXING`/`PAUSED`/`PENDING_VAULT_ENCRYPTION` in Room. Never touch `context.filesDir/vault-tmp/` or `vault/` from this generic cleanup; the vault has its own cleanup (§6H.5).

### E. Progress Tracking Architecture (Avoid Room Write Amplification)
- Do **not** write progress percentages to Room every 500ms.
- Maintain live ephemeral metrics (`progressPercent`, `speedText`, `etaSeconds`, `currentPhase`) strictly **in memory** inside a `StateFlow<Map<String, DownloadProgress>>` (keyed by `taskId`) hosted by `DownloadRepository`, throttled to ~500ms for Compose UI and Foreground Notification updates.
- Write to **Room** only on discrete state transitions: `QUEUED`, `FETCHING`, `DOWNLOADING`, `MUXING`, `PAUSED`, `PENDING_VAULT_ENCRYPTION`, `ENCRYPTING`, `COMPLETED`, `FAILED`, `CANCELED`.

### F. Cookies & Authenticated Content (Opt-In)
Lets users download content that requires login (private/followers-only posts, age-restricted videos, members-only content), using the user's **own** account and access rights.

1. **Two import methods (Settings → Cookies):**
   - **In-app login (WebView, opt-in only):** Open a minimal `WebView` login screen for a chosen site (preset list: YouTube, Instagram, Facebook, X, TikTok + custom URL). After login, read cookies with `CookieManager.getInstance().getCookie(url)` and convert them to **Netscape `cookies.txt` format**.
     - `getCookie(url)` returns only `name=value; name2=value2` for cookies matching that exact URL. It does **not** return domain, path, expiry, Secure or HttpOnly flags; do not try to recover them.
     - Query every URL the site needs (e.g. `https://www.youtube.com`, `https://youtube.com`, `https://accounts.google.com`; `https://www.instagram.com`, `https://instagram.com`) and de-duplicate by name.
     - Fill the missing Netscape fields with safe defaults: domain = `.<registrable domain>` with include-subdomains `TRUE`, path `/`, secure `TRUE` for https, expiry = now + 1 year (Unix seconds; avoid `0`, which marks a session cookie that some loaders drop).
     - Write the `# Netscape HTTP Cookie File` header and tab-separated lines; unit-test the writer against yt-dlp's expected format. The WebView exists only on this screen and is destroyed on exit; it is never used for browsing or extraction. Use a desktop/mobile Chrome user agent so sites don't block the embedded login.
   - **Import `cookies.txt` file:** Pick a file via the Storage Access Framework (`ACTION_OPEN_DOCUMENT`), validate the Netscape header/format, and merge it into the store.
2. **Storage & security:**
   - Store one cookie file per profile under `context.filesDir/cookies/` (app-private, never external storage, never logged).
   - Exclude it from backups via `dataExtractionRules` (API 31+) and `fullBackupContent` (older).
   - Optionally encrypt at rest; decrypt to a temp file just before a request and delete it after the process exits.
   - Never write cookie values into error reports, logs, or the shared debug output; redact `Cookie:` headers.
3. **Usage in requests:**
   - Add `--cookies <path>` to both `getInfo` and `execute` requests **only** when cookies are enabled and the URL's domain matches a stored profile (per-domain toggle in Settings).
   - yt-dlp may rewrite the cookie file at exit; pass a per-request copy and merge updated values back into the store afterward.
4. **UI:**
   - Settings → Cookies: list of profiles (domain, cookie count, import date), "Login with WebView", "Import cookies.txt", per-profile enable/disable, "Clear all cookies" (also calls `CookieManager.removeAllCookies`).
   - When a download fails with a login/age/private-content error (e.g. "Sign in to confirm", "login required", "This video is private"), show an actionable message offering to add cookies for that site.
5. **Warnings shown to the user (one-time dialog):**
   - Cookies give the app the same access as being logged in; only import cookies from accounts you own.
   - Using account cookies with YouTube can get the account rate-limited or flagged; recommend a secondary account.
   - YouTube rotates session cookies; cookies exported from a normal browser tab may stop working quickly. Logging in through the in-app WebView avoids this.
   - Cookies expire; re-login when downloads start failing again.

### G. History Toggle ("Pause History")
A user-controlled switch to keep no record of downloads.

- **Setting:** `historyEnabled` in DataStore (default `true`). Settings → Privacy: "Save download history" switch + "Clear history" action.
- **When OFF:**
  - On `COMPLETED`, after the file is exported, delete the task's `DownloadTaskEntity` row and its cached thumbnail. Nothing about the download remains in the app (title, URL, thumbnail, size).
  - Active tasks still exist in Room while queued/downloading/paused (required for resume) and are removed as soon as they finish, fail permanently or are canceled.
  - Home hides the "Recent downloads" section; the History tab shows the "History is paused" empty state with an "Enable history" button.
  - Do not keep the last pasted URL or clipboard suggestion after use.
- **Turning OFF** asks: "Also clear existing history?" (yes/no).
- **Clear history:** deletes all history rows and cached thumbnails after confirmation. It never deletes the downloaded files themselves unless the user ticks an explicit "Also delete files" checkbox (then delete via `MediaStore`, only files the app created).
- Downloaded files stay in `Downloads/<AppName>` and remain visible in the Gallery; for hidden files the user must use the Vault (§6H).

### H. Encrypted Vault (Locked, Hidden From Other Apps)
A locked area whose files are encrypted at rest and invisible to the Gallery, file managers and every other app.

1. **Entry points:** a "Save to encrypted vault" toggle in the Format Picker / Share sheet (download straight into the vault), "Move to vault" on a History item, and the Vault tab (4th bottom-nav item).
2. **Storage:**
   - Encrypted files live in `context.filesDir/vault/` (internal app-private storage, never external storage, never `MediaStore`) with random UUID file names; no original names or extensions on disk.
   - Titles, durations, sizes, MIME types and thumbnails are stored in an encrypted vault index (Tink-encrypted file or a separate SQLCipher DB), never in the main Room DB. Thumbnails are encrypted too.
   - Exclude `vault/` and the index from backups (`dataExtractionRules` + `fullBackupContent`).
3. **Cryptography:**
   - Content: Tink `StreamingAead` (`AES256_GCM_HKDF_1MB`) so large videos are encrypted/decrypted as streams and support seeking.
   - Key: the Tink keyset is encrypted with an AES-256 Android Keystore key created with `setUserAuthenticationParameters(timeout, AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL)` (API 30+; older APIs: equivalent legacy calls) and `setInvalidatedByBiometricEnrollment(false)`. Use StrongBox when available.
   - **Tink wiring (verified against Tink 1.24.0 source):** `AndroidKeysetManager` / `AndroidKeystoreKmsClient.generateNewAeadKey` create keys **without** user authentication, so don't use them for the vault. Instead create the key with `com.google.crypto.tink.integration.android.AndroidKeystore.generateNewKeyWithSpec(spec)` (your own auth-bound `KeyGenParameterSpec`). In time-bound mode, after a successful `BiometricPrompt`, get `AndroidKeystore.getAead(alias)` and use it with `TinkProtoKeysetFormat.serializeEncryptedKeyset` / `parseEncryptedKeyset`. In per-use mode (timeout `0`) Tink can't take a `CryptoObject`, so wrap the serialized keyset manually with an AES/GCM `Cipher` that was passed through `BiometricPrompt.CryptoObject`.
   - Require a secure device lock screen (`KeyguardManager.isDeviceSecure`); if none, explain and block vault creation.
4. **Unlock / lock:**
   - Unlock with `BiometricPrompt` (fingerprint/face) or device PIN/pattern fallback. The decrypted keyset lives in memory only while unlocked.
   - **Keystore auth mode (pick one, deliberately):**
     - **Time-bound key (recommended):** authentication validity of ~30 s (`setUserAuthenticationParameters(30, AUTH_BIOMETRIC_STRONG | AUTH_DEVICE_CREDENTIAL)` on API 30+; `setUserAuthenticationValidityDurationSeconds(30)` on API 24–29). Plain `BiometricPrompt.authenticate(promptInfo)` without a `CryptoObject` is enough; unwrap the keyset immediately after success. Device-credential fallback works on all API levels.
     - **Per-use key (timeout `0`):** the unwrap `Cipher` must be initialized first and passed as `BiometricPrompt.CryptoObject(cipher)`, otherwise `cipher.init`/`doFinal` throws `UserNotAuthenticatedException`. Combining `CryptoObject` with `DEVICE_CREDENTIAL` is only supported on API 30+, so on API 24–29 this mode is biometric-only.
     - Handle `KeyPermanentlyInvalidatedException` (e.g. screen lock removed): explain that the vault key is gone and the vault files are unrecoverable.
   - Auto-lock (default: immediately when the app goes to background via `ProcessLifecycleOwner`; options: 1 min / 5 min). "Lock now" button. On lock, drop all key references and close open players.
   - Apply `WindowManager.LayoutParams.FLAG_SECURE` on all vault screens and the vault player (blocks screenshots, screen recording and the Recents preview).
5. **Downloading into the vault:**
   - Vault tasks use a working dir in `context.filesDir/vault-tmp/<taskId>` (internal, not external), then stream-encrypt the final file into `vault/`, then delete the plaintext working dir. Never export vault downloads to `Downloads` or `MediaStore`.
   - Vault tasks never appear in History, regardless of `historyEnabled`. In the Queue and notifications show a generic title ("Private download") with no thumbnail, and use `VISIBILITY_SECRET` on the lock screen.
   - Encryption needs the key: if the vault is locked when a vault download finishes, set the task to `PENDING_VAULT_ENCRYPTION`, keep the plaintext in `vault-tmp/<taskId>` (still app-private) and show "Unlock to finish saving". On the next unlock, encrypt every pending task (`ENCRYPTING` → `COMPLETED`) before showing the grid.
   - **Vault cleanup:** delete a `vault-tmp/<taskId>` folder only after its encrypted file is written and verified, or when its task is `CANCELED`/permanently `FAILED`. Never delete folders of `PENDING_VAULT_ENCRYPTION` tasks.
6. **Moving an existing file in:** stream-encrypt into `vault/`, verify by decrypting the header and size, then delete the original via `MediaStore` (only files the app created; otherwise ask the user to delete via `MediaStore.createDeleteRequest` on API 30+) and remove its History row.
7. **Viewing:** Play video/audio in-app with Media3 ExoPlayer through a custom `DataSource` backed by Tink's seekable decrypting channel.
   - Store the **plaintext size** (and MIME type, duration) in the vault index at encryption time. The encrypted file is larger (header + per-segment GCM tags), so `DataSource.open()` must return lengths and honor `DataSpec.position`/`length` against the plaintext size, not `File.length()`.
   - Map `DataSpec.position` to `channel.position(...)` on the seekable channel so seeking anywhere in a long video is instant. Never write decrypted content to disk, cache or a `FileProvider` URI. No "Open with another app" for vault files.
8. **Exporting out:** "Export" decrypts a copy to `Downloads/<AppName>` after a confirmation dialog ("This file will become visible to other apps"), then optionally removes it from the vault.
9. **Warnings shown once when creating the vault:**
   - There is no recovery: uninstalling the app, clearing app data, or removing the device screen lock permanently destroys the key and all vault files.
   - The vault protects files from other apps and casual access, not from a rooted/compromised device.
10. **Tests:** unit-test encrypt → decrypt round trip, seeking in the middle of a large stream, wrong-key failure, and that no plaintext remains in `vault-tmp` after a successful save.

---

### I. Speed Engine ("make downloads fly")
Goal: minimum time from link to file, and maximum throughput the connection allows. Real speed is capped by the user's connection and the server; these rules remove every bottleneck on our side. Benchmark each item on real links before and after (debug-only timing logs: extraction time, transfer time, mux time).

1. **Solve YouTube throttling first.** Without a JS runtime yt-dlp cannot solve YouTube's `n` challenge and YouTube throttles the stream to roughly playback speed. The JS runtime from §3 is therefore also the #1 speed feature. Also pass `--throttled-rate 100K` so yt-dlp re-extracts automatically when a stream gets throttled mid-download.
2. **Zero-wait extraction:**
   - Start `getInfo` the moment a URL arrives (share intent, paste, or clipboard detection), before the user taps anything; cache the result per URL in memory.
   - Save the extracted info JSON to the task's work dir (`info.json`; used only if younger than 3 hours, because stream URLs expire) and start the download with `--load-info-json <file>` so `execute` does **not** extract again (saves one full extraction per download). yt-dlp already falls back by itself: if the download from the info file fails with a `DownloadError`, it retries from the JSON's `webpage_url` (but see the retry warning in item 8).
   - Keep yt-dlp's cache enabled with a persistent `--cache-dir <filesDir>/ytdlp-cache`. It stores some player data, but yt-dlp 2025.11.12 turns off its preprocessed-player cache (`_ENABLE_PREPROCESSED_PLAYER_CACHE = False`), and repeating an extraction on the emulator gave no consistent speedup. The real saving comes from `--load-info-json` above. This option is **mandatory** on every request: `youtubedl-android` adds `--no-cache-dir` itself whenever `--cache-dir` is missing.
   - Use `--no-playlist` unless the user explicitly picks a playlist.
3. **Smart downloader per format** (chosen automatically, user can override in Settings → Advanced):
   - Fragmented HLS/DASH formats: native downloader with `-N 8` (concurrent fragments).
   - YouTube progressive/https formats: native downloader with `--http-chunk-size 10M` (chunked range requests avoid per-connection throttling). yt-dlp's YouTube extractor already sets a 10 MiB chunk size on these formats, so the flag is redundant but harmless; expect no extra speed from it.
   - Direct single-file HTTP(S) media on other sites that support range requests: `aria2c` with `-x 8 -s 8 -k 1M` (multi-connection). **Not wired yet** (Phase 2 uses the native downloader for everything); add it with the Phase 3 opt-in setting. Select it as `--downloader libaria2c.so`: the library only adds aria2c's CA certificate and progress options when that exact name is in the command. Never use aria2c for YouTube.
4. **Parallel video + audio (experimental, Phase 5):** yt-dlp downloads the video and audio streams one after the other. For separate video/audio formats, run two yt-dlp processes in parallel (`-f <videoId>` and `-f <audioId>`, both with `--load-info-json`), then mux with FFmpeg `-c copy`. Keep the normal single-process path as fallback.
   - **Preferred mux (no direct FFmpeg call):** run a third yt-dlp process with `-f <videoId>+<audioId> --load-info-json`. A single-format run does **not** add `.f<id>` to its file name, so the two parallel runs must use `-o "<name>.f%(format_id)s.%(ext)s"` and write into the directory where the merge run looks (its `temp:` path). From the source, yt-dlp should then reuse both files and only merge; not yet run on a device (verify in Phase 5).
   - **Direct FFmpeg (fallback):** the binary is `<nativeLibraryDir>/libffmpeg.so`. It needs `LD_LIBRARY_PATH=<noBackupFilesDir>/youtubedl-android/packages/{python,ffmpeg,aria2c}/usr/lib`, which `YoutubeDL` keeps private, so we'd have to reproduce it ourselves and it may break when the library updates.
5. **No unnecessary CPU work:**
   - Never re-encode video. Pick compatible pairs so muxing is a stream copy: H.264 + AAC/M4A → MP4, VP9/AV1 + Opus → MKV/WebM.
   - Default audio download = original stream (M4A/Opus), no conversion. MP3 conversion is optional because it re-encodes and is slow on phones.
6. **Fast finish (not implemented; Phase 2 always copies through `MediaStore`):** On API 30+ try an instant move (`File.renameTo`) from the work dir into `Download/Ufuq` (same storage volume), then `MediaScannerConnection.scanFile`; only fall back to a full `MediaStore` copy if the move fails. **Not verified on a device; may fail:** AOSP documents that `Android/data` bypasses FUSE while `Download/` goes through it. Our inference (not documented) is that the rename can therefore fail as a cross-mount move (`EXDEV`) even on the same volume. Test on Android 11–15; the `MediaStore` copy is the guaranteed path. Note `File.renameTo` returns `false`, it doesn't throw.
7. **Wi-Fi lock (developer decision, 2026-11-30):** on API 29–33 only, hold a `WifiManager.WifiLock` with `WIFI_MODE_FULL_HIGH_PERF` while any download runs, and release it as soon as the queue is idle. Needs the `WAKE_LOCK` permission. Use no Wi-Fi lock on API 34+ unless a device test shows it helps; below API 29, decide after testing.
   - **Platform limit:** `WIFI_MODE_FULL_LOW_LATENCY` works only while the screen is on **and** the app is in the foreground, so it does not help with the screen off. `WIFI_MODE_FULL_HIGH_PERF` covers that case on API 29–33, but from API 34 the system replaces it with low-latency mode. So on Android 14+ expect no screen-off benefit from a Wi-Fi lock. Part of the Android docs still contradicts this, so test it on a device.
8. **Resilience = speed on unstable connections:**
   - Always pass `--retries infinite --fragment-retries 10 --retry-sleep linear=1::2 --continue`.
   - **Why fragment retries are finite (developer decision, 2026-11-30):** yt-dlp retries a fragment on every `HTTPError`, including 403. With `infinite`, an expired URL would be retried forever, the download would never fail, and the fallback in item 2 would never start.
   - Give the worker a `NetworkType.CONNECTED` constraint and auto-resume paused-by-network tasks when connectivity returns, without user action.
   - Settings → Advanced: "Force IPv4" (`--force-ipv4`), because some networks have slow or broken IPv6 routes.
9. **Pipeline the queue:** while one task is downloading, run extraction for the next queued task so it starts instantly when a slot frees up.
10. **Speed display (must be accurate and calm):**
    - Show current speed smoothed with an exponential moving average (≈2 s window), downloaded / total size, ETA, and the active phase (Extracting, Downloading video, Downloading audio, Merging).
    - Show the same speed + ETA in the progress notification.
    - When aria2c is used and yt-dlp prints no progress, compute speed from the growing file size on disk once per second instead of showing nothing.

### J. Phase 2 Results (2026-12-04)
- **Passed on a Xiaomi Poco X3 NFC (Android 12, arm64, MIUI):** direct file saved to `Download/Ufuq`; YouTube download that reuses the extraction (no `FETCHING`) and merges video and audio; pause leaves no process and keeps the `.part` file, and resume continues from it; cancel leaves no process or folder; a limit of 1 runs one download while the other waits. The same phone ran all 6 engine tests.
- **Speed on that phone (one run each, not a benchmark):** YouTube extraction took about 13–15 s with the bundled yt-dlp (no challenge solved) and about 22 s with yt-dlp 2026.11.23 when QuickJS solved the challenge. The phone's connection gave about 240 KB/s, so transfer speed was not measured.
- **MIUI:** instrumented tests need the app permission "Display pop-up windows while running in the background", or `ActivityScenario` hangs (`MIUILOG- Permission Denied Activity`). Check in Phase 3 whether MIUI also blocks opening the app from a notification.
- **Not tested yet:** the Android 15 `dataSync` time limit, a refused background foreground-service start, automatic resume after network loss, export on API 24–28, the Wi-Fi lock's effect, and release/R8 builds.
- **Known limits:** waiting downloads are not served in order; `FAILED` task folders are deleted at the next app start (§6D.3), so a Retry after a restart starts over.

## 7. UI Design via Google Stitch

All screens are designed first in **Google Stitch** (stitch.withgoogle.com), then re-implemented natively in Jetpack Compose. Stitch is the visual source of truth; Compose is the only shipped UI.

### A. Stitch MCP Setup (done once by the developer)
- Create an API key in Stitch settings, store it in the `STITCH_API_KEY` environment variable, then register the server:
  ```bash
  claude mcp add --transport http --scope user stitch https://stitch.googleapis.com/mcp \
    --header "X-Goog-Api-Key: $STITCH_API_KEY"
  ```
- On Windows PowerShell use `--header "X-Goog-Api-Key: $env:STITCH_API_KEY"` and write the command on one line (no `\` continuation).
- Verify with `/mcp` inside Claude Code. Never commit the API key, and never write it into this file or any repo file.
- Tool names differ between server versions (e.g. `create_project`, `generate_screen_from_text`, `edit_screens`, `get_screen`). Always read the connected server's actual tool list instead of assuming names.
- **Fallback (no MCP):** The developer designs the screens manually on stitch.withgoogle.com using the prompts in §7C, then places the exported `DESIGN.md`, screenshots and HTML in `/design` (see §7D). Continue from there.

### B. Design Brief (applies to every screen)
- **Platform:** Android phone (mobile device type in Stitch), 360–412dp width, Material Design 3 / Material You.
- **Style:** Clean, minimal and fast-feeling, close to Seal's look. Generous spacing, rounded cards (16dp), large primary actions, no clutter, no ads, no banners.
- **Color:** Brand seed color **dusk orange `#E8743B`**, taken from the logo. Generate full Material 3 light **and** dark schemes from it (e.g. Material Theme Builder); approximate reference values: light primary `#A3420E`, primaryContainer `#FFDBCB`, surface `#FFF8F5`; dark primary `#FFB691`, surface `#1A120E`. Keep primary text/button contrast at WCAG AA. Dynamic Color on Android 12+ is an opt-in setting (default **off**) so the brand color stays recognizable; the brand scheme is the default.
- **Typography:** Material 3 type scale. Must render Arabic well (e.g. Noto Sans Arabic / IBM Plex Sans Arabic) alongside Latin.
- **Languages:** Arabic (RTL) and English (LTR). Design Home and Queue in both directions to confirm mirroring.
- **Icons:** Material Symbols (rounded).
- **Accessibility:** Minimum 48dp touch targets, WCAG AA contrast, progress conveyed by text as well as color.

### C. Screens to Generate in Stitch (one Stitch project: "Ufuq")
1. **Home:** Top app bar with app name + settings icon. Large URL text field with paste button and clear icon. Clipboard-detected link chip ("Link found in clipboard — Download?"). Primary "Fetch" button. Below: compact list of the 3 most recent downloads. Bottom navigation bar (all main screens): Home, Downloads, History, Vault.
2. **Format Picker (ModalBottomSheet):** Thumbnail, title, uploader, duration. Segmented button: Video / Audio. Video: list of qualities (2160p, 1440p, 1080p, 720p, 480p…) each with codec + estimated size; Audio: MP3 / M4A / Opus / FLAC with bitrate. Toggles: embed thumbnail, save to encrypted vault, SponsorBlock. Primary "Download" button.
3. **Share Sheet Overlay:** The same Format Picker sheet appearing over a dimmed third-party app, with a small app logo header. No full screen.
4. **Queue:** Cards per task showing thumbnail, title, status chip (Queued, Fetching, Downloading, Merging, Paused, Failed), linear progress bar, percentage, speed, ETA, and Pause/Resume and Cancel icon buttons. Empty state illustration + text.
5. **History:** List or grid of completed files with thumbnail, title, size, date, type badge (Video/Audio). Tap = open, long-press = share/delete. Search bar and Video/Audio filter chips.
6. **Settings:** Grouped preference list: Downloads (default quality, audio format, concurrent downloads 1–3, download folder), Engine (yt-dlp version + "Update engine" button, automatic updates switch, aria2c advanced toggle), Privacy (save history switch, clear history, vault auto-lock, unlock with biometrics), Cookies (entry row), Appearance (theme: system/light/dark, language: Arabic/English), About (version, license GPL-3.0, source code link).
7. **Cookies:** Profiles list (site icon, domain, cookie count, imported date, enable switch). FAB/menu: "Login with browser", "Import cookies.txt". One-time warning dialog. "Clear all cookies" destructive action.
8. **Vault — Locked:** Large lock illustration, "Vault is locked", short explanation that files are encrypted and hidden from other apps, primary "Unlock with fingerprint" button, secondary "Use device PIN", small note "AES-256-GCM · screenshots blocked".
9. **Vault — Unlocked:** "Lock now" button in the top bar, banner "All files encrypted · auto-locks when you leave", Video/Audio filter chips, 2-column grid of tiles with lock badges, extended FAB "Move a file to the vault".
10. **History Paused (empty state):** History tab when `historyEnabled = false`: icon, "History is paused", explanation that files stay in Downloads, "Enable history" button, link to privacy settings.
11. **Notifications (reference only):** Progress notification with title, percentage, speed, Pause and Cancel actions; completion notification with Open action.

For each screen also generate: dark variant, RTL Arabic variant (at least Home, Queue, Format Picker), empty state and error state (e.g. "Login required — Add cookies?").

### D. Exporting Designs into the Repository
- Save Stitch outputs under `/design` at the repo root (not packaged into the app):
  ```text
  design/
  ├── DESIGN.md            # Exported Stitch design system: colors, typography, spacing, components
  ├── screens/
  │   ├── 01-home.png / 01-home.html
  │   ├── 02-format-picker.png / .html
  │   └── ...
  └── NOTES.md             # Any deviations from Stitch and the reason
  ```
- Before implementing or changing any UI component, read `design/DESIGN.md` and the matching screen PNG.

### E. Translating Stitch Output into Compose (rules)
- Stitch exports **HTML/Tailwind**. Treat it as a visual reference only: never ship HTML, never render it in a WebView, never port CSS literally.
- Map `DESIGN.md` tokens into `ui/theme/`: colors → `lightColorScheme`/`darkColorScheme` (`Color.kt`), fonts → `Typography` (`Type.kt`), corner radii → `Shapes` (`Shape.kt`), spacing → a `Dimens`/spacing object. Screens must use theme tokens only, no hard-coded colors or sizes.
- Use real Material 3 components (`TopAppBar`, `OutlinedTextField`, `ModalBottomSheet`, `SegmentedButton`, `LinearProgressIndicator`, `FilterChip`, `ListItem`, `Switch`) instead of custom-drawn equivalents of the HTML.
- Use `start`/`end` (never `left`/`right`) so Arabic RTL mirrors automatically; mirror directional icons with `autoMirror`.
- All user-facing text goes into `strings.xml` (`values/` English, `values-ar/` Arabic); no hard-coded strings in composables.
- Add `@Preview` for each screen in light, dark and RTL (`locale = "ar"`), and compare against the Stitch PNGs.
- If Stitch and this spec conflict (e.g. a feature Stitch invented), this spec wins; record the difference in `design/NOTES.md`.

---

## 8. Phased Implementation Plan
- **Phase 0 — UI Design in Stitch (can run in parallel with Phases 1–2):** Create the Stitch project, generate all screens in §7C (light, dark, RTL), export `DESIGN.md` and screenshots into `/design`, and get the developer's approval of the designs.
- **Phase 1 — Foundation, Packaging & Engine Verification:** Set up `libs.versions.toml`, Hilt, ABI splits, AGP 8+ `useLegacyPackaging`, and `io.github.junkfood02.youtubedl-android`. Verify engine initialization, JS runtime integration for YouTube, and metadata fetching.
- **Phase 2 — Persistence, Concurrency & Worker:** Implement Room schema (`DownloadTaskEntity`), `InMemoryProgressStore`, `Semaphore`-gated `DownloadRepository`, two-stage working-dir-to-Downloads file export, and `DownloadWorker` with pause/resume (`--continue`), cancellation, and Android 15 timeout handling.
- **Phase 3 — Core Compose UI:** Build the theme from `design/DESIGN.md` (§7E), then build Home (URL input + clipboard detect + format picker sheet), Queue (observing in-memory `StateFlow` progress), History (direct open/share), and Settings (defaults, concurrency cap, `aria2c` opt-in, and the engine update button and automatic-update switch, see §3).
- **Phase 4 — Zero-Friction Share Interceptor:** Implement a transparent `ShareActivity` handling `Intent.ACTION_SEND` (`text/plain`) that opens a `ModalBottomSheet` over the originating app for immediate format selection and background enqueueing.
- **Phase 4.5 — Privacy:** History toggle (§6G) and Encrypted Vault (§6H): key management, unlock/auto-lock, `FLAG_SECURE`, download-to-vault, move-in/export, Media3 encrypted playback, and the crypto tests.
- **Phase 5 — Advanced Features & Release Hardening:** Add cookies & authenticated downloads (§6F: WebView login, `cookies.txt` import, per-domain `--cookies`, backup exclusion, log redaction), playlist batch selection, SponsorBlock integration (`--sponsorblock-remove`), R8/ProGuard keep rules, and F-Droid / GitHub Releases build verification.

---

## 9. Instructions for Claude Code Before Writing Code
Review this specification and respond with a concise technical check before generating application code:
1. Verify how the latest `io.github.junkfood02.youtubedl-android` release on Maven Central handles the YouTube external JS runtime (QuickJS/Deno) requirement for `yt-dlp 2025.11.12+`.
2. Confirm the latest compatible stable versions of Kotlin, AGP, Compose BOM, Room, Hilt, WorkManager, and `io.github.junkfood02.youtubedl-android`.
3. Confirm the exact `AndroidManifest.xml` foreground service configuration and `DownloadWorker` timeout/cleanup pattern for Android 15 (`targetSdk 35`).
4. Confirm the vault crypto design (§6H): Tink `StreamingAead` + an auth-bound Android Keystore key, and how to wire them if Tink's Keystore integration does not support user-authentication-bound keys.
5. Check whether the Stitch MCP server is connected (`/mcp`). If yes, list its actual tool names; if not, say so and use the §7A fallback.
6. Propose the complete `gradle/libs.versions.toml`, `app/build.gradle.kts`, and `AndroidManifest.xml` for approval prior to Phase 1 implementation.

