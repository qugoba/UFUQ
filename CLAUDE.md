# CLAUDE.md — Ufuq (أُفُق)

A fast, lightweight, ad-free Android video and audio downloader built on yt-dlp, in the style of
Seal and YTDLnis. This file holds the rules for every session; details are in `docs/`.

## Identity
- **Name:** أُفُق in Arabic UI, **Ufuq** in English UI, file paths and the repo.
- **Publisher:** آفاق جديدة · New Horizons ("من آفاق جديدة / by New Horizons" on About and in the README).
- **Package:** `io.github.nawat_org.ufuq` (namespace, applicationId, source folders). All lowercase.
- **Saved files:** `Download/Ufuq`. **License:** GPL-3.0 (required by youtubedl-android).
- **Distribution:** GitHub Releases (Obtainium) and F-Droid. Not Google Play.
- **Scope:** publicly accessible media supported by yt-dlp. No DRM circumvention.

## Pinned stack
Exact versions are in `gradle/libs.versions.toml`; re-verify before bumping.
- Kotlin 2.4 on AGP 9.5 built-in Kotlin (never apply `org.jetbrains.kotlin.android` in `app`), KSP, Hilt.
- Jetpack Compose + Material 3, single activity, Clean Architecture + MVVM with `StateFlow`.
- Room, DataStore, WorkManager 2.12, Tink, Media3, androidx.biometric.
- `io.github.junkfood02.youtubedl-android` 0.18.1: Python 3.12, FFmpeg 7.1.1, QuickJS `2025-04-26`.
  yt-dlp itself is kept current by the app's own updater.
- `minSdk 24`, `targetSdk 35`, `compileSdk 37.2`, JDK 17, Gradle 9.9.

## Non-negotiable rules
1. **Zero bloat:** no analytics, ads or tracking SDKs, no WebView for browsing or extraction (only the
   opt-in cookie login), no idle background services.
2. **No progress writes to Room.** Live numbers stay in `InMemoryProgressStore`; Room gets only status
   changes, through the compare-and-set `DownloadTaskDao.transition`.
3. **Every yt-dlp call goes through `YoutubeDLWrapper.execute`** (it keeps engine updates from
   replacing yt-dlp while it runs). Never call `YoutubeDL.getInstance()` elsewhere, and never use the
   library's `updateYoutubeDL`.
4. **Never use `destroyProcessById`** or the library's process ids. Stop a task with
   `ProcessTreeKiller` and `TaskWorkspace.processMarker`; every task run must have its task folder
   on the command line.
5. **`--` before every URL.** URLs are untrusted: accept only `MediaUrl` (http/https) and build
   requests with `YoutubeDLWrapper.newRequest(url)`.
6. **`--cache-dir` on every request** (`newRequest()` adds it; without it the library adds `--no-cache-dir`).
7. **RTL:** `start`/`end`, never `left`/`right`; mirror directional icons with `autoMirror`.
8. **Theme tokens only:** no hard-coded colors or sizes in screens; all text in `strings.xml`
   (`values/` English, `values-ar/` Arabic).
9. **The vault never touches MediaStore**, external storage or Downloads, except an explicit user
   export. Vault rows in Room: generic title, no thumbnail URL, deleted right after encryption or cancel.
10. **Never log cookies** or put them in errors or reports, and never log download URLs or titles.
11. **Keep `-Duser.language=en`** in `gradle.properties`: with an Arabic system locale, Room generates
    Arabic-Indic digits and the build fails.
12. **Exports:** the MediaStore copy to `Download/Ufuq` is the only path; check free space first.
13. **Backups** exclude `cookies/`, `vault/`, `vault-tmp/`, `tasks/`, `ytdlp-cache/` and the Room database.
14. **16 KB pages:** Run the 16 KB check after any native dependency bump; it has no exceptions. The
    build swaps youtubedl-android's 4 KB-aligned libwebp for stubs (`native/webp-stub`, SPEC §5A).

## Verify after every change
Run this before reporting a task as done:
```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```
If a build fails with stale generated classes (e.g. after a rename), run `./gradlew clean` first.

When native libraries or packaging change:
```sh
python scripts/check_16kb_alignment.py app/build/outputs/apk/debug/*.apk
```

On a device or emulator with internet (Xiaomi/MIUI needs the app permission "Display pop-up windows
while running in the background"):
```sh
./gradlew connectedDebugAndroidTest
```
`EngineInstrumentedTest` expects cleared app data (`adb shell pm clear io.github.nawat_org.ufuq`);
`DownloadFlowInstrumentedTest` opens the app and downloads ~70 MB.

Release APKs: `./gradlew assembleRelease copyReleaseApks` →
`app/build/outputs/named-apk/release/ufuq-v<version>-<abi>.apk`.

## Docs
- [docs/SPEC.md](docs/SPEC.md): architecture and technical rules (§2–§6: stack, engine, packaging,
  downloads, storage, progress, cookies, history, vault, speed engine).
- [docs/DESIGN_BRIEF.md](docs/DESIGN_BRIEF.md): logo, Stitch workflow, screens, Compose rules (§7).
- [docs/ROADMAP.md](docs/ROADMAP.md): phases (§8) and what is done.
- [docs/PROGRESS.md](docs/PROGRESS.md): dated test results, decisions, open risks and decisions.

Read the matching SPEC section before changing an area. Record test results and decisions in
PROGRESS.md, and update ROADMAP.md when a phase step is done. Each phase starts only after the
developer approves it.
