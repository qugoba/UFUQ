# Contributing to Ufuq (أُفُق)

Ufuq is a fast, lightweight, ad-free Android video and audio downloader built on `yt-dlp` and `NewPipeExtractor`. This guide documents the pinned stack, architectural invariants, and verification commands.

## Project Identity
- **Name:** أُفُق in Arabic UI, **Ufuq** in English UI, file paths, and the repo.
- **Publisher:** فينكس · Phoenix ("من فينكس / by Phoenix" in About and README).
- **Package:** `io.github.nawat_org.ufuq` (namespace, `applicationId`, source folders; all lowercase).
- **Saved files:** `Download/Ufuq`. **License:** GPL-3.0.
- **Distribution:** GitHub Releases (Obtainium) and F-Droid.
- **Scope:** Publicly accessible media supported by `yt-dlp` / `NewPipeExtractor`. No DRM circumvention.

## Pinned Stack
Exact versions live in `gradle/libs.versions.toml`; verify compatibility before bumping.
- Kotlin 2.4 on AGP 9.5 built-in Kotlin (do not apply `org.jetbrains.kotlin.android` in `app`), KSP, Hilt.
- Jetpack Compose + Material 3, single activity, Clean Architecture + MVVM with `StateFlow`.
- Room, DataStore, WorkManager 2.12, Tink, Media3, `androidx.biometric`.
- `io.github.junkfood02.youtubedl-android` 0.18.1 (Python 3.12, FFmpeg 7.1.1, QuickJS `2025-04-26`), `NewPipeExtractor` v0.27.1, and NDK-built `curl_cffi`. `yt-dlp` is updated independently by the app's updater.
- `minSdk 24`, `targetSdk 35`, `compileSdk 37.2`, JDK 17, Gradle 9.9.

## Architectural Rules
1. **Zero bloat:** No analytics, ads, or tracking SDKs; no in-app browser (WebView is restricted to the opt-in cookie login screen and the short-lived offscreen `WebMediaSniffer` fallback, destroyed immediately after use); no idle background services.
2. **No progress writes to Room:** Live progress stays in `InMemoryProgressStore`; Room persists status transitions only via the compare-and-set `DownloadTaskDao.transition`.
3. **Single `yt-dlp` gateway:** Route every `yt-dlp` call through `YoutubeDLWrapper.execute` so atomic engine updates never race active runs. Do not call `YoutubeDL.getInstance()` elsewhere or use the library's built-in `updateYoutubeDL`.
4. **Process cleanup:** Never use `destroyProcessById`. Stop tasks via `ProcessTreeKiller` and `TaskWorkspace.processMarker`; include the task folder on every command line.
5. **Untrusted URL handling:** Always place `--` before every URL, accept only `MediaUrl` (http/https), and construct requests via `YoutubeDLWrapper.newRequest(url)`.
6. **Cache directory:** Always pass `--cache-dir` via `newRequest()`.
7. **RTL layout:** Always use `start`/`end` instead of `left`/`right`, and mirror directional icons with `autoMirror`.
8. **Theme tokens & localization:** Avoid hard-coded colors or sizes in screens; keep all user-facing text in `strings.xml` (`values/` English, `values-ar/` Arabic).
9. **Vault isolation:** The vault never touches MediaStore, external storage, or `Downloads` except on explicit user export. Vault rows in Room use a generic title, no thumbnail URL, and are deleted immediately after encryption or cancellation.
10. **Privacy in logs:** Never log cookies, download URLs, or titles, and never expose them in errors or crash reports.
11. **Build locale:** Keep `-Duser.language=en` in `gradle.properties` (with an Arabic system locale, Room's codegen emits Arabic-Indic digits and fails compilation).
12. **Exports:** Always export via the MediaStore copy into `Download/Ufuq` after checking free space.
13. **Backups:** Exclude `cookies/`, `vault/`, `vault-tmp/`, `tasks/`, `ytdlp-cache/`, and the Room database from Android backups.
14. **16 KB page-size compliance:** Run the 16 KB check after any native dependency update with zero exceptions. The build swaps `youtubedl-android`'s 4 KB-aligned `libwebp` for 16 KB NDK stubs (`native/webp-stub`, SPEC §5A).

## Verification Commands
Run before opening a pull request or cutting a release:
```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```
If incremental compilation fails after a rename, run `./gradlew clean` first.

Whenever native libraries or packaging change:
```sh
python scripts/check_16kb_alignment.py app/build/outputs/apk/debug/*.apk
```

On a connected Android device or emulator with internet access (MIUI requires enabling "Display pop-up windows while running in the background"):
```sh
./gradlew connectedDebugAndroidTest
```
`EngineInstrumentedTest` expects cleared app data (`adb shell pm clear io.github.nawat_org.ufuq`); `DownloadFlowInstrumentedTest` downloads ~70 MB.

Build per-ABI release APKs:
```sh
./gradlew assembleRelease copyReleaseApks
```
Outputs are written to `app/build/outputs/named-apk/release/ufuq-v<version>-<abi>.apk`.

## Further Documentation
- [docs/SPEC.md](docs/SPEC.md): technical specification (engine, packaging, downloads, storage, cookies, vault, speed engine).
- [docs/DESIGN_BRIEF.md](docs/DESIGN_BRIEF.md): logo, design system, screens, and Compose guidelines.
- [docs/ROADMAP.md](docs/ROADMAP.md): release milestones and planned work.
- [docs/PROGRESS.md](docs/PROGRESS.md): engineering notes, decisions, and device test results.
