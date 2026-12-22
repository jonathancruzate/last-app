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
 * Minimal setup screen for the app's two grants: Usage Access (all
 * surfaces) and, since v0.2.1, the accessibility service (Right
 * Split only: it fires the system split-screen action; it reads no
 * window content). Links to both settings pages and offers to pin
 * the home-screen shortcuts. One UI style: near-black background,
 * plain rows, no narrative extras.
 *
 * EXTRA_FOCUS = FOCUS_ACCESSIBILITY is set when a split surface
 * routed here because the accessibility grant is missing, so the
 * status text leads with that state.
 */
public class SetupActivity extends Activity {

    /** Intent extra naming which missing grant brought the user here. */
    public static final String EXTRA_FOCUS = "focus";
    public static final String FOCUS_ACCESSIBILITY = "accessibility";

    private TextView status;
    private TextView a11yStatus;
    private TextView boostStatus;
    private Button boostButton;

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

        a11yStatus = new TextView(this);
        a11yStatus.setTextColor(Color.rgb(200, 200, 200));
        a11yStatus.setTextSize(15);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(20);
        root.addView(a11yStatus, ap);

        Button a11y = new Button(this);
        a11y.setText("Enable accessibility for split");
        a11y.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Throwable t) {
                Log.w(LastApp.TAG, "accessibility settings open failed", t);
            }
        });
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        abp.topMargin = dp(8);
        root.addView(a11y, abp);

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

        // v0.2.2 quiet optional-boost section: one status line,
        // plus a one-tap grant REQUEST button that only exists
        // when Shizuku is installed and running and access is not
        // yet granted. Absent Shizuku shows no button and asks for
        // nothing; the app never grants itself access.
        boostStatus = new TextView(this);
        boostStatus.setTextColor(Color.rgb(200, 200, 200));
        boostStatus.setTextSize(15);
        LinearLayout.LayoutParams bsp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bsp.topMargin = dp(20);
        root.addView(boostStatus, bsp);

        boostButton = new Button(this);
        boostButton.setText("Request Shizuku access (optional)");
        boostButton.setVisibility(android.view.View.GONE);
        boostButton.setOnClickListener(v -> {
            String err = ShizukuBoost.requestPermission(this);
            Log.i(LastApp.TAG, "setup: shizuku request -> "
                    + (err == null ? "sent" : err));
            refreshStatus();
        });
        LinearLayout.LayoutParams bbp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bbp.topMargin = dp(8);
        root.addView(boostButton, bbp);

        TextView note = new TextView(this);
        note.setText("Usage data is read on this device only. The accessibility service only fires the split-screen action and reads no window content. The optional Shizuku boost, when granted, only retries a failed split launch. Nothing is sent anywhere.");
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
        boolean focusA11y = getIntent() != null
                && FOCUS_ACCESSIBILITY.equals(getIntent().getStringExtra(EXTRA_FOCUS));
        if (LastApp.hasUsageAccess(this)) {
            status.setText("Usage Access is on. Tap the Last App icon any time to jump back to the app you were just using.");
        } else {
            status.setText("Last App needs Usage Access to see which app you used last. Turn it on for Last App in the settings page below.");
        }
        if (a11yStatus != null) {
            if (LastAppAccessibilityService.isReady(this)) {
                a11yStatus.setText("Accessibility for split is on. The Right Split shortcut and tile can split the screen.");
            } else if (focusA11y) {
                a11yStatus.setText("Right Split needs one more grant: turn on the Last App accessibility service. It only fires the split-screen action and reads no window content. Tap the button below, then find Last App under Installed apps and switch it on.");
            } else {
                a11yStatus.setText("Right Split also needs the Last App accessibility service (it fires the split-screen action; it reads no window content). Turn it on with the button below.");
            }
        }
        if (boostStatus != null) {
            boostStatus.setText(ShizukuBoost.uiState(this));
        }
        if (boostButton != null) {
            ShizukuBoost.State bs = ShizukuBoost.state(this);
            boolean show = bs.installed && bs.running && !bs.granted;
            boostButton.setVisibility(show
                    ? android.view.View.VISIBLE : android.view.View.GONE);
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
