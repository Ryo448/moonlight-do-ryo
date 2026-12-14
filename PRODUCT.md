# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

PC owners streaming games and desktop applications from a Windows host (Sunshine or NVIDIA GameStream) to Android phones and tablets, primarily using touchscreen interaction along with remote keyboard and mouse shortcuts.

## Product Purpose

Deliver low-latency PC game and desktop streaming on Android with a modern, clear, and responsive interface for discovering and pairing hosts, browsing and launching apps/games, tuning stream and touch settings, adding PCs manually, and accessing quick keyboard shortcuts during active streams.

## Positioning

`moonlight-velvet` is a custom fork of Moonlight Android built specifically around enhanced multi-touch velocity tuning (split-screen/zone sensitivity control and flat-region jitter reduction), custom stream resolution configuration, and a draggable in-stream keyboard shortcuts and modifier overlay (`StreamKeyboardMenu`).

## Operating Context

- Primary devices: Android phones and tablets in portrait and landscape orientations.
- Primary input: Touch on screen, complemented by the floating in-stream keyboard shortcuts/modifiers overlay and remote cursor/keyboard input.
- Core workflows:
  1. Discover local/remote PCs, view live status (online, offline, unpaired, searching), pair, Wake-on-LAN, or add a PC manually by IP/hostname (`PcView`, `AddComputerManually`).
  2. Browse a paired PC's app/game library with box art, launch or resume sessions, and manage hidden apps (`AppView`).
  3. Configure video, custom resolution, audio, multi-touch sensitivity, on-screen controls, and host preferences (`StreamSettings`).
  4. Stream full-screen with minimal, unobtrusive overlays (`Game`, `StreamKeyboardMenu`, performance/notification overlays).

## Capabilities and Constraints

- Native Android Java application (`compileSdk 34`, `targetSdk 34`, `minSdk 21`, Gradle 8.5.1, NDK `27.0.12077973`).
- AndroidX and Material Components dependencies may be added in Gradle while maintaining `minSdk 21` compatibility (`android.useAndroidX=true` in `gradle.properties`).
- Preserve all existing streaming, networking, pairing, crypto, `PreferenceConfiguration` SharedPreferences keys, multi-touch sensitivity logic, custom resolution logic, and `StreamKeyboardMenu` functionality.
- Keep default (`values`) and Portuguese (`values-pt`, `values-pt-rBR`) string resources synchronized for any added or updated UI copy.
- Screen scope: Redesign the full app UI cohesively — `PcView`, `AppView`, `StreamSettings`, `AddComputerManually`, dialogs (`Dialog`, `SpinnerDialog`, custom resolution dialog), and in-stream overlays (`StreamKeyboardMenu`, performance/notification overlays) — while preserving the streaming video surface behavior in `Game`.

## Brand Commitments

- Preserve the app name `moonlight-velvet`.
- Preserve the existing crimson blood-moon launcher icon (`app/src/main/res/mipmap-*/ic_launcher*.png`).

## Evidence on Hand

- Existing Android project in `app/src/main/` with activities (`PcView`, `AppView`, `StreamSettings`, `AddComputerManually`, `Game`, `HelpActivity`), custom launcher icons, and localized strings.
- Local build and verification environment available: Android SDK (`C:\Users\marya\AppData\Local\Android\Sdk`), NDK `27.0.12077973`, Android Studio JBR (`C:\Program Files\Android\Android Studio\jbr`), and emulator AVD `Medium_Phone_API_36.1`.
- No external testimonials, benchmarks, or marketing claims exist; do not fabricate any.

## Product Principles

1. Touch-first speed: connecting to a PC, browsing games, and launching a stream require minimal taps and ergonomic touch targets in portrait and landscape.
2. Scannable technical clarity: host availability, pairing state, and dense streaming settings are organized for instant scanning without hiding power-user controls.
3. Unobtrusive during streaming: in-stream overlays (`StreamKeyboardMenu`, stats, notifications) stay crisp and reachable without distracting from gameplay.
4. Cohesive native Android craft: every screen, sheet, and dialog shares one modern Material 3 interaction language and respects system insets, predictive Back, and dark/light themes.

## Accessibility & Inclusion

- Minimum 48×48 dp touch targets across interactive controls.
- Scalable typography (`sp` units) verified at 1.3× system font scale.
- First-class dark and light themes with contrast-compliant surfaces and content descriptions for icon-only actions.
