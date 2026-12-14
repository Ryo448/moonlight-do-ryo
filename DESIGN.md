---
name: moonlight-velvet
description: Velvet Screening Room — nocturnal Material Design 3 visual system for Android PC game streaming.
colors:
  velvet-background-dark: "#120E13"
  velvet-surface-container-dark: "#1E1720"
  velvet-surface-container-high-dark: "#271E2A"
  velvet-surface-container-highest-dark: "#332737"
  velvet-primary-dark: "#C84B5B"
  velvet-primary-text-dark: "#F07887"
  velvet-primary-container-dark: "#4B1C25"
  velvet-on-primary-container-dark: "#FFE8EC"
  velvet-tertiary-dark: "#E5B887"
  velvet-tertiary-container-dark: "#3B2B1E"
  velvet-on-surface-dark: "#F5EEF0"
  velvet-on-surface-variant-dark: "#C7B8BF"
  velvet-outline-dark: "#665661"
  velvet-outline-variant-dark: "#382C3B"
  velvet-background-light: "#FBF6F8"
  velvet-surface-container-light: "#EFE4E9"
  velvet-surface-container-high-light: "#E8D9E0"
  velvet-primary-light: "#A62E3F"
  velvet-primary-container-light: "#FFD9DF"
  velvet-on-primary-container-light: "#3F0612"
  velvet-tertiary-light: "#8C5A2B"
  velvet-on-surface-light: "#21191E"
  velvet-on-surface-variant-light: "#5D4D56"
  velvet-outline-variant-light: "#D9C8D1"
typography:
  title-large:
    fontFamily: "Roboto, sans-serif"
    fontSize: "21sp"
    fontWeight: 700
    lineHeight: 1.25
    letterSpacing: "0em"
  title-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "17sp"
    fontWeight: 700
    lineHeight: 1.25
    letterSpacing: "0em"
  body-medium:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: 1.2
    letterSpacing: "0em"
  label-category:
    fontFamily: "Roboto, sans-serif"
    fontSize: "12sp"
    fontWeight: 700
    lineHeight: 1.2
    letterSpacing: "0.06em"
  telemetry-mono:
    fontFamily: "monospace"
    fontSize: "13.5sp"
    fontWeight: 700
    lineHeight: 1.2
    letterSpacing: "0em"
rounded:
  chip: "8dp"
  tile: "16dp"
  fab: "16dp"
  banner: "18dp"
  card: "20dp"
  dialog: "24dp"
spacing:
  xs: "4dp"
  sm: "8dp"
  md: "12dp"
  lg: "16dp"
  xl: "20dp"
  2xl: "24dp"
components:
  live-signal-strip:
    backgroundColor: "{colors.velvet-primary-container-dark}"
    textColor: "{colors.velvet-on-primary-container-dark}"
    typography: "{typography.telemetry-mono}"
    rounded: "{rounded.banner}"
    padding: "12dp 16dp"
  host-card:
    backgroundColor: "{colors.velvet-surface-container-dark}"
    textColor: "{colors.velvet-on-surface-dark}"
    rounded: "{rounded.card}"
    padding: "16dp"
  fab-primary:
    backgroundColor: "{colors.velvet-primary-dark}"
    textColor: "#FFF5F6"
    rounded: "{rounded.fab}"
    height: "56dp"
  tonal-icon-button:
    backgroundColor: "{colors.velvet-surface-container-high-dark}"
    textColor: "{colors.velvet-on-surface-dark}"
    rounded: "999dp"
    size: "48dp"
  stream-keyboard-panel:
    backgroundColor: "#DE1E1720"
    textColor: "{colors.velvet-on-surface-dark}"
    rounded: "14dp"
    padding: "4dp"
---

# Design System: moonlight-velvet

## Overview

**Creative North Star: "Velvet Screening Room"**

`moonlight-velvet` is a Material Design 3 native Android interface (`Theme.Material3.DayNight.NoActionBar`, `minSdk 21`) designed for touch-first low-latency PC game and desktop streaming. Its primary nocturnal palette pairs deep plum-charcoal grounds (`#120E13`) with warm tonal plum containers (`#1E1720`, `#271E2A`, `#332737`) so PC host states scan effortlessly in dim rooms while game box art remains the brightest object on screen. A first-class Velvet Matinee light scheme (`#FBF6F8`, `#EFE4E9`) preserves identical hierarchy and semantic meaning in bright daylight.

