# Last App — build notes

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
