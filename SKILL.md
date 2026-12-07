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
  recent app; in-app fire = app before current), launched into the
  right split pane by `LastApp.launchInRightSplit`.
- `LastAppSplitTileService` — (v0.2) QS tile "Last App Right Split";
  same split launch, options bundle carried through the collapsing
  PendingIntent (API 34+).
- `LastApp` — UsageStats recency list + target picking, plus the
  Split Sides right-dock recipe (`secondaryPaneOptions`: reflection
  `setLaunchWindowingMode(4)` + right-half bounds; fallbacks:
  adjacent flags, then plain launch). Never crash; no eligible
  target = finish silently. NO accessibility service, ever.
- One permission: Usage Access. No network permission at all.

## Build

```sh
cd ~/workspace/last-app/app && ./build.sh
```

Raw toolchain (aapt2 + javac + d8 + apksigner, build-tools 35.0.0,
android-35, JDK 21), family signing cert via `FAMILY_KS` /
`FAMILY_KS_PASS_FILE`. Bump VERSION_CODE / VERSION_NAME in `build.sh`
per release. The build guards fail loudly if any app class is missing
from the dex or any AndroidX reference sneaks in.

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
7. Split surfaces (v0.2): open Chrome, then Calculator (Calculator =
   current, Chrome = last). Fire the split shortcut with its exact
   intent: `am start -a android.intent.action.MAIN -n
   com.jonathancruzate.lastapp/.SplitTrampolineActivity --es flow
   right_split`. PASS = logcat `split-shortcut ->
   com.android.chrome [<mechanism>]` and dumpsys activity/window
   showing Chrome in a split/secondary pane beside Calculator. Add
   `LastAppSplitTileService` to `sysui_qs_tiles` next to the v0.1
   tile, open Calculator then Chrome, expand QS, tap the split tile:
   PASS = `split-tile -> com.google.android.calculator
   [<mechanism>]` with the same pane evidence. Note the Duo's two
   physical panels make its split semantics differ from the Fold's;
   the Fold tap-test (Jonathan's) is decisive for true side-by-side.
8. Regression: re-run step 4's trampoline fire once; it must still
   land on the most recent app.
9. Disarm debug mode (`duo debug off`, read back) and record PASS/FAIL
   per flow in `docs/BUILD_NOTES.md`.

## Ship

- Only after the Duo passes: install on the Fold8 (VM adb lane:
  `~/workspace/bin/tailnet-forward.py` + adb, port from the Device
  Assistance report / `adb-keepalive.state.json`; PC adb is fallback)
  and verify by dumpsys read-back. Do not drive the Fold while
  Jonathan is actively using it; leave the live tap-test to him.
- Push source to `jonathancruzate/last-app`, tag the release
  (vX.Y.Z) with the APK attached, and verify the release APK's
  SHA-256 matches the local build.
