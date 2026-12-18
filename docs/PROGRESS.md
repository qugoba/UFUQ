# Ufuq — Progress Log

Dated test results and decisions, newest first. Rules derived from them live in
[SPEC.md](SPEC.md); this file keeps the evidence.

## Open risks
- **16 KB libwebp swap:** depends on the layout of youtubedl-android's `libffmpeg.zip.so`. The build fails if an update changes it (SPEC §5A); then the swap has to be re-checked, and dropped once upstream fixes yausername/youtubedl-android#365.
- **Supply chain:** the update checksum comes from the same GitHub release as the file; it catches damage, not a compromised release.
- **Google login in the WebView:** Google may refuse sign-in from an embedded browser ("This browser or app may not be secure") even with Chrome's user agent; WebView still sends `X-Requested-With`. Fallback: import a cookies.txt. Not tested yet.

## Open decisions
- F-Droid submission and store screenshots (`fastlane/metadata/android/`).

## Decisions
| Date | Decision |
|---|---|
| 2026-12-12 | Hybrid YouTube fast path: `NewPipeExtractor v0.27.1` (GPL-3.0, pure `HttpURLConnection` downloader, `desugar_jdk_libs_nio:2.1.5`) extracts public single YouTube videos natively on Kotlin/ART in ~1–2 s with transparent fallback to `yt-dlp` (playlists, cookies, other sites, or errors); downloads/merging/SponsorBlock stay on `yt-dlp`. |
| 2026-12-12 | Browser impersonation (`curl_cffi` 0.17.0 + `libcurl-impersonate` 2.3.1) built for `arm64-v8a`, `armeabi-v7a`, `x86_64` with pinned `scripts/curl_cffi/sha256.txt` and packaged as `libcurlcffi.zip.so`; automatic single retry with `--impersonate chrome` on HTTP 403/Cloudflare errors. |
| 2026-12-12 | Navigation & Vault UX: Settings moved to the 4th bottom tab; Vault opened from Settings with Biometric, PIN (4–12 digits, Arabic-Indic `٠..٩` supported), or Password (6+ chars) unlock, attempt backoff, `sessionLock` concurrency guard, and "Take out" restoring original folder/history. |
| 2026-12-12 | Engine resilience & speed: lazy `Aria2c` init, YouTube oEmbed quick preview (`LinkPreview`), `--socket-timeout 15`, single retry on `n challenge solving failed`, `yt-dlp.prev` health-check rollback (`YtDlpSwapper`), `ImageBitmap` + `inFlight` thumbnail cache, and privacy-sanitized `DownloadWorker.fail()`. |
| 2026-12-11 | 16 KB: youtubedl-android's libwebp is replaced at build time by stubs compiled with the NDK (option 1 of the 2026-12-11 test); only the two libraries `libavcodec` needs are kept, the other three are removed. The 16 KB check has no exceptions any more. |
| 2026-12-05 | Cookies: one encrypted store (Tink AES-256-GCM, Keystore-wrapped keyset without unlock), per-site profiles, a plain copy per yt-dlp run. |
| 2026-12-05 | Extraction uses `--dump-single-json --flat-playlist --no-playlist`; playlists are picked per entry with one height limit for all. |
| 2026-12-05 | SponsorBlock removes `sponsor,selfpromo,interaction` only (intros and outros stay), YouTube only, off by default. |
| 2026-12-05 | Parallel video + audio is an opt-in experiment (Settings → Engine), with the normal run as fallback. |
| 2026-12-05 | Release APKs without a local `keystore.properties` are named `-unsigned` (for F-Droid); `-Pufuq.debugSignedRelease=true` is only for local phone testing. |
| 2026-12 | Package `io.github.nawat_org.ufuq`: the app lives under the GitHub organization `NAWAT-ORG` (lowercase, hyphen as underscore), repo `NAWAT-ORG/ufuq`. Earlier names: `io.github.Anas.ufuq`, then `io.github.anas.ufuq`. Publisher: "Phoenix". |
| 2026-12 | 16 KB check: the 5 libwebp/libsharpyuv libraries are known upstream exceptions (allowlist); any other unaligned 64-bit library fails. |
| 2026-12 | Code hosted at `github.com/qugoba/UFUQ` (public) for now; the package keeps `io.github.nawat_org.ufuq` because the repo is meant to move to NAWAT-ORG. |
| 2026-12 | Room database excluded from backups. |
| 2026-12 | Release APKs named `ufuq-v<version>-<abi>.apk`. |
| 2026-12 | No `File.renameTo` export; the MediaStore copy is the only path. |
| 2026-12 | Vault tasks in Room: generic title, no thumbnail URL, row deleted after encryption or cancel. |
| 2026-12 | Phase 3 starts with extraction on URL arrival. |
| 2026-11-30 | yt-dlp updates automatically (before the first extraction, then weekly on app open), with our own verified updater. |
| 2026-11-30 | `--fragment-retries 10` instead of `infinite`. |
| 2026-11-30 | Wi-Fi lock `HIGH_PERF` on API 29–33 only. |
| 2026-11-30 | GPL-3.0 `LICENSE` and README added. |

