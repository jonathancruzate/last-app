# Last App

A 1-tap shortcut that opens the last app you were using. No Recents
screen in between.

Package: `com.jonathancruzate.lastapp` · version 0.2.0 (versionCode 2) ·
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
- **"Last App in Right Split" shortcut (SplitTrampolineActivity,
  v0.2).** Same target picking, but the target is launched into the
  RIGHT split pane instead of full screen: fired from home the target
  is the most recent real app; fired from inside an app it is the app
  before the current one. Ships as a static + dynamic + pinnable
  shortcut (short label "Right Split").
- **Quick Settings tile "Last App Right Split"
  (LastAppSplitTileService, v0.2).** The tile form of the same flow:
  tapped from inside an app, the previous app opens in the right
  split pane while the current app stays on the left.

## Right Split mechanism

Copied from Split Sides v0.3 (`SwipeAccessibilityService` right-dock
recipe), minus the accessibility service, which this app deliberately
does not have:

1. **Right-dock:** `ActivityOptions.setLaunchWindowingMode(4)`
   (split-screen secondary, hidden API reached by guarded
   reflection) + `setLaunchBounds` to the right half of the real
   display, then `startActivity(intent, bundle)`. The QS tile carries
   the same options bundle through its collapsing `PendingIntent`
   launch (API 34+ form).
2. **Adjacent fallback:** `FLAG_ACTIVITY_LAUNCH_ADJACENT` |
   `FLAG_ACTIVITY_MULTIPLE_TASK` | `LAUNCH_ADJACENT_TO_RECENT`.
3. **Plain fallback:** a normal full-screen launch (v0.1 behavior).

Each launch logs the mechanism that actually fired
(`split-shortcut -> <pkg> [right-dock]`, etc.). Samsung App Pairs
cannot do this: Last App's activities are windowless trampolines, so
there is nothing for the pair creator to dock — hence this shortcut.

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
both ways, setup flow PASS. v0.2.0: built and installed on the Fold8
(version read-back verified); the Duo split-surface tests and the
Fold live tap-test are still owed — see the v0.2.0 build notes for
why and what remains.