The visual language refuses both generic unstyled Holo/grey utility lists and high-saturation neon-RGB gaming HUDs. Instead, brand identity comes from restrained velvet crimson accents paired with the existing crimson blood-moon emblem, warm amber state markers strictly for PIN pairing, and tabular monospace typography reserved for live stream telemetry (`720p · 60fps · 10 Mbps`) and IP addresses.

**Key Characteristics:**
- Tonal plum-surface elevation (`0dp` card elevation + `1dp` outline strokes) replacing noisy drop shadows.
- Single-baseline Live Signal strip surfacing active resolution, frame rate, and bitrate across `PcView`, `AppView`, and `StreamSettings`.
- Explicit multi-channel status coding (color + distinct icon/dot geometry + text pill) replacing legacy opacity dimming.
- Minimum `48dp × 48dp` touch targets, edge-to-edge `WindowCompat` system-bar insets, and verified `1.3×` font-scale resilience.

## Colors

The palette is organized around nocturnal velvet neutrals, a crimson live-signal primary role, and a warm amber tertiary role reserved solely for pending pairing states.

### Primary
- **Velvet Crimson** (`#C84B5B` dark / `#A62E3F` light): Reserved for primary calls to action (`+ Add PC` Extended FAB, `Open library` / `Add computer` filled buttons), active `MaterialSwitch` tracks, slider thumbs, and running game play badges.
- **Wine Rose Container** (`#4B1C25` dark / `#FFD9DF` light): Owns the signature Live Signal strip (`bg_velvet_banner`), profile pills, and online paired host icon tiles (`bg_velvet_tile_online`). Paired with `#FFE8EC` / `#3F0612` foreground text and `#F5B5BF` / `#7A2433` muted labels.
- **Rose Accent Text** (`#F07887` dark / `#9E2738` light): High-contrast primary accent for section headers (`BASIC SETTINGS`), dialog action buttons (`OK`), and settings telemetry readouts.

### Secondary
- **Muted Mauve** (`#D6B8C4` dark / `#6B5360` light) and **Plum Container** (`#362839` dark / `#EEDDE6` light): Supports tonal secondary actions (`Pair`, `Options`) and subtle interactive feedback without competing with primary crimson CTAs.

### Tertiary
- **Warm Amber** (`#E5B887` dark / `#8C5A2B` light) with **Amber Container** (`#3B2B1E` dark / `#FBE4CC` light): Dedicated exclusively to `Unpaired` / PIN-required host states (`bg_velvet_tile_pair`, `bg_velvet_pill_pair`), separating setup-needed hosts from ready (`Online · Paired`) and unreachable (`Offline`) hosts at a glance.

### Neutral
- **Obsidian Plum Canvas** (`#120E13` dark / `#FBF6F8` light): Root window background across all non-streaming activities.
- **Layered Velvet Containers** (`#1E1720` default, `#271E2A` high, `#332737` highest in dark; `#EFE4E9`, `#E8D9E0`, `#DFCDD6` in light): Separates cards, top-bar tonal buttons, and Material 3 dialogs (`#271E2A` dark / `#E8D9E0` light) from the ground.
- **Plum Hairlines** (`#382C3B` dark / `#D9C8D1` light `outline_variant`, `#665661` dark / `#8C7A84` light `outline`): Crisp `1dp` card borders, preference category rules, and `SeekBar` inactive tracks.

### Named Rules
**The Crimson Signal Rule.** Saturated crimson (`#C84B5B` / `#A62E3F`) appears only on primary interactive triggers, active switches, live stream indicators, and running-session badges — never as decorative card fills or inactive state tints.

**The Semantic State Separation Rule.** Host states are never communicated by opacity alone: Online/Paired uses Wine Rose + solid pulsing dot, Unpaired uses Warm Amber + lock vector, Checking uses `CircularProgressIndicator`, and Offline uses neutral Plum Surface + crossed-monitor vector.

## Typography

**Body & UI Font:** `Roboto` (Android system Material 3 workhorse stack)
**Telemetry & Address Font:** `monospace` (tabular numerals for stream specs, IP/hostnames, and SeekBar numeric readouts)

**Character:** Compact, scannable product typography (`1.125–1.25` step ratio) that keeps dense settings and host cards legible at `1.0×` and `1.3×` system font scales (`sp` units everywhere).