## 2026-12-18 — v0.1.0 engine, web support, Vault/Settings UX, and speed overhaul
- **curl_cffi (`scripts/curl_cffi/`):** fixed `build.py` zip symlink resolution for `libpython3.12.so` / `libffi.so` and `extract()` top-level unwrapping, pinned all 8 inputs in `scripts/curl_cffi/sha256.txt`, and built `app/src/main/jniLibs/<abi>/libcurlcffi.zip.so` (`arm64-v8a` 3.32 MB, `armeabi-v7a` 2.85 MB, `x86_64` 3.49 MB). Verified with `llvm-readelf`: all `PT_LOAD` segments `0x4000` (16 KB) and clean `DT_NEEDED` (`libpython3.12.so.1.0`, `libffi.so`, system libs only).
- **Hybrid YouTube fast path (`YoutubeFastExtractor.kt`):** integrated `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (GPL-3.0) + `desugar_jdk_libs_nio:2.1.5` (scoped JitPack repo in `settings.gradle.kts`, Rhino R8 keep rules in `proguard-rules.pro`) with a zero-bloat `HttpURLConnection` downloader (no OkHttp). Public single YouTube videos without cookies extract natively on Kotlin/ART with an 8 s timeout and automatic transparent fallback to `yt-dlp` for playlists, cookies, live streams, non-YouTube sites, or any extraction error. `ExtractedMedia.rawInfoJson` is nullable (`null` on the fast path, so `DownloadWorker` runs `yt-dlp` against `task.url` with the chosen format selector).
- **Browser links & resilience:** BiDi/zero-width cleaning + `MediaUrl.find()`, `ShareActivity` `ClipData`/`EXTRA_SUBJECT` fallback, `--socket-timeout 15`, automatic `--impersonate chrome` retry on 403/Cloudflare, single retry on `n challenge solving failed`, and `YtDlpSwapper` (`yt-dlp.prev` + `yt-dlp.unverified`) health-check rollback.
- **Navigation, Vault & UI smoothness:** Settings moved to bottom tab 4; Vault opened from Settings with Biometric/PIN/Password unlock (`VaultLock.kt`, `VaultSecret.kt` with Arabic-Indic `٠..٩`), `sessionLock` race fix in `VaultManager.kt`, `holdOpen()` leak fix in `VaultScreen.kt`, lazy `Aria2c` init, YouTube oEmbed quick preview (`LinkPreview`), `ImageBitmap` + `inFlight` deduplication in `RemoteImage.kt`, stable `LazyColumn` key in `PlaylistPicker.kt`, and privacy-sanitized `DownloadWorker.fail()`.
- **Fallback web media sniffer (`WebMediaSniffer.kt` + `MediaSniffClassifier.kt`):** added a short-lived offscreen `WebView` fallback (max 15 s, ad/tracker & non-HTTP blocking, virtual `1080×1920` viewport for lazy iframes, muted DOM probe, destroyed immediately after) that triggers only when `yt-dlp` fails on non-YouTube generic webpages without login prompts. Captures `.m3u8` / `.mpd` / `.mp4` / `.m4a` + `Referer` + `User-Agent` + session `Cookie`, passes them to `yt-dlp` (baking `http_headers` into `info.json` for download), and replaces generic stream filenames (`master`/`index`) with the real webpage title.
- **Web video picker & sniffer upgrade (2026-12-18):**
  - Fixed audio-only picker bug on generic web streams: `DownloadOptionsBuilder` previously dropped every video format with `height == null` (common for direct web `.mp4` and single-variant `.m3u8`), forcing `FormatPickerSheet` onto the Audio tab. Added an "Original video" (`height = 0`, selector ending in `bv*+ba/best`) fallback while still excluding audio-only extensions (`mp3`, `m4a`, etc.).
  - Expanded `WebMediaSniffer` + `MediaSniffClassifier`: accepts extensionless streams from `<video>` DOM and `Range: bytes=` requests, scans `performance.getEntriesByType('resource')`, triggers lazy play overlays (`15 s` max timeout), broadens fallback to any non-YouTube/non-login/non-offline `yt-dlp` error, and retries sniffed 403s with `--impersonate chrome`.
- **curl_cffi runtime fix (2026-12-18):** live on-device test on `M2007J20CG` caught two bugs that prevented `import curl_cffi` inside `yt-dlp`:
  1. `curl_cffi/__version__.py` calls `importlib.metadata.version("curl_cffi")` at import time; added `curl_cffi-0.17.0.dist-info/METADATA` and `certifi-2026.11.20.dist-info/METADATA` to `scripts/curl_cffi/build.py` and set `chmod +x` on `.so` files in `CurlCffiInstaller.kt`.
  2. `_wrapper.cpython-312.so` was linked with `clang` (C driver), which ignored `-static-libstdc++` and left `std::__ndk1::__sort` undefined at `dlopen`. Switched `_wrapper` linking to `clang++` with `-static-libstdc++` and `-Wl,--no-undefined` (0 unresolved symbols across all 3 ABIs; bumped `ufuq-curl-cffi.version` to `dist-info 2` so existing installs re-unpack automatically).
  3. **Live verification on `M2007J20CG` (arm64-v8a, Android 12):** `import curl_cffi` prints `0.17.0 libcurl/8.23.0-IMPERSONATE BoringSSL ... curl-impersonate/2.3.1`, and `yt-dlp --list-impersonate-targets` lists all `Chrome`, `Safari`, `Firefox`, `Edge`, and `Tor` targets as available from `curl_cffi`! Release APK reinstalled (`PID 1681`, 0 crashes).
- **Download speed & reliability overhaul (2026-12-18):**
  - Removed `--throttled-rate 100K` (caused false aborts and re-extractions on fluctuating mobile speeds), bumped `-N 8` → `-N 16` for HLS/DASH, added `--socket-timeout 20`, `--buffer-size 64K`, `--http-chunk-size 10M`, and capped retry sleep (`linear=1:5:1`, 15 retries/fragment-retries).
  - Enabled `aria2c` (`-x 16 -s 16 -k 1M --file-allocation=none --max-tries=5 --retry-wait=2 --connect-timeout=15 --timeout=20`) by default for direct non-YouTube files (`SettingsStore.useAria2c` default `true`), with automatic native fallback (+ `--impersonate chrome` on 403/Cloudflare) in `DownloadWorker` if `aria2c` fails.
- **Verify (2026-12-18):**
  - `./gradlew testDebugUnitTest assembleDebug lintDebug`: **171/171 unit tests passed (33 suites, 0 failed)**; Lint **0 errors**.
  - `./gradlew assembleRelease copyReleaseApks -Pufuq.debugSignedRelease=true`: **BUILD SUCCESSFUL**.
  - `python scripts/check_16kb_alignment.py` (all 6 Debug + Release APKs): **1,096/1,096 64-bit native libraries aligned (0 exceptions)**.
- **Real-device R8 test (`2209116AG`, arm64-v8a, Android 13):** first R8 launch caught an R8 reflection crash in `ZipUtils.unzip` (`org.apache.commons.compress.archivers.zip.ExtraFieldUtils` instantiating `AsiExtraField`). Fixed by adding `-keep class org.apache.commons.compress.archivers.zip.** { *; }` to `app/proguard-rules.pro`. Rebuilt and reinstalled: app starts cleanly (`PID 25410`, 0 crashes), Python/FFmpeg unpack succeeds, `UfuqEngine: curl_cffi installed`, and YouTube fast path, Vault, Settings nav, and Release build all verified working on device.

## 2026-12-11 — 16 KB fix: libwebp stubs swapped into FFmpeg
Chose option 1 below. Details in SPEC §5A; code in `native/webp-stub/` and at the end of `app/build.gradle.kts`.
- **What the build needs:** `DT_NEEDED` of every ELF file in `libffmpeg.zip.so`, `libpython.zip.so` and `libaria2c.zip.so` (arm64-v8a, armeabi-v7a, x86_64): only `libavcodec.so.61.19.101` needs `libwebp.so` and `libwebpmux.so`. `libwebpdecoder`, `libwebpdemux` and `libsharpyuv` are needed only by the libwebp libraries themselves, so they are removed. `libavcodec` imports 15 libwebp functions (all encoder); the stubs export exactly these and nothing needs `libsharpyuv`.
- **Stubs:** NDK 28.2.13676358 clang, `--target=<triple>24`, `-Wl,-soname,libwebp.so` / `libwebpmux.so`, `-Wl,-z,max-page-size=16384`; 3–5 KB each, LOAD align 0x4000 on all four ABIs.
- **Archive:** rewritten with commons-compress 1.27.1, other entries copied raw: 184 → 181 entries, all 55 Unix symlink entries kept, CRCs OK. The library re-unpacks FFmpeg when the zip size changes (`ffmpegLibVersion` = file length), so updates pick it up.
- **16 KB check (strict, no allowlist):** 544 64-bit libraries in the 3 debug APKs, all aligned. The old APK now fails it, as expected.
- **16 KB emulator (Android 15 `google_apis_ps16k`, page size 16384):** `DownloadFlowInstrumentedTest.t2_youTubeReusesExtractionAndMerges` passed: video and audio downloaded separately, merged (`MERGING`), saved (498 KB). From the app's unpacked folder: `ffmpeg -version` (7.1.1), a synthetic video+audio merge and a PNG round trip work; a real YouTube WebP thumbnail decodes to JPEG (FFmpeg's own decoder). Asking for the `libwebp` encoder fails cleanly ("Error while opening encoder", exit 171), no crash.
- **Device tests had stopped compiling:** Phase 5 added `CookieStore` to `MediaInfoRepositoryImpl`, and `EngineInstrumentedTest`/`DownloadFlowInstrumentedTest` still passed the old arguments. Fixed (they now pass `app.cookies`).
- **Verify:** `testDebugUnitTest assembleDebug lintDebug` passes: 133 unit tests, 0 failures; lint 0 errors (14 warnings; the new one is `NewerVersionAvailable` for commons-compress 1.28.0, kept at 1.27.1 to match AGP).
- **Not tested here:** the other device tests on the 16 KB image, and a real 16 KB phone.

## 2026-12-11 — 16 KB page-size test (Android 15 emulator)
Image `system-images;android-35;google_apis_ps16k;x86_64` (rev 5), AVD `ufuq_16k`; `getconf PAGE_SIZE` = 16384, kernel 6.6.50-android15. Host RAM was down to 0.8 GB free, so the app process itself was killed twice while unpacking (lowmemorykiller, then an ART `ReferenceQueueDaemon` crash): an environment problem, not app code. FFmpeg was therefore tested directly: both zips (`libpython.zip.so`, `libffmpeg.zip.so`) unpacked by hand in the app's files (`run-as`), symlinks restored, `LD_LIBRARY_PATH` in the library's order (python, then ffmpeg).
- **Result: FFmpeg can't start.** Every call, including `libffmpeg.so -version`, exits with SIGSEGV (139). The crash is in the system linker while loading a dependency: `linker64 ElfReader::LoadSegments → memset`, `SEGV_ACCERR`, the known symptom of a 4 KB-aligned segment on a 16 KB kernel.
- **Cause isolated:** with the five libwebp/libsharpyuv libraries removed, the crash is gone and the linker stops instead with `library "libwebpmux.so" not found: needed by libavcodec.so.61.19.101`. All other FFmpeg and Python libraries load.
- **Impact:** on 16 KB devices yt-dlp can't merge video and audio (most YouTube qualities above 360p), embed thumbnails, write metadata or convert audio. Direct single-file downloads and extraction still work. A full YouTube merge through the app wasn't run because the app couldn't stay alive in the starved emulator; the direct test shows it can't work.
- **What FFmpeg uses from libwebp:** `libavcodec` needs only `libwebp.so` and `libwebpmux.so`, and only 15 encoder functions (`WebPEncode`, `WebPAnimEncoder*`, `WebPPicture*`, `WebPConfigInitInternal`, `WebPMemoryWrite*`, `WebPFree`, `WebPCleanupTransparentArea`, `WebPValidateConfig`). Decoding WebP (YouTube thumbnails) uses FFmpeg's own decoder, so the app never needs libwebp itself.
- **Upstream:** no release after `youtubedl-android` 0.18.1 (2025-11-16). The same problem is reported in yausername/youtubedl-android#365 (opened 2026-09-12, open, no replies).
- **Fix options, by effort (option 1 chosen and done, see the entry above):**
  1. **Stub libraries (smallest):** build `libwebp.so` and `libwebpmux.so` stubs, 16 KB aligned, that export the 15 functions and return failure, and swap them into `libffmpeg.zip.so` at build time. FFmpeg then loads; only WebP *encoding* (never used by the app) stops working. Needs a Gradle step that repackages the AAR's zip without breaking its symlink format, plus a device test. About half a day.
  2. **Rebuild real libwebp** (same ABI) with the NDK and `-Wl,-z,max-page-size=16384`, swapped in the same way. Keeps WebP encoding. About a day.
  3. **Wait for upstream** (#365): no effort, no timeline.
  4. **Rebuild FFmpeg without libwebp** (or the whole package aligned): cleanest, but a full FFmpeg cross-build with the same codecs. Several days, and it has to be redone for every library update.
  5. **Android 16 page-size compat mode:** not a fix for Android 15 devices, and unverified whether it covers binaries the app starts with `exec` (it targets the app process). Testable on the `android-36 ps16k` image.
- **Urgency:** 16 KB devices are still rare (mostly newer Pixels with the developer option, and upcoming hardware), but Android is moving there; F-Droid and GitHub builds have no store deadline.

## 2026-12-07 — Device test (Poco X3, Android 12) and why some sites fail
- **Share sheet never loaded (bug since Phase 4, fixed):** `ShareViewModel.start` called
  `loadPicker()` inside `also {}`, before `url` was set, so it returned at once and the sheet stayed
  on "loading" for good. Now the formats come in 14–18 s for a YouTube video.
- **Language (fixed):** on Android 12 the text switched to English but the window kept right-to-left;
  `AppLanguage.applyLayoutDirection` sets the decor view's direction. English stays after a cold
  start and after reinstalling. The popup, shimmer and fade-through work on the phone.
- **Login picker** now also shows yt-dlp's own message, so a wrong "login required" can be seen.
  One YouTube extraction right after install said "login required" in ~3 s; not reproducible
  (likely YouTube's passing bot check).
- **Sites, with yt-dlp 2026.11.23 on the phone** (yt-dlp's own test links, run with the app's
  Python, QuickJS and environment): works: YouTube, Instagram, Facebook, Pinterest, SoundCloud,
  one of two TikToks. Fails: Reddit (403 Blocked, then "authentication required"), the other
  TikTok ("Your IP address is blocked"), a generic streaming site from Chrome (HTTP 403),
  Vimeo (yt-dlp: the web client needs a login), Snapchat and Likee (extractor errors), and old test
  links that are gone.
- **Main cause: no browser impersonation.** `--list-impersonate-targets` shows every target
  "curl_cffi (unavailable)": youtubedl-android's Python has no curl_cffi, so sites behind
  Cloudflare-style anti-bot checks answer 403. yt-dlp warns "The extractor is attempting
  impersonation, but no impersonate target is available". Snaptube uses its own extractors and
  doesn't have this gap. Fix needs curl_cffi + curl-impersonate built for Android (open decision).

## 2026-12-07 — Language switcher, share popup, loading skeleton, transitions
- **In-app language** (Settings → Appearance → Language: System / العربية / English), on every
  Android version. API 33+: `LocaleManager.applicationLocales` (with `locales_config.xml`; Android
  restarts the screens). API 24–32: the choice is kept in the `app_language` preferences and
  `AppLanguage.wrap` applies it in `attachBaseContext` of the application, `MainActivity` and
  `ShareActivity`; no AppCompat. The row was hidden below API 33 before.
- **Share popup:** the share sheet's ModalBottomSheet is replaced by `FormatPickerPopup`, a compact
  floating card over the other app: scrim fade, spring slide-up with a slight scale, animated exit
  before the activity finishes (also after "Download"). Home keeps its bottom sheet.
- **Loading:** the "can take up to 20 seconds" note is gone. The picker shows a shimmering outline
  of the formats to come, the site's name, and for YouTube the thumbnail at once (`LinkPreview`:
  the address follows from the video id; no extra request of ours besides the image itself).
  Loading → formats/error is a fade-through, and the sheet's height follows smoothly.
- **Transitions:** tabs fade through each other; Settings, Cookies, login and the player slide in
  from the start side (mirrored in Arabic). Queue, History, Vault and Cookies items animate when
  added, removed or moved (`animateItem`). Thumbnails fade in when they arrive.
- **Failed sites (open):** couldn't read the failed tasks' errors, the phone wasn't connected. Needs
  the sites' names or the phone, then the error text from the Downloads queue.
- Unit tests 133/133 (new: YouTube ids and the loading preview). Lint 0 errors (12 warnings:
  dependency versions, `OldTargetApi`, unused resources). 16 KB check: only the known libwebp
  exceptions.
- **Not tested on a device:** all of the above, especially the language switch on Android < 13
  and the popup over other apps.

## 2026-12-05 — Phase 5 (cookies, playlists, SponsorBlock, parallel streams, release)
- **Cookies (§6F):** Settings → Cookies (Stitch 07): profiles with switch, long-press to remove,
  "Add cookies" menu (Login with browser, Import cookies.txt), Clear all (also the WebView's
  cookies), the one-time warning before the first add. The login screen is the app's only WebView:
  JavaScript on, no file/content access, only http(s) navigation, Chrome's user agent (WebView's
  without `; wv` and `Version/4.0`), destroyed on exit; it shows the page's host. "Done" reads the
  site's addresses with `CookieManager.getCookie` and fills the missing fields as SPEC §6F.1 says.
- **Login required:** a picker error that matches `LoginRequired` (yt-dlp's "--cookies" advice,
  "Sign in to confirm", private, members-only, age) shows Stitch 02-login-required with "Add
  cookies", which opens the Cookies screen offering a login to that site (from the share sheet, the
  app opens on it). Failed downloads with such an error show "Add cookies" next to Retry.
- **Playlists:** extraction now prints one JSON (`-J --flat-playlist`); a playlist opens the
  playlist picker: all entries selected, Select all, Video (Best/1080/720/480/360, H.264 first) or
  Audio (original/MP3/M4A/Opus/FLAC), SponsorBlock and vault switches, "Download N". Each entry is
  its own task.
- **SponsorBlock:** "Skip sponsors" switch in the picker for YouTube links, remembered; Room 2 → 3
  adds `sponsorBlock` (auto-migration, `schemas/…/3.json`).
- **Parallel video + audio (§6I.4):** opt-in; built from source as SPEC describes, not run on a
  device yet. The file name the merge run expects (`<name>.f<id>.<ext>` in `temp:`) was checked
  against yt-dlp's source (`YoutubeDL.process_info`), not by running it.
- **Release:** `assembleRelease` with R8 builds: arm64 63 MB (debug 82 MB). `proguard-rules.pro`
  keeps youtubedl-android and Jackson and silences Commons Compress' optional codecs; R8 reported no
  missing classes. Signing from `keystore.properties`, otherwise `-unsigned` names. F-Droid
  metadata in `fastlane/metadata/android/` (English and Arabic; no screenshots or icon yet).
- **Backups** now also exclude `app_webview/` (the login WebView's cookie store).
- Unit tests 130/130 (new: Netscape format and sites, encrypted store with merge-back and lost key,
  login errors, playlist parsing and selectors, SponsorBlock/stream options, parallel progress,
  Chrome user agent). Lint 0 errors (11 warnings, as before). 16 KB check: only the known libwebp
  exceptions, debug and release.
- **Not tested on a device:** everything above, including whether the R8 build runs (reflection in
  youtubedl-android), Google/Instagram logins in the WebView, cookies with members-only or
  age-restricted videos, a real playlist, SponsorBlock cuts, and the parallel download.

## 2026-12-04 — Phase 3 (Home screen, deprecations)
- **Deprecated APIs replaced** (Material3 1.5.0, androidx.hilt 1.4.0); signatures checked against the
  library classes:
  - `rememberModalBottomSheetState(skipPartiallyExpanded = true)` → `rememberBottomSheetState(initialValue = Hidden, enabledValues = {Hidden, Expanded})`.
  - `ListItem(headlineContent = …)` → the overload with the headline as the trailing `content` lambda (Home recent list, picker option rows).
  - `hiltViewModel` moved to `androidx.hilt.lifecycle.viewmodel.compose`; the dependency
    `hilt-navigation-compose` is replaced by `hilt-lifecycle-viewmodel-compose` (nothing else used it).
- Unit tests 80/80, Kotlin warnings 0, Lint 0 errors (15 warnings: dependency versions, `OldTargetApi`, unused resources).
- **Not checked on a device yet:** the new `ListItem` overload may differ slightly in padding or shape.

### First Home test on the phone (Poco X3, Wi-Fi 5 GHz, RSSI -74)
- **Slow extraction: mostly the connection.** A YouTube extraction took 71–79 s. The phone measured
  26 KB/s to youtube.com at the time (the PC on the same link: 600 KB/s). Breakdown: webpage 12 s,
  player JS (~2.7 MB, `tv` variant) 28 s, QuickJS challenge 11 s, format test 5 s. yt-dlp wrote
  nothing to `ytdlp-cache` in this flow, so the player JS is downloaded on every extraction.
- **Fixed: format test during extraction.** `--dump-json` still selects a format and downloaded a
  piece of format 616 to test it; extraction now passes `--no-check-formats`.
- **Fixed: no size in the picker.** Per height the picker took the highest bitrate, which on YouTube
  is an HLS stream without a size (e.g. 232 at 720p), while yt-dlp downloads the direct file (136).
  The picker now prefers frame rate, then direct files over HLS, then bitrate, and estimates a
  missing size from bitrate × duration.
- **Fixed: audio-only fallback.** `…+ba[ext=m4a]/ba/b[height=720]…` fell back to audio alone,
  because `+` binds tighter than `/`. Selectors now start with the shown format ids (`136+140`) and
  every fallback keeps video. Checked offline with the real info JSON on the phone (yt-dlp
  2026.11.23): `136+140`, fallback without those ids → `136+140`, original audio → `140`.
- **"Stuck" download:** not stuck; 1.3 MB of an ~82 MB 720p download in 2.5 min at that speed,
  then cancelled. Whether the progress showed on screen is still to be checked.
- Unit tests 88/88, Lint 0 errors.

### Stitch design applied (Phase 0 done)
- Designed in Google Stitch through the browser and exported.
  `design/DESIGN.md` and `design/screens/` (29 HTML files) are in the repo.
- Theme: Stitch's full light/dark schemes, semibold titles, tabular figures. Home and the format
  picker restyled to match (cards, quality rows, loading placeholders, error card). The status line
  now shows the percent while running and the size once completed.
- Deviations (system font until 2026-12-05, progress in primary for contrast, clipboard chip
  dismiss) are in `design/NOTES.md`.
- **On the phone** (Poco X3, Arabic, dark, font scale 1.25): Home, the loading picker and the loaded
  picker match the Stitch layout. A 19 s YouTube video: extraction 6 s, the status line showed
  "Downloading · 0% · 1.0 KB of 629 KB · 550 KB/s · 00:01 left", then "Completed · 0.96 MB".
  The picker said "about 635 KB" for 240p (an estimate); the file came out at 0.96 MB, so the
  estimate for short videos can be well off. To check with a longer video.

## 2026-12-05 — Phase 3 (font, Downloads screen)
- **IBM Plex Sans Arabic** bundled (Regular and SemiBold from google/fonts, ~480 KB, OFL), as in
  the Stitch design; replaces the system font.
- **Downloads tab (queue)** built from `design/screens/04-downloads*`: a card per unfinished or
  failed task with a status chip, live progress, pause/resume, cancel and Retry, plus the empty
  state. Details and deviations in `design/NOTES.md`.
- **Size estimate (open):** progress byte counts are per stream, so the 629 KB seen while
  downloading the test video was the video stream alone; the picker's "about 635 KB" covered video
  and audio, so the video estimate was too low. The formats' size fields still need checking on the
  phone.
- **History tab** built from `design/screens/05-history*`: completed downloads with search,
  All/Video/Audio filters, tap to open, long-press for Open/Share; empty state. Delete and "History
  is paused" wait for Phase 4.5 (see `design/NOTES.md`).
- **Settings** built from `design/screens/06-settings`: default quality and audio format (the
  picker selects them first), concurrent downloads 1–3, download folder (shown), notification
  permission, yt-dlp version, Update engine, automatic updates, aria2c, theme, wallpaper colors,
  language (Android 13+), version, license, source code. Details in `design/NOTES.md`.
- **aria2c wired** (§6I.3): `--downloader libaria2c.so`, `--downloader dash,m3u8:native`,
  `aria2c:-x 8 -s 8 -k 1M`; aria2c is now unpacked at engine start. Off by default, never for
  YouTube. **To check on the phone:** that aria2c runs and whether yt-dlp still reports progress
  with it (SPEC §6I.10 plans a fallback from the growing file; not built).
- **11 icons** bundled from `google/material-design-icons` (Apache 2.0).
- Unit tests 98/98, Lint 0 errors. Phone testing of font, Downloads, History, Settings, and aria2c deferred to the end-to-end device test round.

## 2026-12-05 — Phase 4.5 (privacy: history toggle and vault)
- **History toggle (§6G):** Settings → Privacy "Save history". Off: a finished download's row is
  deleted once its file is saved, canceled rows go at once, Home hides "Recent downloads", and
  History shows "History is paused". Turning it off asks whether to clear what is kept. "Clear
  history" removes finished rows (never queued ones) and the in-memory thumbnails, and the files
  only if "Also delete the files" is ticked (the app's own `content://` items only). History items
  can be deleted one by one.
