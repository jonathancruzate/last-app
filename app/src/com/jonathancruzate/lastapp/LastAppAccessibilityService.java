package com.jonathancruzate.lastapp;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The v0.2.1 split engine. Its ONLY job is the Right Split flow:
 *
 *   1. A split surface (SplitTrampolineActivity or
 *      LastAppSplitTileService) picks the target package and stores a
 *      pending split request (SharedPreferences + static holder).
 *   2. This service creates a REAL split session first: it fires the
 *      platform split trigger, performGlobalAction(
 *      GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN), which docks the current
 *      foreground app (the "primary") into split. This is the Split
 *      Sides mechanism (SwipeAccessibilityService, Left Split path).
 *   3. Once the session exists (a staged settle delay, the Split
 *      Sides pattern), it launches the pending target with the
 *      adjacent-launch flags, which the window manager honors once a
 *      split session is active, so the target lands in the
 *      secondary/right pane.
 *   4. The pending request is cleared. Every stage is logged under
 *      tag "LastApp". Any failure logs its stage and aborts, leaving
 *      the user in the current app: there is deliberately NO silent
 *      full-screen fallback.
 *
 * Why this exists: the v0.2.0 recipe (reflective
 * ActivityOptions.setLaunchWindowingMode right-dock, then
 * FLAG_ACTIVITY_LAUNCH_ADJACENT) is dead on One UI 9. The reflection
 * is unavailable there, and the adjacent flags are a no-op when no
 * split session is already active, so every v0.2.0 split launch
 * landed full-screen (Fold8 diagnosis, 2026-12-07).
 *
 * From-home variant: when the shortcut is fired from the launcher
 * there is no foreground app to dock, so the caller also supplies a
 * "primary" package (the second most recent app). The service first
 * stages it (plain launch, then polls window-state events until it
 * is foreground), then toggles split on it, then launches the target
 * adjacent. If there is no second app, the target itself is staged
 * and docked and the system split chooser is left open in the right
 * pane (still a real split session, logged as such).
 *
 * Foreground tracking mirrors Split Sides: typeWindowStateChanged
 * event metadata only. canRetrieveWindowContent is false in the
 * service config; no window content is ever read.
 */
public final class LastAppAccessibilityService extends AccessibilityService {

    private static final String PREFS_NAME = "split_pending";
    private static final String KEY_TARGET = "target";
    private static final String KEY_PRIMARY = "primary";
    private static final String KEY_SOURCE = "source";
    private static final String KEY_WHEN = "when_ms";

    /** A stored request older than this is stale and ignored. */
    private static final long REQUEST_TTL_MS = 15_000;
    /** Let the trampoline finish / the QS shade collapse first. */
    private static final long DELAY_SHORTCUT_MS = 250;
    private static final long DELAY_TILE_MS = 500;
    /** Time for the split session to form after the toggle fires. */
    private static final long SETTLE_MS = 800;
    /** Staging poll: wait for the primary app to reach foreground. */
    private static final long STAGE_POLL_MS = 100;
    private static final long STAGE_TIMEOUT_MS = 2_000;

    private static volatile LastAppAccessibilityService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Installed home launcher packages, resolved at connect. */
    private Set<String> homePackages = new HashSet<>();

    /** Most recent real foreground app package seen, or null. */
    private volatile String lastForegroundPackage;

    /** True while a flow is running, so a second request can't race. */
    private volatile boolean flowRunning;

    // ------------------------------------------------------------------
    // Pending-request plumbing (called by the split surfaces)
    // ------------------------------------------------------------------

