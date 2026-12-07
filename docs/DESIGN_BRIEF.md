# Ufuq — Design Brief

Section 7 of the original spec, plus the logo rules from section 1. UI work starts here; the
non-negotiable UI rules (start/end, theme tokens, strings.xml) are also in [CLAUDE.md](../CLAUDE.md).

**Status (2026-12-04):** Phase 0 is done through the fallback (no MCP): the Stitch project "Ufuq"
was designed on stitch.withgoogle.com and exported to `design/DESIGN.md` and `design/screens/`
(HTML for 29 screens and states, no PNGs). The theme, Home and the format picker follow it;
deviations are in `design/NOTES.md`.

---

## Logo ("dusk bird")
A bird shaped like a downward chevron (= download arrow) gliding toward a half sun setting on the
horizon, with two reflection lines below. Colors: background `#E8743B` (dusk orange), sun and
reflections `#FFD08A`, bird and horizon `#3A1F12`. Source SVGs in `design/logo/`:
- `ufuq-logo.svg`: full icon (README, store listing, About screen).
- `ufuq-adaptive-background.svg` + `ufuq-adaptive-foreground.svg`: adaptive icon layers (foreground already inside the 66 dp safe zone of the 108 dp canvas). Implemented as `ic_launcher_background.xml` / `ic_launcher_foreground.xml`, wired in `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`; `mipmap-anydpi/` holds full-logo vectors for API 24–25.
- `ufuq-monochrome.svg`: Android 13+ themed icon (`<monochrome>`, `ic_launcher_monochrome.xml`).
- Notification small icon: bird + horizon, white on transparent (`ic_stat_ufuq`).

---

## 7. UI Design via Google Stitch
All screens are designed first in **Google Stitch** (stitch.withgoogle.com), then built natively in Jetpack Compose. Stitch is the visual source of truth; Compose is the only shipped UI.

### A. Stitch MCP Setup (done once by the developer)
- Create an API key in Stitch settings and store it in the `STITCH_API_KEY` environment variable (never in a repo file), then register the server:
  ```bash
  claude mcp add --transport http --scope user stitch https://stitch.googleapis.com/mcp \
    --header "X-Goog-Api-Key: $STITCH_API_KEY"
  ```
  On Windows PowerShell use `--header "X-Goog-Api-Key: $env:STITCH_API_KEY"` on one line.
- Verify with `/mcp` in Claude Code. Tool names differ between server versions (e.g. `create_project`, `generate_screen_from_text`, `edit_screens`, `get_screen`); read the connected server's actual tool list.
- **Fallback (no MCP):** the developer designs the screens on stitch.withgoogle.com with the prompts in §7C, then puts the exported `DESIGN.md`, screenshots and HTML in `/design` (§7D).

### B. Design Brief (every screen)
- **Platform:** Android phone, 360–412 dp wide, Material Design 3 / Material You.
- **Style:** clean, minimal and fast-feeling, close to Seal. Generous spacing, rounded cards (16 dp), large primary actions, no clutter, no ads, no banners.
- **Color:** brand seed **dusk orange `#E8743B`**. Full Material 3 light **and** dark schemes from it (e.g. Material Theme Builder); approximate references: light primary `#A3420E`, primaryContainer `#FFDBCB`, surface `#FFF8F5`; dark primary `#FFB691`, surface `#1A120E`. WCAG AA contrast for text and buttons. Dynamic Color (Android 12+) is opt-in, default **off**, so the brand stays recognizable.
- **Typography:** Material 3 type scale; must render Arabic well (e.g. Noto Sans Arabic / IBM Plex Sans Arabic) alongside Latin.
- **Languages:** Arabic (RTL) and English (LTR). Design Home and Queue in both directions.
- **Icons:** Material Symbols (rounded).
- **Accessibility:** 48 dp minimum touch targets, WCAG AA, progress shown as text as well as color.