### Hierarchy
- **Top Bar Wordmark / Screen Title** (`Bold`, `20sp–21sp`, line-height `1.25`): `moonlight-velvet` wordmark and activity headers (`Streaming Settings`, `Add PC Manually`, host name in `AppView`).
- **Card & Preference Title** (`Bold` / `Medium`, `16sp–17sp`): Host names (`pc_grid_item`), game titles (`app_grid_item`), and preference titles (`preference_item_velvet`).
- **Body & Preference Summary** (`Regular`, `13sp–14sp`, line-height `1.15–1.2`): Host subtitles, active-value-prefixed preference summaries (`720p — ...`), and empty-state instructions.
- **Category & Action Label** (`Bold`, `12sp–13sp`, `0.06em` tracking on uppercase category headers): Preference group headings (`BASIC SETTINGS`) and compact pill labels (`Unpaired`, `Pair`).
- **Telemetry Monospace** (`Bold`, `12.5sp–14sp` and `34sp` in `SeekBarPreference` readout): Stream profile (`720p · 60fps · 10 Mbps`), manual host input, and live performance overlay (`activity_game.xml`).

### Named Rules
**The Monospace Telemetry Rule.** Use `monospace` strictly for resolution/FPS/bitrate strings, network addresses, and live numeric readouts — never as decorative styling on prose headings.

## Layout

Activities use full edge-to-edge rendering (`WindowCompat.setDecorFitsSystemWindows(window, false)`) with `ViewCompat` window-inset listeners applying top/horizontal system-bar and display-cutout padding on root containers and bottom navigation/IME padding on scrollable lists and FAB margins (`UiHelper.applyStatusBarPadding`, `UiHelper.applyBottomMarginInsets`).

- **Phone Portrait (`<600dp`):** `64dp` top bar (`16dp` horizontal padding), full-width Live Signal strip (`16dp` horizontal margins), single-column `300dp` `GridView` for PCs (`12dp` spacing, `96dp` bottom clearance for FAB), and 2-column `156dp` box-art grid (`112dp` in small icon mode) for `AppView`.
- **Phone Landscape (`layout-land`):** Compact `60dp` top bar folding the Live Signal readout into an inline header pill beside `moonlight-velvet`, freeing full vertical height for a 2-column host grid.
- **Tablet (`sw600dp`, `800dp+`):** `PcView` widens grid columns to `360dp` (`24dp` outer padding, `16dp` spacing) so host cards display full IP addresses without truncation across 2–3 columns. `StreamSettings` centers its top bar and preference list within a `640dp` readable column (`~60–72ch`) so switches remain aligned with labels.

## Elevation & Depth

This system uses **tonal surface layering and `1dp` hairline borders** rather than drop shadows. Cards (`MaterialCardView`), banners, and empty states sit at `cardElevation="0dp"` and separate from the `#120E13` / `#FBF6F8` canvas through deliberate tonal steps (`#1E1720`, `#271E2A`, `#332737`) and `1dp` `velvet_outline_variant` strokes (upgraded to `velvet_featured_stroke` on online paired hosts). Dialogs step up to `velvet_surface_container_high` (`24dp` rounded corners), while the floating `ExtendedFloatingActionButton` retains standard Material 3 FAB elevation.

**The Flat-With-Stroke Rule.** Surface cards stay at `0dp` elevation and rely on tonal fill + `1dp` border; reserve elevated shadow depth exclusively for the floating `+ Add PC` Extended FAB.

## Shapes

Every container follows a consistent soft-chamfered Material 3 radius ladder defined in `dimens.xml`:
- **Status Chips:** `8dp` (`velvet_radius_chip`) for `Online · Paired`, `Unpaired`, `Offline`, `Checking…`.
- **Overlay Pills & Keyboard Panels:** `12dp–14dp` (`bg_stream_overlay_pill`, `StreamKeyboardMenu`, `TextInputLayout.OutlinedBox`).
- **Icon Tiles & Extended FAB:** `16dp` (`velvet_radius_tile`, `velvet_radius_fab`).
- **Banners & App Box-Art Cards:** `18dp` (`velvet_radius_banner`).
- **Host Cards & Form Containers:** `20dp` (`velvet_radius_card`).
- **Dialogs:** `24dp` (`velvet_radius_dialog`).
- **Top-Bar Icon Buttons, Profile Pills & Running Badges:** `999dp` / oval (`bg_velvet_icon_tonal`, `bg_velvet_profile_pill`, `bg_velvet_badge_running`).

## Components

All components share uniform Material 3 touch targets (`48dp` minimum), `24dp` uniform-stroke vector icons (`ic_velvet_*`), and DayNight color-role resolution.

