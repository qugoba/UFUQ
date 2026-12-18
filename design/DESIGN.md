---
name: "Ufuq — Dusk Horizon Design System"
description: "Material Design 3 design system for Ufuq (أُفُق), a fast, minimal, ad-free Android video and audio downloader."
---

> Exported from the Google Stitch project "Ufuq" on 2026-12-04 (Stitch design system
> "Ufuq — Dusk Horizon"). Screens are in `screens/` as HTML references; see DESIGN_BRIEF §7D–E
> for how they map to Compose and `NOTES.md` for deviations.

## Overview

Ufuq (أُفُق) is a fast, minimal, ad-free Android video and audio downloader inspired by Seal. The interface is built around calm utility: one clear primary action on launch, generous breathing room, and zero promotional clutter. Every surface, icon, and typographic step follows Material Design 3 with warm dusk-orange accents and bilingual Latin/Arabic legibility.

## Colors

The palette is anchored by **Dusk Orange** (`#E8743B`), evoking a warm horizon at dusk. Light mode uses deep terracotta primary (`#A3420E`) on warm off-white surfaces (`#FFF8F5`) for crisp WCAG AA contrast, while dark mode shifts to soft peach (`#FFB691`) over deep espresso (`#1A120E`).

- **Dusk Orange (`dusk-orange`):** Brand seed accent used for progress indicators and brand highlights.
- **Primary & Primary Container:** Drives the main "Fetch" action, active navigation indicator, and suggestion chip accents.
- **Tonal Surfaces:** Warm neutral surface tiers (`surface-container-low` through `surface-container-highest`) separate cards and bottom navigation without heavy borders or drop shadows.
- **Semantic Status:** Error tokens (`error`, `error-container`) communicate failed downloads and retry states clearly alongside text and icons.

```yaml
colors:
  dusk-orange: "#E8743B"
  light:
    primary: "#A3420E"
    on-primary: "#FFFFFF"
    primary-container: "#FFDBCB"
    on-primary-container: "#3A1200"
    secondary: "#77584B"
    on-secondary: "#FFFFFF"
    secondary-container: "#FFDBCD"
    on-secondary-container: "#2C160C"
    tertiary: "#715D25"
    on-tertiary: "#FFFFFF"
    tertiary-container: "#FFE39E"
    on-tertiary-container: "#241A00"
    error: "#BA1A1A"
    on-error: "#FFFFFF"
    error-container: "#FFDAD6"
    on-error-container: "#410002"
    background: "#FFF8F5"
    on-background: "#231915"
    surface: "#FFF8F5"
    surface-dim: "#EDD5CC"
    surface-bright: "#FFF8F5"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#FFF1EC"
    surface-container: "#FEEAE2"
    surface-container-high: "#F9E4DC"
    surface-container-highest: "#F6DED5"
    on-surface: "#231915"
    surface-variant: "#F6DED5"
    on-surface-variant: "#53433D"
    outline: "#85736C"
    outline-variant: "#D8C2B9"
    inverse-surface: "#382E2A"
    inverse-on-surface: "#FFEDE7"
    inverse-primary: "#FFB691"
  dark:
    primary: "#FFB691"
    on-primary: "#5B2100"
    primary-container: "#7E3000"
    on-primary-container: "#FFDBCB"
    secondary: "#E6BEAD"
    on-secondary: "#442A1F"
    secondary-container: "#5D4034"
    on-secondary-container: "#FFDBCD"
    tertiary: "#DEC482"
    on-tertiary: "#3D2E00"
    tertiary-container: "#56450F"
    on-tertiary-container: "#FCE09B"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#1A120E"
    on-background: "#F9E1D7"
    surface: "#1A120E"
    surface-dim: "#1A120E"
    surface-bright: "#3D302A"
    surface-container-lowest: "#130D0A"
    surface-container-low: "#231915"
    surface-container: "#281D18"
    surface-container-high: "#332722"
    surface-container-highest: "#3E312B"
    on-surface: "#F9E1D7"
    surface-variant: "#53433D"
    on-surface-variant: "#D8C2B9"
    outline: "#A08D85"
    outline-variant: "#53433D"
    inverse-surface: "#F9E1D7"
    inverse-on-surface: "#382E2A"
    inverse-primary: "#A3420E"
```

## Typography

