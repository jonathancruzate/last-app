# Last App

A 1-tap shortcut that opens the last app you were using. No Recents
screen in between.

Package: `com.jonathancruzate.lastapp` · version 0.1.0 (versionCode 1) ·
minSdk 29, targetSdk 35

## Why a custom app?

Checked first (reuse-first): Samsung's One Hand Operation + (Good Lock)
has a "Previous app" gesture, and Floatify / Swiftly Switch offer
"Switch to Last App" actions. Jonathan explicitly chose a custom build
anyway: a plain home-screen icon and a Quick Settings tile, with no
extra gesture layer, no ads, and no third-party code.

## What it does

- **Launcher icon / pinned shortcut (TrampolineActivity).** A
  transparent, no-display activity. Tap it from home and it jumps
  straight to the most recent real app, skipping: Last App itself, the
  launcher (HOME handlers are resolved dynamically; One UI Home is
  also named explicitly), System UI, and the Android system package.
- **Quick Settings tile (LastAppTileService).** Tapped from inside an
  app, it jumps to the app used *before* the current foreground app,
  so repeated taps toggle between your last two apps.
- **Pinned shortcut.** The setup screen can pin the same trampoline
  shortcut to the home screen (ShortcutManager), and a dynamic
  shortcut + long-press app shortcut point at it too.

## How it works

`UsageStatsManager` events (ACTIVITY_RESUMED / MOVE_TO_FOREGROUND over
the last 48 hours, with a `queryUsageStats` fallback) build the ordered
distinct-package recency list. The target is the first entry that is
not excluded and still has a launch intent
(`PackageManager.getLaunchIntentForPackage`); if a candidate has no
launch intent, the walk continues to the next one. If nothing eligible
is found, the trampoline finishes silently (opening Recents
programmatically is not possible without an accessibility service,
which this app deliberately does not use).

## Permission

One permission: **Usage Access** (`PACKAGE_USAGE_STATS`), used to read
the recency list. Without it, the trampoline opens a minimal setup
screen with a button to `Settings.ACTION_USAGE_ACCESS_SETTINGS`.
Usage data is read on-device only. No network, no ads, no tracking,
no analytics: the app has no `INTERNET` permission.

## Build

Framework-only Android (no AndroidX, no Gradle), built with the house
raw toolchain lane:

```sh
app/build.sh   # aapt2 + javac + d8 + zipalign + apksigner
```

Toolchain: Android SDK build-tools 35.0.0 / platform android-35,
Temurin JDK 21. Signed with the family signing cert (the keystore is
not part of this repo; `build.sh` reads it from its house location via
`FAMILY_KS` / `FAMILY_KS_PASS_FILE` overrides).

## Test

See `docs/BUILD_NOTES.md` for the per-flow verdicts. Short version for
v0.1.0, on the Surface Duo: launcher flow PASS, QS tile toggle PASS
both ways, setup flow PASS.
