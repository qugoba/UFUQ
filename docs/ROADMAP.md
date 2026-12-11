# Ufuq — Roadmap

Section 8 of the original spec. Results and decisions per phase are in [PROGRESS.md](PROGRESS.md).
Each phase starts only after the developer approves it.

## Done
| Date | Work | Commit | Branch |
|---|---|---|---|
| 2026-11-27 | Project setup: Gradle, version catalog, manifest, launcher icons, pre-implementation review | `4d879e2`, `22feb58` | `main` |
| 2026-11-30 | Phase 1: engine wrapper, QuickJS check, metadata extraction, URL validation | `2fa2d0b` | `phase-1-engine` |
| 2026-11-30 | Phase 1: safe automatic yt-dlp updates (checksum, idle install, weekly) | `838517e` | `phase-1-engine` |
| 2026-12-04 | Phase 2: Room queue, DownloadWorker, pause/resume/cancel, process-tree kill, export, notifications | `bbacd41` | `phase-2-downloads` |
| 2026-12 | Before Phase 3: package `io.github.nawat_org.ufuq`, docs split, database excluded from backups, APK names, 16 KB check | `e9d1e9c`, `d8f67f9` | `main` |
| 2026-12-11 | 16 KB fix: libwebp stubs swapped into `libffmpeg.zip.so` at build time; YouTube merge passes on the 16 KB emulator | (this branch) | `fix-16kb-libwebp` |

`main` contains everything up to `phase-3-prep`; Phase 3 work happens on `phase-3`. Remote: `github.com/qugoba/UFUQ` (public).

## Phases
- **Phase 0 — UI Design in Stitch** (can run in parallel): create the Stitch project, generate all screens in DESIGN_BRIEF §7C (light, dark, RTL), export `DESIGN.md` and screenshots into `/design`, get the developer's approval. *Done (2026-12-04): Stitch project "Ufuq", exported as HTML to `design/screens/`.*
- **Phase 1 — Foundation, Packaging & Engine Verification.** *Done.*
- **Phase 2 — Persistence, Concurrency & Worker.** *Done.* Open: Android 15 time-limit test, network-loss resume test, API 24–28 export test.
- **Phase 3 — Core Compose UI.** In this order:
  1. *Done (data layer: `ExtractionCache`, `PrefetchMediaInfoUseCase`).* **Extraction the moment a URL arrives** (SPEC §6I.2): paste, clipboard detection and later share intents start extraction immediately and cache it per URL, because extraction takes 13–22 s on a real phone. The format picker opens at once with a loading state.
  2. *Done.* Theme from `design/DESIGN.md` (DESIGN_BRIEF §7E).
  3. *Done (Stitch design applied; not yet tested on the phone).* Home (URL input, clipboard detection, format picker sheet), Queue (in-memory progress), History (open/share), Settings (defaults, concurrency, `aria2c` opt-in with the §6I.3 wiring, engine update button and automatic-update switch, notification permission request).
  4. Check whether MIUI blocks opening the app from a notification.
- **Phase 4 — Share Interceptor:** a transparent `ShareActivity` for `ACTION_SEND` (`text/plain`) that opens the format picker over the other app and enqueues in the background. *Done (2026-12-05; not yet tested on the phone).*
- **Phase 4.5 — Privacy:** history toggle (SPEC §6G) and encrypted vault (§6H): key management, unlock/auto-lock, `FLAG_SECURE`, download-to-vault with generic Room rows, move-in/export, Media3 encrypted playback, crypto tests. *Done (2026-12-05; not yet tested on the phone).*
- **Phase 5 — Advanced & Release:** cookies (§6F), playlist selection, SponsorBlock (`--sponsorblock-remove`), parallel video + audio (§6I.4), R8/ProGuard rules, F-Droid / GitHub Releases builds (`copyReleaseApks`). *Done in code (2026-12-05; not yet tested on the phone).* Still open before the first release: the release signing key (the developer's), screenshots and icon for the store listing, and the final device test round.