Ufuq uses **IBM Plex Sans Arabic** across the entire Material Design 3 type scale so English and Arabic titles, URLs, and metadata share one harmonious, legible geometric voice. **IBM Plex Mono** is available for raw URLs or technical diagnostics when needed. Numerical progress percentages, file sizes, and transfer speeds use `tabular-nums` so live updates never jitter.

Icons: Material Symbols Rounded

```yaml
typography:
  display-sm:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 36px
    fontWeight: 600
    lineHeight: 44px
    letterSpacing: 0px
  display-sm-mobile:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 32px
    fontWeight: 600
    lineHeight: 40px
    letterSpacing: 0px
  headline-md:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 28px
    fontWeight: 600
    lineHeight: 36px
    letterSpacing: 0px
  headline-sm:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 24px
    fontWeight: 600
    lineHeight: 32px
    letterSpacing: 0px
  title-lg:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 22px
    fontWeight: 600
    lineHeight: 28px
    letterSpacing: 0px
  title-md:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0.15px
  title-sm:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  body-lg:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 24px
    letterSpacing: 0.25px
  body-md:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0.25px
  body-sm:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.4px
  label-lg:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.5px
  label-sm:
    fontFamily: "IBM Plex Sans Arabic"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.5px
  mono-sm:
    fontFamily: "IBM Plex Mono"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

Designed for a 412dp Android phone viewport using a single-column fluid layout with 16px horizontal screen margins and a strict 4dp/8dp spacing rhythm. Every interactive target—icon buttons, suggestion chips, list rows, and bottom navigation items—maintains at least a 48dp (48px) touch target height.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 16px
  touch-target: 48px
```

## Elevation & Depth

Ufuq uses Material 3 tonal surface layering rather than drop shadows. The base canvas sits on `surface` (`#FFF8F5`), recent download cards sit on `surface-container-low` (`#FFF1EC`), and the bottom navigation bar sits on `surface-container` (`#FEEAE2`) with a `primary-container` (`#FFDBCB`) active pill indicator. Outlined text fields and suggestion chips use `outline` / `outline-variant` strokes with zero blur or glassmorphism.

## Shapes

Cards and download rows use generous 16dp (`16px`) rounded corners. Video thumbnails inside 16dp cards step down to 12dp (`12px`) so inner and outer radii stay concentric. Primary action buttons, suggestion chips, progress bars, and navigation indicators use full pill rounding (`9999px`).

```yaml
rounded:
  xs: 4px
  sm: 8px
  md: 12px
  lg: 16px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Interactions feel immediate and tactile, matching native Android Material 3 motion curves. Button presses and chip taps respond within 100ms, while progress bars and sheets ease smoothly with emphasized deceleration. Nothing loops decoratively.

```yaml
motion:
  state-change:
    duration: 100ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 250ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone:** Direct, calm, and utility-first. Never promotional, never chatty.
- **Capitalization:** Sentence case for all labels, chips, section headers, and status lines ("Paste a video link", "Recent downloads", "Tap to retry").
- **Status formatting:** Concise middle-dot separated metadata with `tabular-nums` ("Downloading · 42% · 1.2 MB/s", "Completed · 82 MB", "Failed · Tap to retry").
- **Action labels:** Clear single-verb actions ("Fetch", "Download?", "Tap to retry").

## Components

Stitch's component sticker sheets (`components/*.html`) were not part of the export. The screens in
`screens/` show every component in use; Compose uses the real Material 3 components (§7E).

## Screens

| File | Screen (DESIGN_BRIEF §7C) | Variants |
|---|---|---|
| `01-home` | Home | `-dark`, `-ar` |
| `02-format-picker` | Format picker, Video tab | `-dark`, `-ar` |
| `02-format-picker-audio` | Format picker, Audio tab | `-dark` |
| `02-format-picker-loading` | Format picker loading and error | |
| `02-format-picker-login-required` | "Login required" error | |
| `03-share-sheet` | Share sheet overlay | `-dark`, `-ar` |
| `04-downloads` | Queue | `-dark`, `-ar`, `-empty` |
| `05-history` | History | `-dark`, `-empty` |
| `06-settings` | Settings | `-dark` |
| `07-cookies` | Cookies + warning dialog | `-dark` |
| `08-vault-locked` | Vault, locked | `-dark` |
| `09-vault-unlocked` | Vault, unlocked | `-dark` |
| `10-history-paused` | History paused | |

Open a file in a browser to view it (it loads Tailwind and fonts from the internet). These files are
references only: never shipped, never shown in a WebView.
