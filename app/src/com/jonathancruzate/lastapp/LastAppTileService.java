package com.jonathancruzate.lastapp;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;
import android.util.Log;

/**
 * Quick Settings tile: tapped from inside an app, jumps to the app used
 * BEFORE the current foreground app, so repeated taps toggle between
 * the last two apps.
 */
public class LastAppTileService extends TileService {

    @Override
    public void onClick() {
        super.onClick();
        try {
            if (!LastApp.hasUsageAccess(this)) {
                collapseWith(new Intent(this, SetupActivity.class));
                return;
            }
            String target = LastApp.pickTarget(this, true);
            if (target == null) {
                Log.i(LastApp.TAG, "tile: no eligible previous app");
                collapseOnly();
                return;
            }
            Intent launch = LastApp.launchIntentFor(this, target);
            if (launch == null) {
                collapseOnly();
                return;
            }
            Log.i(LastApp.TAG, "tile -> " + target);
            collapseWith(launch);
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "tile click failed", t);
        }
    }

    private void collapseWith(Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pi);
        } else {
            //noinspection deprecation
            startActivityAndCollapse(intent);
        }
    }

    private void collapseOnly() {
        // Starting our own setup activity and finishing it is the portable
        // pre-34 way to dismiss the panel; on 34+ an empty trampoline tap
        // through the PendingIntent variant does the same. Simplest safe
        // path: open the trampoline, which finishes instantly.
        collapseWith(new Intent(this, TrampolineActivity.class));
    }
}