    /**
     * Store a pending split request and kick the flow if the service
     * is live. target = package to land in the right pane. primary =
     * package to dock on the left, or null to dock the current
     * foreground app. source = "split-shortcut" / "split-tile" (log
     * label, also selects the initial delay).
     */
    public static void requestSplit(Context ctx, String target, String primary, String source) {
        try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_TARGET, target)
                    .putString(KEY_PRIMARY, primary)
                    .putString(KEY_SOURCE, source)
                    .putLong(KEY_WHEN, System.currentTimeMillis())
                    .commit();
        } catch (Throwable t) {
            Log.w(LastApp.TAG, source + ": split request store failed", t);
            return;
        }
        Log.i(LastApp.TAG, source + ": split request stored, target=" + target
                + ", primary=" + (primary != null ? primary : "(foreground)"));
        LastAppAccessibilityService live = instance;
        if (live != null) {
            live.beginFlow();
        } else {
            // Enabled in settings but not bound yet: onServiceConnected
            // picks up a fresh pending request.
            Log.i(LastApp.TAG, source + ": split service not bound yet, request parked");
        }
    }

    /** True when the service is live or enabled in Accessibility settings. */
    public static boolean isReady(Context ctx) {
        return instance != null || isEnabledInSettings(ctx);
    }

    /** True when the user has enabled this service in Accessibility settings. */
    public static boolean isEnabledInSettings(Context ctx) {
        try {
            if (Settings.Secure.getInt(ctx.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                return false;
            }
            String enabled = Settings.Secure.getString(ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (TextUtils.isEmpty(enabled)) {
                return false;
            }
            ComponentName me = new ComponentName(ctx, LastAppAccessibilityService.class);
            TextUtils.SimpleStringSplitter splitter = new TextUtils.SimpleStringSplitter(':');
            splitter.setString(enabled);
            while (splitter.hasNext()) {
                ComponentName cn = ComponentName.unflattenFromString(splitter.next());
                if (me.equals(cn)) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "accessibility enabled check failed", t);
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Service lifecycle + foreground tracking
    // ------------------------------------------------------------------

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        homePackages = resolveHomePackages();
        Log.i(LastApp.TAG, "split accessibility service connected");
        // A request stored just before the service bound still runs.
        beginFlow();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Foreground tracking only: which package's window came to
        // the front. Event metadata; no window content is read
        // (canRetrieveWindowContent=false).
        if (event == null
                || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) {
            return;
        }
        String pkg = pkgCs.toString();
        if (pkg.isEmpty()
                || pkg.equals(getPackageName())
                || pkg.equals("com.android.systemui")
                || homePackages.contains(pkg)) {
            return;
        }
        lastForegroundPackage = pkg;
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt; actions are fire-and-forget.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (instance == this) {
            instance = null;
        }
        Log.i(LastApp.TAG, "split accessibility service unbound");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // The flow
    // ------------------------------------------------------------------

    private void beginFlow() {
        if (flowRunning) {
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String target = prefs.getString(KEY_TARGET, null);
        long when = prefs.getLong(KEY_WHEN, 0);
        if (target == null) {
            return;
        }
        if (System.currentTimeMillis() - when > REQUEST_TTL_MS) {
            Log.i(LastApp.TAG, "split request stale, dropping target=" + target);
            clearPending();
            return;
        }
        final String fTarget = target;
        final String fPrimary = prefs.getString(KEY_PRIMARY, null);
        final String fSource = prefs.getString(KEY_SOURCE, "split");
        flowRunning = true;
        long delay = "split-tile".equals(fSource) ? DELAY_TILE_MS : DELAY_SHORTCUT_MS;
        handler.postDelayed(() -> dockStage(fTarget, fPrimary, fSource), delay);
    }

    /**
     * Stage 1: make sure the dock (primary) app is the foreground
     * app. primary == null means the current foreground app is the
     * dock, which the calling surfaces guarantee; nothing to stage.
     */
    private void dockStage(String target, String primary, String source) {
        if (primary == null) {
            toggleStage(target, null, lastForegroundPackage, source);
            return;
        }
        if (primary.equals(lastForegroundPackage)) {
            toggleStage(target, primary, primary, source);
            return;
        }
        // From-home: stage the primary app into the foreground first.
        Intent stage = LastApp.launchIntentFor(this, primary);
        if (stage == null) {
            fail(source, "stage-primary", "no launch intent for " + primary);
            return;
        }
        try {
            startActivity(stage);
            Log.i(LastApp.TAG, source + ": staging primary " + primary);
        } catch (Throwable t) {
            fail(source, "stage-primary", "launch threw for " + primary + ": " + t);
            return;
        }
        waitForForeground(target, primary, source, 0);
    }

    private void waitForForeground(final String target, final String primary,
                                   final String source, final long waitedMs) {
        if (primary.equals(lastForegroundPackage)) {
            toggleStage(target, primary, primary, source);
            return;
        }
        if (waitedMs >= STAGE_TIMEOUT_MS) {
            fail(source, "stage-primary",
                    primary + " did not reach foreground within " + STAGE_TIMEOUT_MS + " ms");
            return;
        }
        handler.postDelayed(
                () -> waitForForeground(target, primary, source, waitedMs + STAGE_POLL_MS),
                STAGE_POLL_MS);
    }

    /** Stage 2: fire the platform split trigger for the dock app. */
    private void toggleStage(final String target, final String primary,
                             final String dock, final String source) {
        if (target.equals(dock)) {
            fail(source, "pick", "target equals the docked app (" + target + ")");
            return;
        }
        boolean ok;
        try {
            ok = performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN);
        } catch (Throwable t) {
            fail(source, "toggle", "performGlobalAction threw: " + t);
            return;
        }
        Log.i(LastApp.TAG, source + ": toggle-split fired for dock="
                + (dock != null ? dock : "(unknown foreground)") + ", returned " + ok);
        if (!ok) {
            // v0.2.2 optional Shizuku boost: when the toggle fails
            // and the boost is on, try the shell-identity split
            // launch as a fallback. Boost off (or the single-app
            // chooser case, where target is the dock itself) keeps
            // the v0.2.1 failure exactly. The boosted attempt is
            // logged with its lane and proves nothing until a
            // device dumpsys shows a real split session.
            if (!target.equals(primary) && !target.equals(dock)
                    && ShizukuBoost.boostOn(this)) {
                boostedSplitStage(target, source);
                return;
            }
            fail(source, "toggle",
                    "GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN returned false"
                            + " (boost_on=" + ShizukuBoost.boostOn(this) + ")");
            return;
        }
        if (target.equals(primary)) {
            // Single-app from-home case: the target itself was staged
            // and is now docked; the system split chooser is open in
            // the other pane. A real split session, nothing more to do.
            Log.i(LastApp.TAG, source + ": split session open with " + target
                    + " docked, chooser in the other pane [flow complete]");
            finishFlow();
            return;
        }
        handler.postDelayed(() -> launchStage(target, source), SETTLE_MS);
    }

    /**
     * v0.2.2 boost fallback stage: the accessibility toggle
     * returned false, so ask the Shizuku UserService (shell
     * identity) to launch the target into the secondary pane.
     * Binding can block for seconds, so this runs off the main
     * thread and finishes the flow back on the handler.
     */
    private void boostedSplitStage(final String target, final String source) {
        Log.i(LastApp.TAG, source + ": toggle failed, trying Shizuku "
                + "split launch for " + target + " [lane=shizuku]");
        new Thread(() -> {
            String detail = ShizukuBoost.launchSplit(this, target);
            handler.post(() -> {
                if (detail != null && detail.startsWith("ok:")) {
                    Log.i(LastApp.TAG, source + " -> " + target
                            + " [shizuku-split-after-toggle-fail] "
                            + detail.substring(3) + " lane=shizuku");
                    finishFlow();
                } else {
                    fail(source, "toggle+shizuku",
                            "toggle returned false and boosted split "
                                    + "launch failed: " + detail);
                }
            });
        }, "lastapp-boost").start();
    }

    /** Stage 3: launch the target adjacent, into the right pane. */
    private void launchStage(String target, String source) {
        Intent launch = LastApp.launchIntentFor(this, target);
        if (launch == null) {
            fail(source, "adjacent-launch", "no launch intent for " + target);
            return;
        }
        LastApp.addAdjacentFlags(launch);
        try {
            startActivity(launch);
            Log.i(LastApp.TAG, source + " -> " + target + " [adjacent-after-toggle]");
        } catch (Throwable t) {
            fail(source, "adjacent-launch", "launch threw for " + target + ": " + t);
            return;
        }
        finishFlow();
    }

    private void fail(String source, String stage, String detail) {
        Log.w(LastApp.TAG, source + ": split flow FAILED at stage " + stage + ": " + detail);
        finishFlow();
    }

    private void finishFlow() {
        clearPending();
        flowRunning = false;
    }

    private void clearPending() {
        try {
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_TARGET)
                    .remove(KEY_PRIMARY)
                    .remove(KEY_SOURCE)
                    .remove(KEY_WHEN)
                    .apply();
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "split request clear failed", t);
        }
    }

    private Set<String> resolveHomePackages() {
        Set<String> out = new HashSet<>();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> infos = getPackageManager().queryIntentActivities(home, 0);
            if (infos != null) {
                for (ResolveInfo info : infos) {
                    if (info.activityInfo != null && info.activityInfo.packageName != null) {
                        out.add(info.activityInfo.packageName);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "home package resolution failed", t);
        }
        return out;
    }
}
