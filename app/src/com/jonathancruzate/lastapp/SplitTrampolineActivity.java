package com.jonathancruzate.lastapp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Transparent trampoline for the "Last App in Right Split" shortcut.
 *
 * v0.2.1: it no longer launches anything itself. It resolves the
 * target (see LastApp.pickSplitTarget: fired from home it is the
 * most recent real app; fired from inside an app it is the app
 * before the current one) and hands a pending split request to
 * LastAppAccessibilityService, which creates a real split session
 * (GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN) and then launches the target
 * into the right pane. The v0.2.0 launch-options recipe was proven
 * dead on One UI 9 (see docs/BUILD_NOTES.md).
 *
 * Fired from home there is no foreground app to dock, so it also
 * resolves a primary (the second most recent app) for the service
 * to stage and dock on the left; with no second app, the target
 * itself is staged and docked.
 *
 * Gates, in order: without Usage Access, or without the
 * accessibility grant the split flow needs, it opens the setup
 * screen (which says which grant is missing) instead of silently
 * launching full-screen.
 *
 * Also carries EXTRA_COLLAPSE_ONLY: the split QS tile uses an intent
 * to this activity purely to collapse the shade after it has stored
 * its own request; with that extra set, the activity just finishes.
 */
public class SplitTrampolineActivity extends Activity {

    /** Extra carried by the shortcut intents selecting the split flow. */
    public static final String EXTRA_FLOW = "flow";
    public static final String FLOW_RIGHT_SPLIT = "right_split";

    /** Extra: finish immediately (QS shade collapse only, no new request). */
    public static final String EXTRA_COLLAPSE_ONLY = "collapse_only";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_COLLAPSE_ONLY, false)) {
                finish();
                return;
            }
            if (!LastApp.hasUsageAccess(this)) {
                startActivity(new Intent(this, SetupActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
                return;
            }
            if (!LastAppAccessibilityService.isReady(this)) {
                Log.i(LastApp.TAG, "split-shortcut: accessibility not enabled, opening setup");
                startActivity(new Intent(this, SetupActivity.class)
                        .putExtra(SetupActivity.EXTRA_FOCUS, SetupActivity.FOCUS_ACCESSIBILITY)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
                return;
            }
            String target = LastApp.pickSplitTarget(this);
            if (target == null) {
                Log.i(LastApp.TAG, "split-shortcut: no eligible previous app, finishing silently");
                finish();
                return;
            }
            String primary = null;
            if (LastApp.splitFiredFromHome(this)) {
                primary = LastApp.pickSecondTarget(this);
                if (primary == null) {
                    // Only one recent app: stage and dock the target
                    // itself; the service stops after the toggle and
                    // leaves the split chooser open.
                    primary = target;
                }
            }
            LastAppAccessibilityService.requestSplit(this, target, primary, "split-shortcut");
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "split trampoline failed", t);
        }
        finish();
    }
}
