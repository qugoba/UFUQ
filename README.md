<p align="center"><img src="design/logo/ufuq-logo.svg" width="128" alt="Ufuq logo"></p>

# Ufuq · أُفُق

A fast, lightweight, ad-free video and audio downloader for Android, built on
[yt-dlp](https://github.com/yt-dlp/yt-dlp) and
[youtubedl-android](https://github.com/yausername/youtubedl-android).

by New Horizons · من آفاق جديدة

> **Status:** early development. There is no usable release yet.

## Build

Requires JDK 17 and the Android SDK. Set `ANDROID_HOME`, or set `sdk.dir` in `local.properties`.

```sh
./gradlew assembleDebug              # one debug APK per ABI
./gradlew testDebugUnitTest          # unit tests
./gradlew connectedDebugAndroidTest  # engine tests (needs a device or emulator and internet)
```

Release APKs (R8): `./gradlew assembleRelease copyReleaseApks` puts them in
`app/build/outputs/named-apk/release/`. They are signed only when a `keystore.properties` with your
own key exists (see [docs/SPEC.md](docs/SPEC.md) §5A); otherwise they are named `-unsigned`.

The rules for contributors are in [CLAUDE.md](CLAUDE.md); the specification is in [docs/SPEC.md](docs/SPEC.md).

## License

Ufuq is licensed under the [GNU General Public License v3.0](LICENSE).
