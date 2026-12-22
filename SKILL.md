---
name: local-last-app
description: Build, test, and ship Last App (com.jonathancruzate.lastapp), the 1-tap shortcut that opens the most recent app: raw-toolchain build, Duo-first device test loop, Fold8 install, GitHub release.
---

# Last App — companion skill

Project: `~/workspace/last-app/` · Repo: `jonathancruzate/last-app` ·
Package: `com.jonathancruzate.lastapp`

## What the app is

- `TrampolineActivity` — transparent launcher/shortcut target; jumps to
  the most recent real app (skips own package, HOME handlers,
  System UI, `android`). Without Usage Access it opens `SetupActivity`.
- `LastAppTileService` — QS tile; skips the current foreground app and
  jumps to the one before it (toggle between the last two apps).
- `SplitTrampolineActivity` — (v0.2) "Last App in Right Split"
  shortcut; target via `LastApp.pickSplitTarget` (home fire = most
  recent app; in-app fire = app before current). Since v0.2.1 it
  launches nothing: it stores a pending split request for the
  accessibility service (from home it also resolves a primary via
  `LastApp.pickSecondTarget`).
- `LastAppSplitTileService` — (v0.2) QS tile "Last App Right Split";
  since v0.2.1 it stores the same pending request (primary = the
  current foreground app) and collapses the shade via the
  trampoline's `EXTRA_COLLAPSE_ONLY` intent.
- `LastAppAccessibilityService` — (v0.2.1) the split engine. Flow:
  stage the primary if fired from home (poll window-state events,
  2 s timeout) → `performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)`
  → 800 ms settle → adjacent-flags launch of the target → clear
  the request. Every stage logs under tag `LastApp`; any failure
  logs its stage and aborts, user left in the current app. NO
  full-screen fallback. Config: `canRetrieveWindowContent=false`,
  `canPerformGestures=false`; foreground tracking is window-state
  event metadata only. The v0.2.0 recipe (`LastApp.launchInRightSplit`:
  reflection `setLaunchWindowingMode(4)` + bounds, adjacent, plain)
  is retired, called by no surface — dead on One UI 9 (reflection
  unavailable, adjacent flags a no-op with no active split
  session).
- `LastApp` — UsageStats recency list + target picking. Never
  crash; no eligible target = finish silently.
