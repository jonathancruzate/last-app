# Last App

A 1-tap shortcut that opens the last app you were using. No Recents
screen in between.

Package: `com.jonathancruzate.lastapp` · version 0.2.2 (versionCode 4) ·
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
  v0.2, engine replaced in v0.2.1).** Same target picking, but the
  target is opened in the RIGHT split pane instead of full screen:
  fired from home the target is the most recent real app; fired from
  inside an app it is the app before the current one. Ships as a
  static + dynamic + pinnable shortcut (short label "Right Split").
- **Quick Settings tile "Last App Right Split"
  (LastAppSplitTileService, v0.2, engine replaced in v0.2.1).** The
  tile form of the same flow: tapped from inside an app, the
  previous app opens in the right split pane while the current app
  stays on the left.

## Right Split mechanism (v0.2.1)

The v0.2.0 launch-options recipe (reflective
`ActivityOptions.setLaunchWindowingMode` right-dock, then adjacent
flags) is dead on One UI 9: the reflection is unavailable there and
the adjacent flags are a no-op when no split session is already
active, so every split launch landed full-screen (Fold8 diagnosis,
2026-12-07). v0.2.1 replaces it with the Split Sides mechanism,
built on a small accessibility service
(`LastAppAccessibilityService`):

1. The shortcut or tile picks the target and stores a **pending
   split request**; it launches nothing itself.
2. The service creates a **real split session first**: it fires
   `GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN`, which docks the current
   foreground app (fired from home, it first stages the second most
   recent app and docks that).
3. After a short settle, it launches the target with the
   adjacent-launch flags, which the window manager honors once a
   split session exists, so the target lands in the other pane.

Every stage is logged (tag `LastApp`). Any failure logs its stage
and aborts with the user left in the current app: there is
deliberately **no silent full-screen fallback** (the one v0.2.2
exception is the optional Shizuku split retry below, which is
still a split attempt, never a full-screen launch, and is logged
with its lane). Samsung App Pairs
cannot do this: Last App's activities are windowless trampolines,
so there is nothing for the pair creator to dock — hence this
shortcut.

## How it works

`UsageStatsManager` events (ACTIVITY_RESUMED / MOVE_TO_FOREGROUND over
the last 48 hours, with a `queryUsageStats` fallback) build the ordered
distinct-package recency list. The target is the first entry that is
not excluded and still has a launch intent
(`PackageManager.getLaunchIntentForPackage`); if a candidate has no
launch intent, the walk continues to the next one. If nothing eligible
is found, the trampoline finishes silently (opening Recents
programmatically is not attempted: the v0.1 surfaces stay silent
rather than guessing).

## Optional Shizuku boost (v0.2.2)

Shizuku is an optional boost tier (suite pattern: Device
Assistance v1.57.0), never a dependency. The app works fully
without it: absent Shizuku shows one quiet "Boost: off" line in
Setup, with no prompt, dialog, or notification, and zero behavior
change. When Shizuku is installed and running, Setup shows the
boost state and, until access is granted, a one-tap button that
only REQUESTS access; the grant itself is Jonathan's tap inside
Shizuku. The app never grants itself access.

Honest capability call for this app: recent-app launch gains
nothing from shell privilege (Usage Access plus a normal launch
intent already works), so that flow is untouched. The one boosted
verb is a split-launch fallback: when the accessibility split
toggle returns false and the boost is on, a narrow UserService
verb (launch one named package into the split secondary pane, no
shell or intent passthrough) retries from shell identity, logged
as `lane=shizuku`. That retry is unproven until a device dumpsys
shows a real split session; it does not change the Duo-first ship
gate below.

## Permissions and grants

Manifest permissions: **Usage Access** (`PACKAGE_USAGE_STATS`),
used to read the recency list, plus the Shizuku API permission
(`moe.shizuku.manager.permission.API_V23`, v0.2.2), which only
lets Shizuku hand the app its binder after Jonathan grants access
inside Shizuku. Without Usage Access, the trampoline opens a
minimal setup screen with a button to
`Settings.ACTION_USAGE_ACCESS_SETTINGS`.

The Right Split surfaces additionally need the **accessibility
grant** for `LastAppAccessibilityService` (Settings → Accessibility
→ Installed apps → Last App → on). It is a Settings grant, not a
manifest permission. The service's config sets
`canRetrieveWindowContent=false` and `canPerformGestures=false`:
it reads no window content, ever, and performs no gestures — it
tracks which package is in the foreground from window-state event
metadata and fires the one global split action. Without the grant,
the split surfaces open the setup screen, whose "Enable
accessibility for split" button jumps straight to the
Accessibility settings page.

All data is read on-device only. No network, no ads, no tracking,
no analytics: the app has no `INTERNET` permission. The vendored
Shizuku client is the official dev.rikka.shizuku 13.1.5 set
(api/provider/aidl/shared AAR+POM vendored locally in
`app/libs-src/`, extracted jars in `app/libs/`, both gitignored
binary build inputs like the keystore, plus the compile-time
androidx.annotation dependency; coordinates and SHA-256 hashes
are in `docs/BUILD_NOTES.md` for re-fetching from Maven Central).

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

See `docs/BUILD_NOTES.md` for the per-flow verdicts. Short version:
v0.1.0 on the Surface Duo: launcher flow PASS, QS tile toggle PASS
both ways, setup flow PASS. v0.2.0: Duo split shortcut PASS,
split tile FAIL; installed on the Fold8, where Jonathan's live
tap-test showed both split surfaces opening the target full-screen
(the diagnosis that drove v0.2.1). v0.2.1 on the Duo: the
pending-request plumbing PASSes end to end on both split surfaces
and the v0.1 regression PASSes, but the split-session trigger
(`GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN`) returns false on the Duo's
DUO-DE Android 16 ROM, so no split session forms there, FAIL at
the toggle stage, and per the Duo-first ship gate v0.2.1 was NOT
installed on the Fold and NOT released. Whether the flow works on
the Fold (where the same global action is the Split Sides
mechanism that One UI honors) is unproven; see the v0.2.1 build
notes for the evidence and the open design options. v0.2.2 adds
the optional Shizuku split fallback on top of that same unproven
base and inherits the gate: Duo regression first, no Fold install
and no release while the split flow itself is unproven. The Duo
has no Shizuku, so the Duo run proves the no-boost path only; the
boosted retry and the grant flow can only be verified on a device
with Shizuku running, which the gate currently keeps out of
reach. See the v0.2.2 build notes.
