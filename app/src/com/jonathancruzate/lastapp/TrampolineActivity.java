package com.jonathancruzate.lastapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Transparent trampoline: the launcher icon / pinned shortcut target.
 * Jumps straight to the most recent real app and finishes. No UI.
 * Without Usage Access it opens the setup screen instead.
 */
public class TrampolineActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            if (!LastApp.hasUsageAccess(this)) {
                startActivity(new Intent(this, SetupActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
                return;
            }
            String target = LastApp.pickTarget(this, false);
            if (target != null) {
                Intent launch = LastApp.launchIntentFor(this, target);
                if (launch != null) {
                    Log.i(LastApp.TAG, "trampoline -> " + target);
                    startActivity(launch);
                } else {
                    Log.i(LastApp.TAG, "trampoline: target lost launch intent");
                }
            } else {
                Log.i(LastApp.TAG, "trampoline: no eligible previous app, finishing silently");
            }
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "trampoline failed", t);
        }
        finish();
    }
}