- **Vault keys (§6H.3–4):** an AES-256 GCM Android Keystore key (StrongBox when available),
  time-bound for 30 s to a strong biometric or the device credential, not invalidated by new
  fingerprints. It encrypts a Tink `StreamingAead` keyset (`AES256_GCM_HKDF_1MB`) stored in
  `filesDir/vault/key`. Setting up needs a secure lock screen and asks to authenticate after the key
  is made. The keyset is in memory only while unlocked. `KeyPermanentlyInvalidatedException` shows
  "The vault can't be opened" with "Reset vault".
- **Files (§6H.2):** `vault/files/<uuid>` and `vault/thumbs/<uuid>`, random names, each bound to its
  id through Tink's associated data; titles, sizes, durations and types live in the encrypted
  `vault/index`, never in Room. Files not in the index are deleted at unlock.
- **Tink detail:** its keyset-level seekable channel can't report its size before the first read
  ("Cannot determine size before first read()-call"), so `VaultCipher.openChannel` reads one byte
  first; playback uses the plaintext size from the index anyway.
- **Downloading into the vault (§6H.5):** "Save to encrypted vault" in the picker and share sheet.
  The task works in internal `vault-tmp/<taskId>`; its Room row has an empty title and no
  thumbnail URL (the title waits in `vault-tmp/<taskId>/title.txt`); notifications say "Private
  download" with `VISIBILITY_SECRET`. When yt-dlp finishes, the task becomes
  `PENDING_VAULT_ENCRYPTION`; it is encrypted at once if the vault is open, otherwise at the next
  unlock ("Unlock the vault to finish saving"). After a verified write the plaintext folder and the
  row are deleted. Canceled vault rows are deleted too; `ENCRYPTING` rows left by a dead process
  go back to pending at start; `vault-tmp` folders go only when their task is canceled or gone.