### C. Screens (one Stitch project: "Ufuq")
1. **Home:** top app bar with app name + settings icon. Large URL field with paste and clear buttons. Clipboard link chip ("Link found in clipboard — Download?"). Primary "Fetch" button. Below: the 3 most recent downloads. Bottom navigation on all main screens: Home, Downloads, History, Vault.
2. **Format Picker (ModalBottomSheet):** thumbnail, title, uploader, duration. Segmented button Video / Audio. Video: qualities (2160p, 1440p, 1080p, 720p, 480p…) with codec + estimated size; Audio: MP3 / M4A / Opus / FLAC with bitrate. Toggles: embed thumbnail, save to encrypted vault, SponsorBlock. Primary "Download". While extraction runs (13–22 s on a real phone), show the sheet with a clear loading state as soon as the URL arrives.
3. **Share Sheet Overlay:** the same picker over a dimmed third-party app, with a small logo header; no full screen. Since 2026-12-07 a compact floating card (rounded on all sides, max 560 dp) that springs up over a fading scrim; tap outside or Back closes it.
4. **Queue:** a card per task with thumbnail, title, status chip (Queued, Fetching, Downloading, Merging, Paused, Failed), progress bar, percentage, speed, ETA, Pause/Resume and Cancel buttons. Empty state illustration + text.
5. **History:** list or grid of completed files with thumbnail, title, size, date, Video/Audio badge. Tap opens, long-press shares/deletes. Search bar and Video/Audio filter chips.
6. **Settings:** Downloads (default quality, audio format, concurrent downloads 1–3, download folder), Engine (yt-dlp version, "Update engine", automatic updates switch, aria2c toggle), Privacy (save history, clear history, vault auto-lock, biometric unlock), Cookies (entry row), Appearance (theme system/light/dark, language Arabic/English), About (version, GPL-3.0, source code link).
7. **Cookies:** profiles (site icon, domain, cookie count, import date, enable switch). FAB/menu "Login with browser", "Import cookies.txt". One-time warning dialog. Destructive "Clear all cookies".
8. **Vault — Locked:** large lock illustration, "Vault is locked", short explanation (files encrypted and hidden from other apps), primary "Unlock with fingerprint", secondary "Use device PIN", small note "AES-256-GCM · screenshots blocked".
9. **Vault — Unlocked:** "Lock now" in the top bar, banner "All files encrypted · auto-locks when you leave", Video/Audio chips, 2-column grid with lock badges, extended FAB "Move a file to the vault".
10. **History Paused (empty state):** icon, "History is paused", explanation that files stay in Downloads, "Enable history" button, link to privacy settings.
11. **Notifications (reference):** progress with title, percentage, speed, Pause and Cancel; completion with Open. (Already implemented in `NotificationHelper`.)

For each screen also: dark variant, RTL Arabic variant (at least Home, Queue, Format Picker), empty state and error state (e.g. "Login required — Add cookies?").

### D. Exporting Designs into the Repository
```text
design/
├── DESIGN.md            # Exported Stitch design system: colors, typography, spacing, components
├── screens/             # 01-home.png / 01-home.html, 02-format-picker.png / .html, …
└── NOTES.md             # Deviations from Stitch and why
```
Before implementing or changing any UI component, read `design/DESIGN.md` and the matching screen PNG.

### E. Translating Stitch Output into Compose
- Stitch exports HTML/Tailwind: a visual reference only. Never ship HTML, never render it in a WebView, never port CSS literally.
- Map `DESIGN.md` tokens into `ui/theme/`: colors → `lightColorScheme`/`darkColorScheme` (`Color.kt`), fonts → `Typography` (`Type.kt`), corner radii → `Shapes` (`Shape.kt`), spacing → a `Dimens` object. Screens use theme tokens only.
- Use real Material 3 components (`TopAppBar`, `OutlinedTextField`, `ModalBottomSheet`, `SegmentedButton`, `LinearProgressIndicator`, `FilterChip`, `ListItem`, `Switch`).
- `start`/`end`, never `left`/`right`; mirror directional icons with `autoMirror`.
- All text in `strings.xml` (`values/` English, `values-ar/` Arabic).
- `@Preview` for each screen in light, dark and RTL (`locale = "ar"`), compared with the Stitch PNGs.
- If Stitch and the spec conflict, the spec wins; record the difference in `design/NOTES.md`.
