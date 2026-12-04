# Design notes

Deviations from Stitch and why (DESIGN_BRIEF §7D).

## No Stitch designs yet (2026-12)
The Stitch MCP server isn't connected and `design/DESIGN.md` doesn't exist, so Phase 3 builds the
theme and screens directly from `docs/DESIGN_BRIEF.md`, as the developer decided. When Stitch
designs arrive, replace the tokens in `ui/theme/` and compare each screen with its PNG.

## Theme
- **Colors:** primary, primary container and surface (light and dark) use the brief's reference
  values for the seed `#E8743B`. The other roles follow Material 3's tonal relationships, picked by
  hand because no generated scheme exists yet. Text/background pairs pass WCAG AA (lowest 5.98).
- **Typography:** Material 3's type scale in the system font. Android renders Arabic with its own
  Noto fonts, so no font file is bundled (smaller APK, no download).
- **Shapes:** medium 16 dp for cards, as in the brief.
- **Spacing:** `Dimens` in `Theme.kt` (`UfuqTheme.dimens`); screens don't use raw dp values.
- **Dynamic Color:** not offered yet; it comes with the Settings screen (opt-in, default off).
- **Icons:** Material Symbols Rounded, the official Android vector files from
  `google/material-design-icons` (Apache 2.0), in `res/drawable/ic_*.xml`. No icon library.

## Home (Phase 3, step 2)
- **Clipboard chip:** on Android 12+ the app asks Android's text classifier whether the clipboard
  probably holds a link, without reading it, and reads it only when the user taps the chip. Reading
  it on every app open would show Android's "pasted from clipboard" notice each time. On Android
  10–11 it reads the clipboard when the app gets focus and starts extraction at once (§6I.2).
- **Extraction starts early:** typing starts it once the text has been a valid URL for 400 ms;
  paste and the clipboard chip start it at once. The format picker opens immediately with a loading
  state.
- **Settings icon** in the top bar opens a placeholder until the Settings screen exists.
- **Recent downloads:** the 3 newest tasks, with live progress, from the download queue.

## Format picker (Phase 3, step 2)
- **Omitted toggles:** "embed thumbnail" (always on for now, per SPEC §6A.2), "save to encrypted
  vault" (Phase 4.5) and "SponsorBlock" (Phase 5). They are left out rather than shown disabled.
- **Video list:** one option per height; H.264 is preferred so video and audio merge into MP4
  without re-encoding (SPEC §6I.5). The frame rate is shown only above 30 fps. The size shown is
  that of the exact formats downloaded; "about" marks an estimate (from bitrate × duration when the
  site reports no size, as for HLS).
- **Audio list:** "Original audio" first (no conversion), then MP3, M4A, Opus and FLAC conversions
  with a note that converting is slower. Sizes of conversions aren't known in advance.
- **Thumbnails:** a small built-in loader (http(s) only, 3 MB limit, 8 MB memory cache) instead of
  an image library.
