<p align="center"><img src="design/logo/ufuq-logo.svg" width="128" alt="Ufuq logo"></p>

<h1 align="center">Ufuq · أُفُق</h1>

<p align="center">
  A fast, lightweight, ad-free video and audio downloader for Android.<br>
  منزّل فيديو وصوت سريع، خفيف، ومفتوح المصدر لأندرويد — بلا إعلانات ولا تتبّع.<br>
  <sub>by Phoenix · من فينكس &nbsp;•&nbsp; GPL-3.0 &nbsp;•&nbsp; Android 7.0+ (API 24+)</sub>
</p>

---

## Why Ufuq?

Most popular Android video downloaders are packed with aggressive ads, trackers, hidden background services, and bloated in-app browsers. **Ufuq (أُفُق)** is a clean, native Android alternative built from scratch with **Kotlin**, **Jetpack Compose (Material 3)**, **[yt-dlp](https://github.com/yt-dlp/yt-dlp)**, **[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)**, and **[youtubedl-android](https://github.com/yausername/youtubedl-android)** — designed for speed, privacy, and first-class Arabic RTL & English support.

## Highlights

- **Fast YouTube format picker (~1–2 s):** Hybrid Kotlin/ART extraction using `NewPipeExtractor` shows video qualities and sizes in 1–2 seconds without booting Python + QuickJS, with transparent fallback to `yt-dlp` for playlists, cookies, and every other site.
- **Works across sites & browsers:**
  - Ships Android NDK-compiled **`curl_cffi` + `libcurl-impersonate`** (`arm64-v8a`, `armeabi-v7a`, `x86_64`) for browser TLS/HTTP2/HTTP3 impersonation on Cloudflare-protected sites.
  - Short-lived offscreen fallback **media sniffer** (`WebMediaSniffer`) catches JS/iframe-loaded `.m3u8`, `.mpd`, and `.mp4` streams with `Referer` and session cookies, then destroys the WebView immediately.
  - Clean share popup (`ShareActivity`) directly over YouTube, Chrome, or any app.
- **Fast, resilient downloads:**
  - Multi-connection acceleration via **`aria2c`** (16 parallel connections for direct non-YouTube files) with automatic native + `--impersonate chrome` fallback.
  - 16 concurrent fragments (`-N 16`) for HLS/DASH, resume support (`--continue`), optional parallel video+audio downloads, and up to 3 concurrent tasks.
  - Files export cleanly to `Download/Ufuq` via `MediaStore`.
- **Privacy & Encrypted Vault:**
  - Built-in encrypted **Vault** (Google Tink `StreamingAead`, AES-256-GCM) locked with **Biometric/screen lock**, **PIN** (4–12 digits, Arabic-Indic `٠..٩` supported), or **Password** (6+ chars), with attempt backoff, `FLAG_SECURE`, auto-lock, in-app encrypted Media3 ExoPlayer streaming (zero plaintext written to disk), and "Take out" to restore files to their original folder.
  - Pause or clear download history at any time.
  - Optional encrypted per-site cookies (`cookies.txt` import or opt-in WebView login destroyed on exit).
- **Power features:** Whole playlist selection, YouTube **SponsorBlock** (`sponsor`, `selfpromo`, `interaction`), audio extraction/conversion (`Original`, `MP3`, `M4A`, `Opus`, `FLAC`), and automatic SHA-256 verified **`yt-dlp` updates with health check & rollback (`yt-dlp.prev`)**.
- **Android 15+ 16 KB page-size ready:** Build-time NDK `libwebp` stubs swap out `youtubedl-android`'s 4 KB-aligned libraries; 100% of 64-bit native libraries pass strict 16 KB alignment checks.
- **Arabic & English, Light & Dark:** First-class RTL layout, bundled IBM Plex Sans Arabic font, and in-app language switching on every Android version (API 24+).

## Download & Updates

Download the APK matching your phone's CPU architecture from **[GitHub Releases](https://github.com/qugoba/UFUQ/releases)**:

| Architecture | File | Devices |
|---|---|---|
| **ARM64** *(most phones)* | `ufuq-v0.1.0-arm64-v8a.apk` | Modern 64-bit Android phones |
| **ARMv7** | `ufuq-v0.1.0-armeabi-v7a.apk` | Older 32-bit Android phones |
| **x86_64** | `ufuq-v0.1.0-x86_64.apk` | Emulators & x86_64 tablets |

- **Automatic updates:** Add this repository to **[Obtainium](https://github.com/ImranR98/Obtainium)** to receive updates directly from GitHub Releases.
- **F-Droid compatible:** Release builds exclude Google's `dependenciesInfo` signing block and support unsigned reproducible builds.

## Build from Source

Requires **JDK 17**, **Android SDK** (`compileSdk 37.2`, `NDK 28.2.13676358`), and **Python 3** (for the 16 KB check). Set `ANDROID_HOME` or `sdk.dir` in `local.properties`.

```sh
./gradlew testDebugUnitTest          # 171 JVM unit tests across 33 suites
./gradlew assembleDebug lintDebug    # per-ABI debug APKs + Android Lint
python scripts/check_16kb_alignment.py app/build/outputs/apk/debug/*.apk
```

### Release APKs (R8 + resource shrinking)

```sh
./gradlew assembleRelease copyReleaseApks
```

Outputs are written to `app/build/outputs/named-apk/release/`.
- With a local `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`, gitignored), APKs are signed as `ufuq-v<version>-<abi>.apk`.
- Without `keystore.properties`, APKs are built `-unsigned` (for F-Droid).
- For local R8 testing on a phone without a release key: pass `-Pufuq.debugSignedRelease=true`.

### Rebuilding `curl_cffi` native archives

```sh
uv run --with cffi --with pycparser python scripts/curl_cffi/build.py \
  --inputs <inputs-dir> --ndk <ndk-28.2-path> \
  --abi arm64-v8a --abi armeabi-v7a --abi x86_64
```

All upstream input hashes are pinned in `scripts/curl_cffi/sha256.txt`.

## Architecture & Docs

- [CONTRIBUTING.md](CONTRIBUTING.md) — engineering rules, pinned stack, and verification workflow.
- [docs/SPEC.md](docs/SPEC.md) — full technical specification (engine, packaging, downloads, storage, cookies, vault, speed engine).
- [docs/DESIGN_BRIEF.md](docs/DESIGN_BRIEF.md) — design system, Stitch screens, and Compose UI guidelines.
- [docs/ROADMAP.md](docs/ROADMAP.md) & [docs/PROGRESS.md](docs/PROGRESS.md) — milestones, real-device test logs, and engineering decisions.

---

## بالعربية — أُفُق

**أُفُق (Ufuq)** تطبيق أندرويد مجاني ومفتوح المصدر لتنزيل الفيديو والصوت من يوتيوب ومواقع الإنترنت المختلفة، بدون إعلانات وبدون أي تتبّع:

- **سريع جداً مع يوتيوب:** يعرض الجودات والأحجام خلال 1–2 ثانية عبر مسار هجين (`NewPipeExtractor` + `yt-dlp`).
- **دعم واسع لمواقع المتصفح:** يتضمن مكتبة `curl_cffi` لانتحال المتصفح + ملتقط وسائط احتياطي مؤقت لمشغّلات الجافاسكربت، مع تسريع `aria2c` (16 اتصالاً) و HLS المتوازي (`-N 16`).
- **خزنة مشفّرة بالكامل:** تحفظ ملفاتك الحساسة مشفرة بـ Tink مع فتح بالبصمة أو رمز PIN (يدعم الأرقام العربية `٠..٩`) أو كلمة مرور، وتشغيل مباشر دون فك تشفير على القرص.
- **ميزات كاملة:** نافذة مشاركة سريعة فوق أي تطبيق، قوائم التشغيل، تخطي الرعاة (`SponsorBlock`)، استخراج وتحويل الصوت (`MP3 / M4A / Opus / FLAC`)، الكوكيز المشفرة، وتبديل اللغة العربية/الإنجليزية من داخل التطبيق.

> يُنزّل أُفُق الوسائط المتاحة للعموم فقط ولا يتجاوز أنظمة حماية الحقوق (DRM).

## License

Ufuq is licensed under the **[GNU General Public License v3.0](LICENSE)** (required by `youtubedl-android` and `NewPipeExtractor`).
