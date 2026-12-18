# Ufuq — Roadmap

Milestones and technical progress. Detailed decisions and test notes live in [PROGRESS.md](PROGRESS.md).

## Completed (`v0.1.0`)
- **UI Design & Theme:** Material 3 Dusk Horizon light/dark color schemes, bundled IBM Plex Sans Arabic font, Material Symbols Rounded vectors, full Arabic RTL and English LTR support, and in-app language switching on API 24+.
- **Core Media Engine:** `youtubedl-android` wrapper with `IdleGate`, QuickJS challenge solving, SHA-256 verified atomic `yt-dlp` self-updates with automatic rollback (`yt-dlp.prev`), and hybrid fast YouTube extraction via `NewPipeExtractor v0.27.1`.
- **Web & Browser Support:** NDK-built `curl_cffi` + `libcurl-impersonate` across `arm64-v8a`, `armeabi-v7a`, and `x86_64`, plus a short-lived offscreen `WebMediaSniffer` fallback for JS-loaded video players.
- **Download Pipeline:** Room-backed queue with compare-and-set state transitions, WorkManager `dataSync` foreground service, pause/resume/cancel via `ProcessTreeKiller`, 16-connection `aria2c` acceleration, 16-fragment concurrent HLS/DASH downloading, parallel video+audio mode, and MediaStore export to `Download/Ufuq`.
- **Share Overlay:** Transparent `ShareActivity` floating format picker over any app.
- **Privacy & Encrypted Vault:** History pause/clear toggle, Tink `StreamingAead` encrypted vault backed by Android Keystore (Biometric, PIN with Arabic-Indic digit support, and Password unlock), `FLAG_SECURE`, auto-lock, Media3 ExoPlayer encrypted streaming, and "Take out" export.
- **Advanced Features & Packaging:** Per-site encrypted cookies (import & opt-in login), playlist selection, SponsorBlock, R8 release builds, and 16 KB page-size compliance via build-time NDK `libwebp` stubs.

## Planned
- Store listing screenshots and F-Droid submission (`fastlane/metadata/android/`).
- Additional device tests (Android 15 `dataSync` time-limit handling, network-loss resume, API 24–28 export).
- Upstream tracking for `yausername/youtubedl-android#365` (native 16 KB `libwebp` alignment).
