# Last App — build notes

## v0.2.1 (versionCode 3) — 2026-12-07

New split engine, replacing the dead v0.2.0 recipe:

- **Diagnosis recap (Fold8, 2026-12-07):** every v0.2.0 split launch
  on the Fold went out through the adjacent fallback, never the
  right-dock path — the reflective
  `ActivityOptions.setLaunchWindowingMode` is unavailable on
  One UI 9, and `FLAG_ACTIVITY_LAUNCH_ADJACENT` is a no-op when no
  split session is already active. Both surfaces (shortcut and QS
  tile) opened the target full-screen, confirmed by Jonathan's live
  tap-test and by `dumpsys activity recents` intent-flag forensics
  (4 recorded launches, all adjacent-flagged, all fullscreen).
- **Design (`LastAppAccessibilityService`):** the split surfaces no
  longer launch anything themselves. `SplitTrampolineActivity` and
  `LastAppSplitTileService` pick the target (existing
  `pickSplitTarget` / `pickTarget` logic), store a pending split
  request (SharedPreferences + static kick), and the accessibility
  service runs the flow: stage the primary app if fired from home
  (polls window-state events up to 2 s), fire
  `performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)` to
  create a REAL split session docking the current app, settle
  800 ms, then launch the target with the adjacent flags into the
  other pane, and clear the request. This is the Split Sides
  mechanism. Every stage logs under tag `LastApp`; any failure logs
  its stage and aborts with the user left in the current app —
  there is deliberately NO silent full-screen fallback. The
  right-dock options-bundle path is gone from both surfaces.
  `LastApp.launchInRightSplit` (the v0.2.0 recipe) is retired,
  called by no surface. v0.1 surfaces are behavior-identical.
- **Grant model:** the service is a Settings grant, not a manifest
  permission (the only manifest permission is still
  PACKAGE_USAGE_STATS; no network). Its config sets
  `canRetrieveWindowContent=false` and `canPerformGestures=false`;
  it reads window-state event metadata only (foreground tracking,
  mirroring Split Sides). `SetupActivity` gained an "Enable
  accessibility for split" button opening
  `ACTION_ACCESSIBILITY_SETTINGS`; split surfaces route there when
  the grant is missing.
- APK: `app/Last-App-0.2.1.apk` — 25,230 bytes —
  SHA-256 `f16f656389a4f9cc282903601358171d80cb7fc302b7397c88e825a19477ee77`
- Build: same raw toolchain lane; badging confirms versionCode 3 /
  versionName 0.2.1, dex guards passed (all classes present, zero
  AndroidX references), family signing cert.

### Duo test — RUN (2026-12-07, PC adb lane, Duo serial 900008402667)

Setup: Duo debug mode armed before any adb wake (`duo_debug=on`,
read back: `duo_debug=on set_at=1796678623975
expires_at=1796721823975 suppressions=0`), disarmed at the end
(`duo_debug=off`, read back: `duo_debug=off set_at=0 expires_at=0
suppressions=0`). Jonathan approved the PC PowerShell lane for this
test in plain words (2026-12-07 4:22 PM EST). APK SHA-256 verified
on the PC as
`F16F656389A4F9CC282903601358171D80CB7FC302B7397C88E825A19477EE77`,
`adb install -r` returned Success, `dumpsys package` read back
versionCode=3, versionName=0.2.1. `appops get --uid` read back
`GET_USAGE_STATS: allow`. The accessibility service was enabled via
adb settings (appended to `enabled_accessibility_services`,
existing entries preserved) and `dumpsys accessibility` listed
`{com.jonathancruzate.lastapp/com.jonathancruzate.lastapp.LastAppAccessibilityService}`
under Enabled services, with `BIND_ACCESSIBILITY_SERVICE: allow`
in the appop read-back.