- **Room 1 → 2:** `toVault` column, auto-migration (`app/schemas/.../2.json`).
- **Move in / export (§6H.6, .8):** "Move to vault" on History items and "Move a file to the vault"
  (system file picker; auto-lock waits while it is open). The file is encrypted and verified, then
  the original deleted (Android asks first on API 30+ when the app doesn't own it). Export asks
  "This file will become visible to other apps", decrypts straight into `Download/Ufuq` through the
  MediaStore copy (no plaintext file in between), and can remove the file from the vault.
- **Playback (§6H.7):** ExoPlayer with `VaultDataSource` on Tink's seekable channel; positions are
  checked against the plaintext size; nothing decrypted is written to disk; no "Open with".
- **Lock (§6H.4):** auto-lock immediately (default), after 1 or 5 minutes in the background, or
  "Lock now"; locking drops the keyset, index and thumbnails and closes the player. `FLAG_SECURE`
  on every vault screen and the player.
- `MainActivity` is now a `FragmentActivity` (`BiometricPrompt` needs one).
- **Tests:** `VaultCryptoTest` (8): round trip, seeking across 1 MB segments in a 3.5 MB file,
  wrong key, a file renamed to another id, index and encrypted thumbnails (no title in plaintext on
  disk), no plaintext or partial files left after saving, orphan cleanup, unsafe ids refused.
  Unit tests 108/108, Lint 0 errors.
- **Not checked on the phone yet** (final test round): setting up and unlocking with fingerprint
  and PIN, auto-lock, a vault download with the vault open and locked, move in from History and
  from the picker, export, playback and seeking, the screenshot block, history off and clear.
- **Open:** below Android 11 the prompt allows any biometric; a weak one doesn't unlock the
  Keystore key, and the app then asks for the PIN. To check on an old phone if one is available.

## 2026-12-05 — Phase 4 (share sheet)
- **`ShareActivity`** (transparent, `ACTION_SEND` `text/plain`) shows the format picker over the app
  a link was shared from, with Stitch 03's header ("Ufuq · Quick download") and an "Open app"
  button. Extraction starts the moment the share arrives (§6I.2); after Download the sheet closes
  with "Added to downloads" and WorkManager downloads in the background.
- **Link from shared text:** `MediaUrl.find` takes the first http(s) word, without punctuation that
  ends a sentence, since apps often share "title https://…". No link: a toast, and nothing opens.
- **Task:** an empty `taskAffinity` plus `excludeFromRecents`, so the sheet never brings Ufuq's
  own screens up behind it when the sharing app starts it in a new task.
- **"Open app"** hands the link to `MainActivity`, which shows it on Home with the picker; the
  extraction already running is reused. The extra is validated like any link (the activity is
  exported).
- **Notifications (API 33+):** asked at Download as on Home; the download waits for the answer so
  the sheet doesn't close under the permission dialog.
- Home and the share sheet now fill the picker through one `PickerLoader`.
- Unit tests 100/100, Lint 0 errors. **Not checked on the phone yet** (left for the final test
  round, with Phase 3): sharing from YouTube and a browser, the sheet over the other app in light,
  dark and Arabic, Open app, and the permission dialog.

## 2026-12 — Before Phase 3
- **Package renamed** to `io.github.anas.ufuq`, then to `io.github.nawat_org.ufuq` (namespace, applicationId, source folders, Room schema folder, notification actions, docs). Builds with an old id stay installed as separate apps until uninstalled.
- **16 KB alignment check** (`scripts/check_16kb_alignment.py`, 64-bit libraries incl. those inside `lib*.zip.so`): 550 ELF files in the arm64-v8a and x86_64 APKs. Python, QuickJS, aria2c, `libffmpeg.so` itself and 107 of 112 FFmpeg libraries are aligned. **Not aligned (0x1000):** `libwebp.so`, `libwebpdecoder.so`, `libwebpdemux.so`, `libwebpmux.so`, `libsharpyuv.so` in `libffmpeg.zip.so`, in both 64-bit ABIs. `libavcodec.so.61` needs `libwebp.so` and `libwebpmux.so`, and `libffmpeg.so` needs `libavcodec`, so FFmpeg as a whole may fail to start on 16 KB devices (merging, thumbnail embedding, metadata). The armeabi-v7a APK is all 4 KB, which doesn't matter: 16 KB devices are 64-bit.
- **Renamed package on the phone (Poco X3, Android 12):** engine tests 6/6. YouTube extraction 12.5 s (bundled yt-dlp), 22.7 s after the update with QuickJS solving the challenge; first link with the automatic update 35.8 s.
- **GitHub:** Hosted at `qugoba/UFUQ` (public) while keeping the `io.github.nawat_org.ufuq` package name for future transfer to `NAWAT-ORG`.
- **16 KB emulator test:** run on 2026-12-11, see that entry above.
- **Build note:** after renaming the package, an incremental build failed with a stale Hilt class (`io.github.Anas.ufuq.UfuqApplication`); `./gradlew clean` fixed it.

## 2026-12-04 — Phase 2 (download pipeline)
Device: Xiaomi Poco X3 NFC (`surya`, Android 12 / API 31, arm64, MIUI). Unit tests: 65 passed. Lint: 0 errors.
- **Download tests (5/5 passed, 387 s):** a direct file saved to `Download/Ufuq`; a YouTube download that reused the extraction (no `FETCHING`) and merged video and audio; pause left no process and kept the `.part` file, and resume continued from it; cancel left no process or folder; with a limit of 1 only one download ran while the other waited. No task folders or files were left afterwards.
- **Engine tests on the same phone (6/6 passed):** YouTube extraction 14.5 s and 12.4 s with the bundled yt-dlp (no challenge solved); first link with automatic update 38.3 s (includes the update); 21.7 s extraction and 22.2 s sample download with yt-dlp 2026.11.23, where **QuickJS solved the challenge on a real phone**. Cancel took 2 ms. One run each, not a benchmark.
- The phone's connection gave ~240 KB/s, so transfer speed wasn't measured. The phone's log buffer (256 KiB) was flooded by MIUI, so per-test timings of the download tests were lost.
- **MIUI:** tests need the app permission "Display pop-up windows while running in the background"; without it `ActivityScenario` hangs (`MIUILOG- Permission Denied Activity`).
- **Emulator:** the Android 15 x86_64 emulator couldn't start the app under host memory pressure ("failed to complete startup", load average 54 on 2 cores, 0.8 GB free host RAM). Not a code problem.
- **Build:** with the Arabic system locale, Room generated `var _argIndex: Int = ١` and the build failed; fixed with `-Duser.language=en` in `gradle.properties`.
- **Not tested:** Android 15 `dataSync` time limit, refused background foreground-service start, network-loss resume, export on API 24–28, Wi-Fi lock effect, release/R8.
- **Known limits:** waiting downloads aren't served in order; `FAILED` task folders are deleted at the next app start, so a Retry after a restart starts over.

## 2026-11-30 — Phase 1 (engine) and automatic updates
Device: Android 15 x86_64 emulator. Unit tests: 29 passed.
- QuickJS `2025-04-26` and `yt_dlp_ejs` 0.3.1 found on Android; FFmpeg 7.1.1.
- Bundled yt-dlp 2025.11.12: YouTube returned 35 formats up to 2160p, and 1080p video and audio samples downloaded **without** a solved challenge (yt-dlp skipped `web` formats because YouTube forces SABR; streams came from another client, probably `android_sdkless`).
- yt-dlp 2026.11.23 (`yt_dlp_ejs` 0.8.0): QuickJS solved the challenge; 57 formats.
- Automatic update: opening the app updated yt-dlp after ~26 s, with a SHA-256 identical to the official release. In two clean runs the update finished before the first extraction (57 formats); in a run where it took longer than 20 s, the first extraction used the bundled version and the update was installed afterwards.
- In 2 of 6 logged runs the player-code download dropped (`IncompleteRead`, SSL error), the challenge wasn't solved, and fewer formats came back.
- yt-dlp 2025.11.12 disables its preprocessed-player cache; repeated extractions showed no consistent speedup from `--cache-dir`.
- `run-as` shells have no internet permission, so engine diagnostics must run from instrumented tests.

## 2026-11-27 — Setup review
- `youtubedl-android` 0.18.1 bundles QuickJS and adds `--js-runtimes` to every request; Deno isn't bundled.
- The library's `destroyProcessById` passes our id to `pstree` as if it were a PID (child processes survive), and its `updateYoutubeDL` has no checksum or timeout and can leave a broken yt-dlp. Both are replaced in the app.
- Compose BOM 2026.11.01 requires `compileSdk` 37.1+; set to 37.2.
- Tink 1.24 `AndroidKeystore.generateNewKeyWithSpec` + `getAead` allow an auth-bound vault key.
- WorkManager 2.12 handles `Service.onTimeout`; `stopReason` needs API 31.
- `WIFI_MODE_FULL_LOW_LATENCY` works only with the screen on and the app in the foreground; from API 34 `HIGH_PERF` becomes low-latency.
