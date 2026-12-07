package com.jonathancruzate.lastapp;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;
import android.util.Log;

/**
 * Quick Settings tile "Last App Right Split": tapped from inside an
 * app, opens the app used BEFORE the current foreground app in the
 * right split pane (the current app stays on the left).
 *
 * v0.2.1: the tile no longer launches the target itself. It picks
 * the target (LastApp.pickTarget with skipCurrent), stores a pending
 * split request for LastAppAccessibilityService (which creates a
 * real split session via GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, then
 * launches the target adjacent), and collapses the shade. The
 * v0.2.0 recipe (options bundle through the collapsing
 * PendingIntent, then adjacent flags) was proven dead on One UI 9:
 * the target landed full-screen every time.
 *
 * Gates: without Usage Access, or without the accessibility grant,
 * the tile opens the setup screen instead, like the v0.1 tile.
 */
public class LastAppSplitTileService extends TileService {

    @Override
    public void onClick() {
        super.onClick();
        try {
            if (!LastApp.hasUsageAccess(this)) {
                collapseWith(new Intent(this, SetupActivity.class), 1);
                return;
            }
            if (!LastAppAccessibilityService.isReady(this)) {
                Log.i(LastApp.TAG, "split-tile: accessibility not enabled, opening setup");
                collapseWith(new Intent(this, SetupActivity.class)
                        .putExtra(SetupActivity.EXTRA_FOCUS,
                                SetupActivity.FOCUS_ACCESSIBILITY), 1);
                return;
            }
            String target = LastApp.pickTarget(this, true);
            if (target == null) {
                Log.i(LastApp.TAG, "split-tile: no eligible previous app");
                collapseOnly();
                return;
            }
            // The current foreground app is the dock: primary = null.
            LastAppAccessibilityService.requestSplit(this, target, null, "split-tile");
            collapseOnly();
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "split tile click failed", t);
        }
    }

    private void collapseWith(Intent intent, int requestCode) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = PendingIntent.getActivity(this, requestCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pi);
        } else {
            //noinspection deprecation
            startActivityAndCollapse(intent);
        }
    }

    private void collapseOnly() {
        // Collapse the shade without side effects: the split
        // trampoline with EXTRA_COLLAPSE_ONLY finishes instantly and
        // starts no flow of its own (the request is already stored).
        collapseWith(new Intent(this, SplitTrampolineActivity.class)
                .putExtra(SplitTrampolineActivity.EXTRA_COLLAPSE_ONLY, true), 2);
    }
}
