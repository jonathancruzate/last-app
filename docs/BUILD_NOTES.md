# Last App — build notes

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

### Duo test — NOT RUN (blocked at the PC gadget lane, 2026-12-07)

The Duo-first test could not be executed in this run. Duo debug mode
was armed via the Duo Companion relay before any adb work
(`duo_debug=on`, read back) and disarmed after (`duo_debug=off`,
read back; suppressions 0). The PC-side test script (install +
Chrome→Calculator sequence + split-shortcut fire + tile setup) was
delivered to the PC gadget for execution, but that `system.run`
invocation's result failed both prompt-injection and execution-risk
checks, returned in ~159 ms with only an echo of the command, and
the script never ran — verified by read-back: no `stage1.log`
exists at `C:\Users\jonat\lastapp\` on the PC. Per the security
policy attached to that result, PC-side code execution through that
lane was not retried in this run. Still owed on the Duo, per the
SKILL.md loop: install read-back, split-shortcut fire (Chrome target
from Calculator), split-tile tap, v0.1 trampoline regression,
setup-routing check for the split surfaces.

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
