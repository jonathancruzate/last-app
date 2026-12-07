package com.jonathancruzate.lastapp;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collections;

/**
 * Minimal setup screen, shown only until Usage Access is granted.
 * Explains the one permission, links to its settings page, and offers
 * to pin the 1-tap home-screen shortcut. One UI style: near-black
 * background, plain rows, no narrative extras.
 */
public class SetupActivity extends Activity {

    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        if (LastApp.hasUsageAccess(this)) {
            publishDynamicShortcut();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(8, 8, 8));
        int pad = dp(24);
        root.setPadding(pad, dp(32), pad, pad);

        TextView title = new TextView(this);
        title.setText("Last App");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.rgb(200, 200, 200));
        status.setTextSize(15);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(12);
        root.addView(status, sp);

        Button grant = new Button(this);
        grant.setText("Open Usage Access settings");
        grant.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Throwable t) {
                Log.w(LastApp.TAG, "usage settings open failed", t);
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(20);
        root.addView(grant, bp);

        Button pin = new Button(this);
        pin.setText("Add home-screen shortcut");
        pin.setOnClickListener(v -> requestPinShortcut(trampolineShortcut()));
        LinearLayout.LayoutParams bp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bp2.topMargin = dp(8);
        root.addView(pin, bp2);

        Button pinSplit = new Button(this);
        pinSplit.setText("Add Right Split shortcut");
        pinSplit.setOnClickListener(v -> requestPinShortcut(splitShortcut()));
        LinearLayout.LayoutParams bp3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bp3.topMargin = dp(8);
        root.addView(pinSplit, bp3);

        TextView note = new TextView(this);
        note.setText("Usage data is read on this device only. Nothing is sent anywhere.");
        note.setTextColor(Color.rgb(140, 140, 140));
        note.setTextSize(12);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        np.topMargin = dp(20);
        root.addView(note, np);

        setContentView(root);
    }

    private void refreshStatus() {
        if (status == null) return;
        if (LastApp.hasUsageAccess(this)) {
            status.setText("Usage Access is on. Tap the Last App icon any time to jump back to the app you were just using.");
        } else {
            status.setText("Last App needs Usage Access to see which app you used last. Turn it on for Last App in the settings page below.");
        }
    }

    private ShortcutInfo trampolineShortcut() {
        Intent intent = new Intent(this, TrampolineActivity.class)
                .setAction(Intent.ACTION_MAIN);
        return new ShortcutInfo.Builder(this, "last_app")
                .setShortLabel("Last App")
                .setLongLabel("Open the last app")
                .setIcon(Icon.createWithResource(this, R.drawable.ic_launcher))
                .setIntent(intent)
                .build();
    }

    private ShortcutInfo splitShortcut() {
        Intent intent = new Intent(this, SplitTrampolineActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .putExtra(SplitTrampolineActivity.EXTRA_FLOW,
                        SplitTrampolineActivity.FLOW_RIGHT_SPLIT);
        return new ShortcutInfo.Builder(this, "last_app_right_split")
                .setShortLabel("Right Split")
                .setLongLabel("Last App in Right Split")
                .setIcon(Icon.createWithResource(this, R.drawable.ic_launcher))
                .setIntent(intent)
                .build();
    }

    private void publishDynamicShortcut() {
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm != null) {
                sm.setDynamicShortcuts(java.util.Arrays.asList(
                        trampolineShortcut(), splitShortcut()));
            }
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "dynamic shortcut failed", t);
        }
    }

    private void requestPinShortcut(ShortcutInfo info) {
        try {
            ShortcutManager sm = getSystemService(ShortcutManager.class);
            if (sm != null && Build.VERSION.SDK_INT >= 26 && sm.isRequestPinShortcutSupported()) {
                sm.requestPinShortcut(info, null);
            }
        } catch (Throwable t) {
            Log.w(LastApp.TAG, "pin shortcut failed", t);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
