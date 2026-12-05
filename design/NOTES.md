# Design notes

Deviations from Stitch and why (DESIGN_BRIEF §7D).

## Source (2026-12-04)
The Stitch project "Ufuq" was designed in the browser (no MCP) and exported: `design/DESIGN.md`
and the HTML of each screen in `design/screens/`. Stitch's export has no PNGs, so screens are
compared with the HTML opened in a browser. The theme, Home and the format picker follow it; the
other screens follow it when their phase step is built.

## Theme
- **Colors:** the full light and dark Material 3 schemes from Stitch ("Dusk Horizon", seed
  `#E8743B`), copied role by role into `Color.kt`. Text/background pairs pass WCAG AA (lowest 5.70).
- **Progress bars use primary, not dusk orange.** Stitch draws progress in `#E8743B`, which has only
  2.34:1 against the track (WCAG asks 3:1 for UI parts); primary has 4.88:1.
- **Typography:** IBM Plex Sans Arabic, as in DESIGN.md, with Material 3's sizes, semibold titles,
  headlines and labels, and tabular figures. Only Regular and SemiBold are bundled (`res/font/`,
  ~480 KB from google/fonts; OFL in `third_party/ibm-plex-sans-arabic/`); labelSmall uses SemiBold
  instead of Medium so no third weight is needed. Downloadable fonts aren't used: they need Google
  Play services, which F-Droid users may not have. (Until 2026-12-05 the app used the system font.)
- **Shapes:** medium 16 dp for cards and rows; thumbnails inside cards use 12 dp.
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
- **Recent downloads:** the 3 newest tasks, with live progress, from the download queue, as Stitch
  cards (16:9 thumbnail, title, status line with percent, thin progress bar).
- **Clipboard chip:** keeps its dismiss button (Stitch has none) so the chip can be hidden without
  pasting, and uses the `content_paste` icon instead of `content_paste_go` (one icon file less).
- **URL field:** Stitch's placeholder ("Paste a video link") replaces the floating label.

## Downloads (queue, Phase 3, step 3)
- **What's listed:** unfinished and failed tasks, newest first. Completed and canceled tasks go to
  History.
- **Pause is disabled while merging or saving,** as in Stitch: stopping then would make yt-dlp start
  that step again.
- **Status line:** the chip already names the status, so the line leaves out "Downloading" and shows
  percent, size, speed and time left; other phases (video, audio, merging) stay in the line.
- **Icons:** Stitch's chip icons (`downloading`, `call_merge`, `pause_circle`, `error`); Queued has
  none. The empty state shows the download icon in a rounded box instead of Stitch's horizon drawing.
- **Paused cards** show no progress bar: live progress is in memory only (SPEC §6E) and is gone
  once the task stops.

## History (Phase 3, step 3)
- **What's listed:** completed downloads with a saved file, newest first; search by title and
  All/Video/Audio filters, as in Stitch.
- **Video or Audio** comes from what the user chose in the picker, not the file type: an
  original-audio download from YouTube can be a `.webm` file.
- **Long-press menu:** Open, Share, Move to vault (once the vault is set up) and Delete, which asks
  first and deletes the file only if "Also delete the file" is ticked (Phase 4.5).
- **History is paused** (Stitch 10) shows only when nothing is kept; items kept from before stay
  listed until cleared. "Enable history" turns it back on; "Privacy settings" opens Settings.

## Settings (Phase 3, step 3)
- **Sections:** Downloads, Engine, Privacy, Cookies, Appearance and About. Engine also has the
  experimental "Parallel video and audio" switch (Phase 5).
- **Privacy:** Save history (turning it off asks, with "Also clear existing history"), Clear
  history (with "Also delete the files") and Vault auto-lock (immediately, 1 or 5 minutes).
  Stitch's "Biometric unlock" switch is left out: the system prompt offers the fingerprint and the
  PIN itself.
- **Download folder** is shown, not chosen: the MediaStore copy to `Download/Ufuq` is the only
  export path (CLAUDE.md rule 12), so the row has no action.
- **Allow notifications** appears only while notifications are off (Android 13+); after Android
  stops asking, it opens the system notification settings.
- **Theme:** System, Light or Dark, plus **Wallpaper colors** (Dynamic Color, Android 12+, off by
  default, DESIGN_BRIEF §7B).
- **Language** opens Android 13+'s per-app language screen (`res/xml/locales_config.xml`) instead of
  Stitch's Arabic/English toggle: switching inside the app would need AppCompat. Hidden below 13.
- **Choices** (quality, audio format, theme) open a dialog with radio buttons.
- **aria2c** is off by default and never used for YouTube (SPEC §6I.3).

## Share sheet (Phase 4)
- **Same picker as Home,** with Stitch 03's header (logo, "Ufuq", "Quick download") and "Open app"
  below Download. The quality list isn't cut to 3 rows: it scrolls like Home's.