- **Split shortcut flow: FAIL (toggle stage).** Sequence Chrome,
  then Calculator (Calculator current), then fired the exact intent
  `am start -a android.intent.action.MAIN -n
  com.jonathancruzate.lastapp/.SplitTrampolineActivity --es flow
  right_split`. Logcat:
  `split-shortcut: split request stored, target=com.android.chrome, primary=(foreground)` (16:27:11.921),
  then `split-shortcut: toggle-split fired for dock=com.google.android.calculator, returned false` (16:27:12.173),
  then `split-shortcut: split flow FAILED at stage toggle: GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN returned false`.
  Dumpsys: Calculator still `mode=fullscreen`,
  topResumedActivity = Calculator; the only SplitRoot (#667) is the
  stale empty one from the v0.2 session (visible=false, side/main
  sz=0). No split session was created.
- **Split QS tile flow: FAIL (same toggle stage).** Tile already
  present in `sysui_qs_tiles` (read back lists
  `custom(com.jonathancruzate.lastapp/.LastAppSplitTileService)`
  first). Sequence Calculator, then Chrome (Chrome current), tile
  fired via `cmd statusbar click-tile`. Logcat:
  `split-tile: split request stored, target=com.google.android.calculator, primary=(foreground)` (16:27:25.871),
  then `split-tile: toggle-split fired for dock=com.android.chrome, returned false` (16:27:26.373),
  then `split-tile: split flow FAILED at stage toggle`.
  Dumpsys: Chrome `mode=fullscreen`, topResumedActivity = Chrome.
- **v0.1 regression flow: PASS.** Clean sequence Chrome, then
  Calculator, then Home, then fired
  `am start -n com.jonathancruzate.lastapp/.TrampolineActivity`.
  Logcat: `trampoline -> com.google.android.calculator`
  (16:27:41.848). Dumpsys: topResumedActivity =
  com.google.android.calculator/com.android.calculator2.Calculator.

**Verdict: the pending-request plumbing works end to end on the
Duo** (correct target and dock picked on both surfaces, service
bound and running, tile click driven), **but the split-session
creator does not**: `GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN` returns
false on this DUO-DE Android 16 ROM. That is consistent with how
this ROM handles split — its SplitRoot places the secondary stage
on the second physical panel (v0.2 evidence: side-stage bounds
Rect(2784, 0 - 4176, 1800), outside the primary display's max
bounds), driven by the Duo-specific window policy; the working
split recipes on this build are the launcher/Recents "Split"
entries and the adjacent-flag launch, not the AOSP global toggle
action. Per the two-failure rule the test stopped here: the same
approach failed on both surfaces.

**Consequences:** no Fold8 install, no v0.2.1 release (the Duo is
the ship gate). The Fold question stays open: the toggle action IS
the Split Sides mechanism that works on One UI, so the flow may
well work on the Fold — but it is unproven for Last App, and the
Duo cannot prove it. Design options for the next call: (a) hybrid —
when the toggle returns false, fall back to the adjacent-only
launch (Duo-proven in v0.2, Fold-dead per the diagnosis, so it
only helps Duo-class ROMs); (b) ship the toggle flow to the Fold
on Jonathan's live test as the proof, accepting the Duo gate
exception; (c) drop the split surfaces and keep v0.1 behavior.

### GitHub

Source pushed to `jonathancruzate/last-app` main with the failure
documented (this section); no v0.2.1 release was published.

## v0.2.0 (versionCode 2) — 2026-12-07

New surfaces, per Jonathan's pick of BOTH forms:

- **"Last App in Right Split" shortcut** (`SplitTrampolineActivity`,
  static + dynamic + pinnable shortcut, short label "Right Split",
  intent extra `flow=right_split`). Target via
  `LastApp.pickSplitTarget`: raw recency head is an excluded package
  (launcher/System UI) → fired from home → most recent real app;
  head is a real app → that app is current → app before it.
- **QS tile "Last App Right Split"** (`LastAppSplitTileService`):
  target = app before the current foreground app (v0.1 tile picking).
- **Mechanism** (`LastApp.launchInRightSplit` /
  `secondaryPaneOptions`), copied from Split Sides v0.3's
  `SwipeAccessibilityService` right-dock recipe: (1) right-dock —
  guarded-reflection `ActivityOptions.setLaunchWindowingMode(4)`
  (split-screen secondary) + `setLaunchBounds` right half of the
  real display, `startActivity(intent, bundle)`; the tile carries
  the same bundle through `PendingIntent.getActivity(..., options)`
  + `startActivityAndCollapse` (API 34+). (2) adjacent-fallback —
  `FLAG_ACTIVITY_LAUNCH_ADJACENT | FLAG_ACTIVITY_MULTIPLE_TASK |
  0x00100000` (LAUNCH_ADJACENT_TO_RECENT). (3) plain-fallback — a
  normal full-screen launch. Split Sides' second fallback
  (GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN) is NOT available: Last App has
  no accessibility service and v0.2 deliberately adds none. Every
  launch logs its mechanism (`split-shortcut -> <pkg> [right-dock]`
  / `[adjacent-fallback]` / `[plain-fallback]`, same for
  `split-tile`). Missing Usage Access routes both new surfaces to
  SetupActivity, which also gained a "Add Right Split shortcut" pin
  button and publishes both dynamic shortcuts. v0.1 shortcut and
  tile are untouched in behavior. No new permissions (badging shows
  only PACKAGE_USAGE_STATS), no network.
- APK: `app/Last-App-0.2.0.apk` — 21,048 bytes —
  SHA-256 `c2e5b6e39412e8ec1260ab61c6eef8743b4a9cd1d238496f0e12c162d5f3cb58`
- Build: same raw toolchain lane as v0.1.0; javac clean, dex guards
  passed (11 app classes, no AndroidX), family signing cert.

### Duo test — RUN (overnight sweep, 2026-12-07)

Setup: Duo debug mode armed via the Duo Companion relay before any
adb wake (`duo_debug=on`, read back: `duo_debug=on set_at=1796630461143
expires_at=1796673661143 suppressions=0`), disarmed at the end
(`duo_debug=off`, read back: `duo_debug=off set_at=0 expires_at=0
suppressions=0`). Install over the PC adb lane (serial 900008402667):
APK SHA-256 verified on the PC as
`C2E5B6E39412E8EC1260AB61C6EEF8743B4A9CD1D238496F0E12C162D5F3CB58`,
`adb install -r` returned Success, and `dumpsys package` read back
versionCode=2, versionName=0.2.0, with LastAppSplitTileService
registered for QS_TILE. Usage Access granted for the test
(`appops get --uid` read back `GET_USAGE_STATS: allow`).

- **Split shortcut flow: PASS.** Sequence Chrome, then Calculator
  (Calculator current, Chrome last), then fired the exact intent
  `am start -a android.intent.action.MAIN -n
  com.jonathancruzate.lastapp/.SplitTrampolineActivity --es flow
  right_split`. Logcat: `split-shortcut -> com.android.chrome
  [adjacent-fallback]` (03:03:48.384; the right-dock reflection
  logged `setLaunchWindowingMode reflection unavailable` /
  NoSuchMethodException on this Duo ROM, so the adjacent fallback
  carried it). Dumpsys evidence: Task SplitRoot #659 sz=2, side task
  mode=multi-window with mBounds=Rect(2784, 0 - 4176, 1800), Chrome
  task #666 mode=multi-window with
  topResumedActivity=com.android.chrome/com.google.android.apps.chrome.Main,
  and the Calculator task visible=true beside it.
- **Split QS tile flow: FAIL (pane criterion, tried twice).** Tile
  added to QS (`cmd statusbar add-tile`; `sysui_qs_tiles` read back
  lists `custom(com.jonathancruzate.lastapp/.LastAppSplitTileService)`
  first). Sequence Calculator, then Chrome (Chrome current), QS
  expanded, tile fired via `cmd statusbar click-tile` (the QS tile
  nodes are not exposed in uiautomator dumps on this Duo ROM, so a
  screenshot/OCR tap could not be located; click-tile invokes the
  same TileService onClick). Both attempts logged the correct
  target: `split-tile -> com.google.android.calculator
  [adjacent-fallback]` (03:06:52.944 and 03:08:47.406, from
  LastAppSplitTileService.onClick). But dumpsys after both attempts
  showed Calculator as topResumedActivity in mode=fullscreen
  (Task #657, bounds Rect(0, 0 - 2784, 1800)), Chrome visible=false,
  and the new SplitRoot (#667) visible=false with empty side/main
  tasks (sz=0): no visible split/secondary pane beside Chrome, so
  the step 7 pane evidence required for PASS was not met on the Duo.
- **v0.1 regression flow: PASS.** Clean sequence Chrome, then
  Calculator, then Home, then fired
  `am start -n com.jonathancruzate.lastapp/.TrampolineActivity`.
  Logcat: `trampoline -> com.google.android.calculator`
  (03:09:48.375). Dumpsys: topResumedActivity =
  com.google.android.calculator/com.android.calculator2.Calculator,
  the most recent real app.

### Fold8 install — PASS (install + read-backs only, 2026-12-07)

Installed over the VM adb lane using the fresh HA per-device report
(`sensor.da_phone_6e38847f_report`, seconds old at read time:
wireless debugging on, own endpoint port 36655, Tailscale up at
100.113.95.14 — port unchanged from the 2:23 AM report). One
forwarder hiccup (fresh port 14358 refused; the already-connected
14357 session was used). `adb install -r` → Success (incremental,
1721 ms). Read-backs: `dumpsys package` = versionCode=2,
versionName=0.2.0, minSdk=29, targetSdk=35; `appops get --uid` =
`GET_USAGE_STATS: allow` before and after the (idempotent) grant —
no setup screen needed on first use. No UI was driven and the split
shortcut was NOT fired on the Fold: Jonathan was awake and chatting
on it (~2:43 AM). The Fold live tap-test is his, and it is the
decisive proof for true side-by-side on the Fold's single foldable
screen.

### GitHub

Source push of the changed/new text files to `jonathancruzate/last-app`
main via the connector snapshot flow (sync record base
`e8435ec9…`); commit SHA + read-back recorded in the run report.
Release v0.2.0 is published by the parent agent from the browser
(the connector cannot upload release assets): asset
`Last-App-0.2.0.apk`, SHA-256 above.

## v0.1.0 (versionCode 1) — 2026-12-07

- Built on the VM with the house raw toolchain lane (aapt2 + javac + d8 +
  zipalign + apksigner, build-tools 35.0.0, platform android-35, Temurin
  JDK 21), signed with the family cert (Muse Phone Bridge keystore),
  mirroring Multitasking View / Paper Texture. Framework-only, no AndroidX.
- APK: `app/Last-App-0.1.0.apk` — 16,952 bytes —
  SHA-256 `d6239022df20030dc59d0288bc02919ab38dd948baf1b22b1e4525063a115ba0`
- minSdk 29, targetSdk 35. Package `com.jonathancruzate.lastapp`.

### Duo test (Surface Duo, serial 900008402667, via PC adb lane) — 2026-12-07

Setup: Duo debug mode armed via the Duo Companion relay before the first
adb wake (`duo_debug=on`, read back), disarmed after (`duo_debug=off`,
read back). Usage Access granted on the Duo for the test via
`appops set --uid com.jonathancruzate.lastapp GET_USAGE_STATS allow`
(read back: allow).

Install read-back: `dumpsys package` shows versionCode=1,
versionName=0.1.0, TrampolineActivity registered as LAUNCHER,
LastAppTileService registered for QS_TILE.

Test sequence: opened Chrome, then Calculator, then Home.

- **Launcher / trampoline flow: PASS.** Fired
  `am start -n com.jonathancruzate.lastapp/.TrampolineActivity`.
  App log: `trampoline -> com.google.android.calculator`.
  `dumpsys activity` topResumedActivity =
  `com.google.android.calculator/com.android.calculator2.Calculator`
  (the most recent real app; launcher and Last App itself skipped).
- **QS tile flow: PASS (toggle both ways).** Tile added to QS
  (`sysui_qs_tiles` read-back lists
  `custom(com.jonathancruzate.lastapp/.LastAppTileService)` first).
  With Calculator in the foreground, tapping the tile logged
  `tile -> com.android.chrome` and topResumedActivity became Chrome
  (current app skipped). Tapping it again from Chrome logged
  `tile -> com.google.android.calculator` and Calculator resumed.
- **Setup flow: PASS.** With the appop set to ignore, firing the
  trampoline opened SetupActivity (topResumedActivity =
  `com.jonathancruzate.lastapp/.SetupActivity`). Grant restored after.

### Fold8 — install BLOCKED on the adb endpoint (2026-12-07)

Install attempted via the VM adb lane and failed before any install:
`adb-ensure.sh` reports the Fold8's Device Assistance endpoint
(100.113.95.14:35631) dead — "ENDPOINT DEAD — nothing answered".
Likely wireless debugging is off, or its port rotated and the DA
report has not caught up. The PC adb lane does not currently see the
Fold8 either. Unblock: on the Fold8, Settings → Developer options →
Wireless debugging ON (send the shown IP:port if it changed), then
`adb install -r Last-App-0.1.0.apk` + dumpsys read-back takes a
minute. The live tap-test on the Fold stays Jonathan's regardless —
he was actively chatting from the phone during this build (~1:46 AM).

### GitHub — repo creation BLOCKED on the browser lane (2026-12-07)

The GitHub connector's `create_repository` returned 403 "Resource not
accessible by integration" (the known GitHub App platform limit), and
the local `gh` token is invalid, so the repo, topics, and the v0.1.0
release (which also needs an APK asset upload the connector does not
offer) must be created from the signed-in browser: create empty
public repo `jonathancruzate/last-app`, then push this source tree
with the connector's `push_files`, set topics (android, android-app,
quick-settings-tile, usage-stats, shortcut, one-ui), and create
release v0.1.0 with `app/Last-App-0.1.0.apk` attached (SHA-256 above
must match).