- Manifest permissions: Usage Access plus, since v0.2.2, the
  Shizuku API permission (optional boost, below). The split
  surfaces also need the accessibility Settings grant
  (SetupActivity's "Enable accessibility for split" button). No
  network permission at all.
- `ShizukuBoost` + `BoostUserService` (v0.2.2, suite pattern from
  Device Assistance v1.57.0): optional boost tier, never a
  dependency. Detection (installed/running/granted), quiet Setup
  status line, one-tap grant REQUEST button shown only when
  Shizuku is installed and running and ungranted; the app never
  grants itself, never nags, and absent Shizuku changes nothing.
  Capability call: recent-app launch gains nothing from shell
  privilege and is untouched. The one boosted verb is a
  split-launch fallback: in `LastAppAccessibilityService`
  toggleStage, when `GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN` returns
  false and the boost is on (and target is not the dock), a
  narrow UserService verb launches the target package into the
  secondary pane from shell identity (package name re-validated
  in-process, launcher intent only, no shell/argv/intent
  passthrough), logged `lane=shizuku`. Boost off keeps the v0.2.1
  failure byte-identical in behavior. The boosted retry is
  UNPROVEN until a device dumpsys shows a real split; do not
  describe it as working, and it does not lift the Duo-first
  gate: no Fold install, no release while split is unproven. The
  Duo has no Shizuku, so Duo tests prove the no-boost path only;
  grant verification needs a Shizuku device the gate allows.

## Build

```sh
cd ~/workspace/last-app/app && ./build.sh
```

Raw toolchain (aapt2 + javac + d8 + apksigner, build-tools 35.0.0,
android-35, JDK 21), family signing cert via `FAMILY_KS` /
`FAMILY_KS_PASS_FILE`. Bump VERSION_CODE / VERSION_NAME in `build.sh`
per release. Vendored official dev.rikka.shizuku 13.1.5 AAR+POM
locally in `app/libs-src/`, extracted jars in `app/libs/` (both
gitignored binary build inputs; hashes and Maven Central
coordinates in BUILD_NOTES, build.sh extracts on demand), plus
the compile-time androidx.annotation jar. The build guards fail loudly
if any app class or the Shizuku/ShizukuProvider classes are missing
from the dex, or any AndroidX class beyond annotation sneaks in.

## Test (Duo first, always)

Per the `local-android-selftest` skill: the Surface Duo
(serial 900008402667, USB-docked at the PC) is the project phone.

1. Arm Duo debug mode BEFORE any adb wake:
   `~/workspace/custom-connectors/custom.duo-companion/bin/duo debug on`
   and read back with `duo debug get`.
2. Install over the PC adb lane (PC gadget `system.run`,
   `C:\Users\jonat\muse\platform-tools\adb.exe -s 900008402667`),
   verify with `dumpsys package com.jonathancruzate.lastapp`
   (versionCode / versionName read-back).
3. Grant Usage Access for the test:
   `adb shell appops set --uid com.jonathancruzate.lastapp GET_USAGE_STATS allow`
4. Open two real apps in sequence (e.g. Chrome, then Calculator), go
   Home, fire the trampoline:
   `adb shell am start -n com.jonathancruzate.lastapp/.TrampolineActivity`
   PASS = `dumpsys activity activities | findstr topResumedActivity`
   shows the second app, and logcat (`-s LastApp:I`) shows
   `trampoline -> <pkg>`.
5. QS tile: confirm the tile is in `settings get secure sysui_qs_tiles`
   (add with `cmd statusbar tile-service-add` if needed), open QS,
   tap the tile (screenshot + OCR on the PC to locate it), PASS =
   logcat `tile -> <previous pkg>` and topResumedActivity switches;
   tap again to prove the toggle back.
6. Setup flow: set the appop to `ignore`, fire the trampoline, PASS =
   SetupActivity is the top resumed activity. Restore `allow`.
7. Split surfaces (v0.2.1): first enable the accessibility service
   via adb settings (append
   `com.jonathancruzate.lastapp/com.jonathancruzate.lastapp.LastAppAccessibilityService`
   to `enabled_accessibility_services`, set `accessibility_enabled 1`,
   verify in `dumpsys accessibility` Enabled services). Open Chrome,
   then Calculator (Calculator = current, Chrome = last). Fire the
   split shortcut with its exact intent: `am start -a
   android.intent.action.MAIN -n
   com.jonathancruzate.lastapp/.SplitTrampolineActivity --es flow
   right_split`. PASS = logcat sequence `split request stored` →
   `toggle-split fired ... returned true` →
   `split-shortcut -> com.android.chrome [adjacent-after-toggle]`
   and dumpsys showing a SplitRoot with both stages populated,
   Chrome in the secondary stage. QS tile: confirm
   `LastAppSplitTileService` is in `sysui_qs_tiles`, open Calculator
   then Chrome, fire with `cmd statusbar click-tile
   com.jonathancruzate.lastapp/.LastAppSplitTileService`: PASS =
   the same log sequence with the `split-tile` prefix and
   Calculator in the secondary stage.
   KNOWN LIMIT (2026-12-07): on the Duo's DUO-DE Android 16 ROM,
   `GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN` returns false (both
   surfaces, v0.2.1 Duo test) — that ROM's split is driven by its
   own two-panel window policy, not the AOSP global action. A Duo
   FAIL at the toggle stage is therefore ROM-specific evidence,
   not proof about the Fold (where the toggle is the Split Sides
   mechanism); surface it to Jonathan rather than treating either
   device as decisive for the other.
8. Regression: re-run step 4's trampoline fire once; it must still
   land on the most recent app.
9. Boost checks (v0.2.2): on the Duo (no Shizuku) open SetupActivity
   directly (`am start -n com.jonathancruzate.lastapp/.SetupActivity`,
   it is not exported, so use `run-as` or temporarily fire a surface
   that routes there; if neither works, screenshot the setup flow
   from step 6) and confirm the quiet "Boost: off (Shizuku not
   installed...)" line with NO request button and no prompt. The
   split flows must fail at the toggle stage exactly as v0.2.1,
   with `boost_on=false` in the failure log. Grant verification
   happens only on a device with Shizuku running that the ship
   gate allows installing on; never self-grant, never install
   Shizuku on the Duo to force it.
10. Disarm debug mode (`duo debug off`, read back), turn the Duo
    display off (keyevent 223, verified), and record PASS/FAIL
    per flow in `docs/BUILD_NOTES.md`. Serialize device work with
    `flock ~/workspace/.shizuku-suite-device.lock`.

## Ship

- Only after the Duo passes: install on the Fold8 (VM adb lane:
  `~/workspace/bin/tailnet-forward.py` + adb, port from the Device
  Assistance report / `adb-keepalive.state.json`; PC adb is fallback)
  and verify by dumpsys read-back. Do not drive the Fold while
  Jonathan is actively using it; leave the live tap-test to him.
- Push source to `jonathancruzate/last-app`, tag the release
  (vX.Y.Z) with the APK attached, and verify the release APK's
  SHA-256 matches the local build.