- **Logo:** the launcher icon's two layers in a 28 dp rounded square, not a separate drawing.
- **The scrim** is the bottom sheet's own; the window itself is transparent and has no dim of its
  own, so the other app isn't dimmed twice.
- **No link in the shared text:** a toast ("No link found…") instead of an empty sheet.
- **After Download** the sheet closes with a toast, since there is no snackbar over another app.

## Vault (Phase 4.5)
- **Locked** (Stitch 08): one "Unlock" button instead of "Unlock with fingerprint" and "Use device
  PIN": the system prompt offers both, and below Android 11 it can't offer a strong biometric and
  the PIN separately. The lock icon stands in for Stitch's padlock-over-horizon drawing.
- **Unlocked** (Stitch 09): banner, All/Video/Audio chips, 2-column grid with a lock badge on each
  thumbnail, "Lock now", and the "Move a file to the vault" button (folder icon instead of
  `drive_file_move`). Long-press: Play, Export, Delete. Waiting vault downloads show "Saving…".
- **Set up and key lost** aren't in Stitch: the same centered layout, with the warnings from SPEC
  §6H.9, or "Reset vault" after the key is gone.
- **Every vault screen and the player** block screenshots and the Recents preview (`FLAG_SECURE`).
- **Icons:** existing ones stand in for `fingerprint`, `enhanced_encryption`, `drive_file_move` and
  `delete` (lock, lock, folder, close), so nothing new was downloaded.
- **Queue:** vault downloads show "Private download" and a lock instead of the title and thumbnail;
  one waiting for the vault shows "Unlock the vault to finish saving" with "Open vault".

## Cookies (Phase 5)
- **Stitch 07** as designed: profile cards (letter avatar, site, "14 cookies · imported …", switch),
  the "Add cookies" extended FAB with its menu, and the outlined "Clear all cookies" (red text).
  The site letter is used for every site; Stitch's globe icon for other sites isn't.
- **Not in Stitch:** long-press a site to remove it (a hint says so under the list); an empty state;
  a card "<site> needs a login" with "Log in to <site>" when opened from a login error; the site
  list (YouTube, Instagram, Facebook, X, TikTok, Other site…) and the address dialog.
- **Warning dialog:** Stitch's title and text, plus SPEC §6F.5's points (own accounts, YouTube may
  flag accounts, cookies expire), before the first login or import only.
- **Login screen:** close button, "Log in to <site>" with the page's host under it, "Done".
- **Login required** (Stitch 02-login-required): lock in a circle, "Login required", the text,
  "Add cookies" and "Cancel", inside the picker sheet.
- **Icons:** `ic_add` drawn by hand (the standard plus); the lock, folder and open-in-new icons
  stand in for `lock_person`, `security`, `upload_file` and `captive_portal`.

## Playlist picker (Phase 5, not in Stitch)
- Same sheet as the format picker: playlist thumbnail (first entry's), title, "uploader · N videos";
  "Select all" with a three-state box and "N selected"; a scrolling list of numbered entries with
  checkboxes and durations; Video/Audio segments; quality or format as chips; the SponsorBlock and
  vault switches; "Download N".
- **Skip sponsors** (format and playlist pickers, YouTube only): a switch row like the vault's,
  with the movie icon.

## Icons
Material Symbols Rounded from `google/material-design-icons` (Apache 2.0), downloaded with the
developer's OK on 2026-12-05: arrow_back, chevron_right, search, share, open_in_new, check,
downloading, call_merge, pause_circle, system_update, folder_open. Directional ones
(arrow_back, chevron_right, call_merge, open_in_new) carry `autoMirrored`.

## Format picker (Phase 3, step 2)
- **Loading:** Stitch's placeholders for thumbnail and title, plus a line that extraction can take
  a while (it took over a minute on a slow connection; see docs/PROGRESS.md).
- **Error:** the error card with "Try again" as in Stitch; yt-dlp's message is shown below it.
- **Omitted toggle:** "embed thumbnail" (always on, per SPEC §6A.2). SponsorBlock came with Phase 5
  as "Skip sponsors", shown for YouTube links only.
- **Save to encrypted vault** (not in Stitch): a switch row with the lock icon above Download, shown
  only once the vault is set up, in Home's picker and the share sheet.
- **Video list:** one option per height; H.264 is preferred so video and audio merge into MP4
  without re-encoding (SPEC §6I.5). The frame rate is shown only above 30 fps. The size shown is
  that of the exact formats downloaded; "about" marks an estimate (from bitrate × duration when the
  site reports no size, as for HLS).
- **Audio list:** "Original audio" first (no conversion), then MP3, M4A, Opus and FLAC conversions
  with a note that converting is slower. Sizes of conversions aren't known in advance.
- **Thumbnails:** a small built-in loader (http(s) only, 3 MB limit, 8 MB memory cache) instead of
  an image library.