### Buttons & Actions
- **Primary Extended FAB (`manuallyAddPc`):** `16dp` corners, `velvet_primary` fill, `velvet_on_primary` label/icon, inset-aware bottom-end margin.
- **Filled CTA (`addPcButton`, `Open library` pill):** `14dp–20dp` corners, `velvet_primary` fill, bold sentence-case label.
- **Tonal Icon Buttons (`settingsButton`, `helpButton`, back buttons):** `48dp × 48dp` circular `bg_velvet_icon_tonal` with centered `24dp` vector icon and explicit `contentDescription`.

### Signature Component: Live Signal Strip (`velvetProfileBanner` / `appProfileBanner`)
- **Structure:** `18dp` rounded `velvet_primary_container` strip pairing the layered pulsing crimson indicator (`bg_velvet_pulse_dot`), single-line status label (`Ready to stream` / `Session active`), and right-aligned monospace stream profile (`720p · 60fps · 10 Mbps`). Folds into a compact pill (`bg_velvet_profile_pill`) in landscape top bars and displays as a subtitle line beneath `Streaming Settings`.

### Cards (`pc_grid_item.xml`, `app_grid_item.xml`)
- **Host Card:** `20dp` `MaterialCardView` with `16dp` internal padding, `48dp` state-tinted icon tile, host title + IP/hint subtitle, bottom status chip, and trailing action pill (`Open library`, `Pair`, `Options`).
- **App Box-Art Card:** `18dp` `MaterialCardView` (`216dp` standard / `152dp` small) with edge-to-edge `centerCrop` poster, bottom linear gradient scrim (`bg_app_card_scrim`), fallback title, and top-end crimson running play badge (`ic_velvet_play`).

### Settings & Dialogs (`StreamSettings`, `SeekBarPreference`, `Dialog`, `SpinnerDialog`)
- **Preference Rows (`preference_item_velvet.xml`):** `60dp` minimum height, `16dp` horizontal padding, divider-free `ListView`, active-value summary prefixes (`<entry> — <description>`), and `MaterialSwitch` (`preference_widget_switch_velvet.xml`) with `velvet_switch_track`/`velvet_switch_thumb` selectors.
- **Dialogs:** `MaterialAlertDialogBuilder` (`24dp` radius, `velvet_surface_container_high`) with styled `OK`/`Cancel` buttons, `CircularProgressIndicator` in `SpinnerDialog`, `OutlinedBox` numeric inputs in `dialog_custom_resolution.xml`, and `34sp` bold monospace readout + high-contrast `velvet_outline` track in `SeekBarPreference`.

### In-Stream Overlays (`StreamKeyboardMenu`, `activity_game.xml`)
- **StreamKeyboardMenu:** Defaults to bottom-end (`safe.right - targetSize`, `safe.bottom - targetSize`) to stay clear of top-left `performanceOverlay` and top-right `notificationOverlay`; uses `@color/velvet_keyboard_*` tokens (`#DE1E1720` panel, `#EE59212E` active selection, `#FF788A` modifier dot) and `12dp` translucent `bg_stream_overlay_pill` telemetry pills.

## Do's and Don'ts

### Do:
- **Do** resolve all colors through `colors.xml` / `values-night/colors.xml` so both Dark (Velvet Screening Room) and Light (Velvet Matinee) schemes stay contrast-compliant.
- **Do** keep every interactive icon button at least `48dp × 48dp` with an `8dp` minimum gap and localized `contentDescription` across `values`, `values-pt`, and `values-pt-rBR`.
- **Do** apply `UiHelper.applyStatusBarPadding` / `UiHelper.applyBottomMarginInsets` to every new scrollable container or bottom-anchored control.
- **Do** keep stream specs and numeric diagnostics in `monospace` while keeping UI copy in `Roboto`.

### Don't:
- **Don't** stack uppercase eyebrows above headings or numeric readouts (`craft-floor.md` ban); keep Live Signal strips inline on a single baseline.
- **Don't** fade entire host cards to `0.4` alpha for offline states; tint text and icon containers semantically so labels remain readable.
- **Don't** let tablet layouts (`sw600dp`) stretch preference lists full-bleed past `640dp` or squeeze host cards narrow enough to truncate IP addresses.
- **Don't** spawn `StreamKeyboardMenu` or in-stream controls at `(0, 0)` where `performanceOverlay` renders.
