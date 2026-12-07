package com.jonathancruzate.lastapp;

import android.app.ActivityOptions;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.WindowManager;

import java.lang.reflect.Method;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Core logic for Last App: build the ordered list of recently used,
 * launchable app packages from UsageStats, skipping ourselves, the
 * launcher(s), System UI and the Android system, then resolve a target.
 * No data ever leaves the device; usage stats are read locally only.
 */
public final class LastApp {
    static final String TAG = "LastApp";

    private LastApp() {}

    /** True when the user has granted Usage Access to this app. */
    public static boolean hasUsageAccess(Context ctx) {
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (ops == null) return false;
            int mode;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), ctx.getPackageName());
            } else {
                mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                        Process.myUid(), ctx.getPackageName());
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            Log.w(TAG, "usage access check failed", t);
            return false;
        }
    }

    /** Packages that must never be treated as "the last app". */
    static Set<String> excludedPackages(Context ctx) {
        Set<String> ex = new HashSet<>();
        ex.add(ctx.getPackageName());
        ex.add("android");
        ex.add("com.android.systemui");
        ex.add("com.sec.android.app.launcher");
        // Resolve every HOME handler dynamically (One UI Home, Duo launcher, ...).
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> homes = ctx.getPackageManager()
                    .queryIntentActivities(home, PackageManager.MATCH_ALL);
            for (ResolveInfo ri : homes) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    ex.add(ri.activityInfo.packageName);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "home resolution failed", t);
        }
        return ex;
    }

    /**
     * Distinct packages ordered most-recent-first, from ACTIVITY_RESUMED /
     * MOVE_TO_FOREGROUND usage events over the last 48 hours. Falls back to
     * queryUsageStats ordering when events come back empty.
     */
    public static List<String> recencyList(Context ctx) {
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        try {
            UsageStatsManager usm = (UsageStatsManager)
                    ctx.getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return new ArrayList<>();
            long now = System.currentTimeMillis();
            long begin = now - 48L * 60 * 60 * 1000;
            List<String> chronological = new ArrayList<>();
            UsageEvents events = usm.queryEvents(begin, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (events != null && events.hasNextEvent()) {
                events.getNextEvent(e);
                int type = e.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED
                        || type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    if (e.getPackageName() != null) chronological.add(e.getPackageName());
                }
            }
            // Walk newest -> oldest, keep first occurrence of each package.
            for (int i = chronological.size() - 1; i >= 0; i--) {
                ordered.add(chronological.get(i));
            }
            if (ordered.isEmpty()) {
                List<UsageStats> stats = usm.queryUsageStats(
                        UsageStatsManager.INTERVAL_DAILY, begin, now);
                if (stats != null) {
                    List<UsageStats> sorted = new ArrayList<>(stats);
                    sorted.sort((a, b) -> Long.compare(b.getLastTimeUsed(), a.getLastTimeUsed()));
                    for (UsageStats s : sorted) {
                        if (s.getLastTimeUsed() > 0) ordered.add(s.getPackageName());
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "recency query failed", t);
        }
        return new ArrayList<>(ordered);
    }

    /**
     * Pick the target package.
     * skipCurrent=false: the most recent eligible app (launcher flow:
     * "open the app I was just in before going home").
     * skipCurrent=true: skip the current foreground app (first eligible)
     * and return the one before it (QS tile flow: toggle between two apps).
     * Returns null when nothing eligible has a launch intent.
     */
    public static String pickTarget(Context ctx, boolean skipCurrent) {
        Set<String> excluded = excludedPackages(ctx);
        PackageManager pm = ctx.getPackageManager();
        boolean skipped = false;
        for (String pkg : recencyList(ctx)) {
            if (pkg == null || excluded.contains(pkg)) continue;
            Intent launch;
            try {
                launch = pm.getLaunchIntentForPackage(pkg);
            } catch (Throwable t) {
                launch = null;
            }
            if (launch == null) continue; // walk to the next candidate
            if (skipCurrent && !skipped) {
                skipped = true; // this is the app the user is in right now
                continue;
            }
            return pkg;
        }
        return null;
    }

    /**
     * Target for the Right Split shortcut activity. Looks at the raw
     * recency list head: if the newest entry (after ourselves) is an
     * excluded package (launcher / System UI / android), the shortcut was
     * fired from home and the target is simply the most recent real app.
     * If the newest entry is a real app, that app is the current
     * foreground app (the shortcut was fired from inside it, e.g. via
     * adb or an in-app surface) and the target is the app before it.
     */
    public static String pickSplitTarget(Context ctx) {
        boolean headIsRealApp = false;
        for (String pkg : recencyList(ctx)) {
            if (pkg == null || pkg.equals(ctx.getPackageName())) continue;
            headIsRealApp = !excludedPackages(ctx).contains(pkg);
            break;
        }
        return pickTarget(ctx, headIsRealApp);
    }

    /**
     * True when the recency head (after ourselves) is an excluded
     * package (launcher / System UI / android): the split shortcut was
     * fired from home, so there is no foreground app to dock and the
     * accessibility flow must stage a primary app first.
     */
    public static boolean splitFiredFromHome(Context ctx) {
        for (String pkg : recencyList(ctx)) {
            if (pkg == null || pkg.equals(ctx.getPackageName())) continue;
            return excludedPackages(ctx).contains(pkg);
        }
        return false;
    }

    /**
     * The second most recent eligible, launchable app (the one before
     * pickTarget(ctx, false)). Used as the from-home split primary:
     * it gets staged and docked on the left so the most recent app
     * can land in the right pane. Null when there is no second app.
     */
    public static String pickSecondTarget(Context ctx) {
        Set<String> excluded = excludedPackages(ctx);
        PackageManager pm = ctx.getPackageManager();
        boolean skippedFirst = false;
        for (String pkg : recencyList(ctx)) {
            if (pkg == null || excluded.contains(pkg)) continue;
            Intent launch;
            try {
                launch = pm.getLaunchIntentForPackage(pkg);
            } catch (Throwable t) {
                launch = null;
            }
            if (launch == null) continue;
            if (!skippedFirst) {
                skippedFirst = true;
                continue;
            }
            return pkg;
        }
        return null;
    }

    /** WindowConfiguration.WINDOWING_MODE_SPLIT_SCREEN_SECONDARY. */
    private static final int WINDOWING_MODE_SPLIT_SCREEN_SECONDARY = 4;
    /** Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT_TO_RECENT (hidden constant). */
    private static final int FLAG_LAUNCH_ADJACENT_TO_RECENT = 0x00100000;

    /**
     * ActivityOptions bundle placing a launched task in the
     * split-screen secondary pane with bounds covering the right half
     * of the real display. setLaunchWindowingMode is a hidden API:
     * guarded reflection, the Split Sides / DuoPanel shape. Returns
     * null when the reflection is unavailable. (Copied mechanism from
     * Split Sides v0.3, SwipeAccessibilityService.secondaryPaneOptions.)
     */
    public static Bundle secondaryPaneOptions(Context ctx) {
        int w = 0;
        int h = 0;
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Rect bounds = wm.getMaximumWindowMetrics().getBounds();
                    w = bounds.width();
                    h = bounds.height();
                } else {
                    DisplayMetrics dm = new DisplayMetrics();
                    Display display = wm.getDefaultDisplay();
                    if (display != null) {
                        display.getRealMetrics(dm);
                        w = dm.widthPixels;
                        h = dm.heightPixels;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "display bounds lookup failed", t);
        }
        try {
            ActivityOptions opts = ActivityOptions.makeBasic();
            Method m = ActivityOptions.class.getMethod(
                    "setLaunchWindowingMode", int.class);
            m.invoke(opts, WINDOWING_MODE_SPLIT_SCREEN_SECONDARY);
            if (w > 0 && h > 0) {
                opts.setLaunchBounds(new Rect(w / 2, 0, w, h));
            }
            return opts.toBundle();
        } catch (Throwable t) {
            Log.w(TAG, "setLaunchWindowingMode reflection unavailable", t);
            return null;
        }
    }

    /** Add the adjacent-launch fallback flags to an intent, in place. */
    public static void addAdjacentFlags(Intent launch) {
        launch.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
                | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                | FLAG_LAUNCH_ADJACENT_TO_RECENT);
    }

    /**
     * v0.2.0 recipe, RETIRED in v0.2.1 (kept only as the record of the
     * dead path; no surface calls it anymore): (1) right-dock:
     * startActivity with the secondary-pane options bundle; (2)
     * adjacent-fallback: LAUNCH_ADJACENT flags; (3) plain-fallback: a
     * normal full-screen launch. Proven dead on One UI 9: the
     * setLaunchWindowingMode reflection is unavailable and the
     * adjacent flags are a no-op without an already-active split
     * session, so every launch landed full-screen. v0.2.1 splits via
     * LastAppAccessibilityService instead (toggle-split first, then
     * the adjacent launch, which works once a session exists).
     */
    public static String launchInRightSplit(Context ctx, String pkg, String source) {
        Intent launch = launchIntentFor(ctx, pkg);
        if (launch == null) return null;
        Bundle bundle = secondaryPaneOptions(ctx);
        if (bundle != null) {
            try {
                ctx.startActivity(launch, bundle);
                Log.i(TAG, source + " -> " + pkg + " [right-dock]");
                return "right-dock";
            } catch (Throwable t) {
                Log.w(TAG, source + ": right-dock launch failed for " + pkg, t);
            }
        }
        try {
            Intent adjacent = launchIntentFor(ctx, pkg);
            if (adjacent == null) return null;
            addAdjacentFlags(adjacent);
            ctx.startActivity(adjacent);
            Log.i(TAG, source + " -> " + pkg + " [adjacent-fallback]");
            return "adjacent-fallback";
        } catch (Throwable t) {
            Log.w(TAG, source + ": adjacent launch failed for " + pkg, t);
        }
        try {
            Intent plain = launchIntentFor(ctx, pkg);
            if (plain == null) return null;
            ctx.startActivity(plain);
            Log.i(TAG, source + " -> " + pkg + " [plain-fallback]");
            return "plain-fallback";
        } catch (Throwable t) {
            Log.w(TAG, source + ": plain launch failed for " + pkg, t);
            return null;
        }
    }

    /** Launch intent for a package, with the flags needed from any context. */
    public static Intent launchIntentFor(Context ctx, String pkg) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return null;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            return i;
        } catch (Throwable t) {
            Log.w(TAG, "launch intent failed for " + pkg, t);
            return null;
        }
    }
}
