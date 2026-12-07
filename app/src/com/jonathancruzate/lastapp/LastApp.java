package com.jonathancruzate.lastapp;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.util.Log;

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
