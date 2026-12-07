package com.jonathancruzate.lastapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Transparent trampoline for the "Last App in Right Split" shortcut.
 * Resolves the last app (see LastApp.pickSplitTarget: fired from home
 * it is the most recent real app; fired from inside an app it is the
 * app before the current one) and launches it into the RIGHT split
 * pane via LastApp.launchInRightSplit, then finishes. No UI.
 * Without Usage Access it opens the setup screen instead, like the
 * v0.1 trampoline.
 */
public class SplitTrampolineActivity extends Activity {

    /** Extra carried by the shortcut intents selecting the split flow. */
    public static final String EXTRA_FLOW = "flow";
    public static final String FLOW_RIGHT_SPLIT = "right_split";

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
            String target = LastApp.pickSplitTarget(this);
            if (target != null) {
                LastApp.launchInRightSplit(this, target, "split-shortcut");
            } else {
                Log.i(LastApp.TAG, "split-shortcut: no eligible previous app, finishing silently");
            }
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "split trampoline failed", t);
        }
        finish();
    }
}
