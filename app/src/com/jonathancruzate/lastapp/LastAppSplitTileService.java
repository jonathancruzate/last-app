package com.jonathancruzate.lastapp;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.service.quicksettings.TileService;
import android.util.Log;

/**
 * Quick Settings tile "Last App Right Split": tapped from inside an
 * app, launches the app used BEFORE the current foreground app into
 * the RIGHT split pane (the current app stays on the left), using the
 * Split Sides right-dock recipe. Fallbacks: adjacent-launch flags,
 * then a plain full-screen launch. Without Usage Access it opens the
 * setup screen, like the v0.1 tile.
 */
public class LastAppSplitTileService extends TileService {

    @Override
    public void onClick() {
        super.onClick();
        try {
            if (!LastApp.hasUsageAccess(this)) {
                collapseWith(new Intent(this, SetupActivity.class), null);
                return;
            }
            String target = LastApp.pickTarget(this, true);
            if (target == null) {
                Log.i(LastApp.TAG, "split-tile: no eligible previous app");
                collapseOnly();
                return;
            }
            Intent launch = LastApp.launchIntentFor(this, target);
            if (launch == null) {
                collapseOnly();
                return;
            }
            // Right-dock: carry the secondary-pane options through the
            // collapsing PendingIntent launch (API 34+ form).
            Bundle bundle = LastApp.secondaryPaneOptions(this);
            if (bundle != null && Build.VERSION.SDK_INT >= 34) {
                Log.i(LastApp.TAG, "split-tile -> " + target + " [right-dock]");
                collapseWith(launch, bundle);
                return;
            }
            // Adjacent-fallback: flags ride the intent itself.
            LastApp.addAdjacentFlags(launch);
            Log.i(LastApp.TAG, "split-tile -> " + target + " [adjacent-fallback]");
            collapseWith(launch, null);
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "split tile click failed", t);
        }
    }

    private void collapseWith(Intent intent, Bundle options) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = options != null
                    ? PendingIntent.getActivity(this, 1, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE,
                            options)
                    : PendingIntent.getActivity(this, 1, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pi);
        } else {
            //noinspection deprecation
            startActivityAndCollapse(intent);
        }
    }

    private void collapseOnly() {
        // Same portable dismiss as the v0.1 tile: open the trampoline,
        // which finishes instantly.
        collapseWith(new Intent(this, TrampolineActivity.class), null);
    }
}
