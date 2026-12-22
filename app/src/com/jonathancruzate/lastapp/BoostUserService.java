package com.jonathancruzate.lastapp;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.DisplayMetrics;

import java.lang.reflect.Method;
import java.util.regex.Pattern;

/**
 * BoostUserService, v0.2.2: the Shizuku UserService half of the
 * optional boost tier (suite pattern: Device Assistance v1.57.0).
 *
 * Shizuku instantiates this class in a shell-identity process
 * (uid 2000 when Shizuku was started over wireless debugging) and
 * hands its binder to ShizukuBoost in the app process. The surface
 * is deliberately NARROW: two fixed verbs (ping, launch one named
 * package into the split secondary pane). There is no shell verb,
 * no argv, no component or intent passthrough, and no
 * reflection-by-name verb. The launch verb re-validates the
 * package name here and resolves only that package's own launcher
 * intent, so a caller holding this binder can do exactly one
 * thing: open a launchable app in split.
 *
 * Hand-written Binder stub (the raw build has no AIDL step): the
 * descriptor plus transaction codes below are the whole contract,
 * shared with ShizukuBoost through these constants.
 */
public class BoostUserService extends Binder {

    public static final String DESCRIPTOR =
            "com.jonathancruzate.lastapp.IBoostService";
    public static final int TX_PING = IBinder.FIRST_CALL_TRANSACTION;
    public static final int TX_LAUNCH_SPLIT = IBinder.FIRST_CALL_TRANSACTION + 1;
    /** Shizuku's reserved UserService destroy transaction. */
    private static final int TX_DESTROY = 16777114;

    /** WindowConfiguration.WINDOWING_MODE_SPLIT_SCREEN_SECONDARY. */
    private static final int WINDOWING_MODE_SPLIT_SCREEN_SECONDARY = 4;
    /** Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT_TO_RECENT (hidden constant). */
    private static final int FLAG_LAUNCH_ADJACENT_TO_RECENT = 0x00100000;

    private static final Pattern PACKAGE_NAME = Pattern.compile(
            "[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+");

    private final Context context;

    /** Shizuku instantiates with a Context constructor. */
    public BoostUserService(Context context) {
        this.context = context;
        attachInterface(null, DESCRIPTOR);
    }

    /** Called by Shizuku when the service is unbound for good. */
    public void destroy() {
        System.exit(0);
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply,
                                 int flags) throws RemoteException {
        if (code == TX_DESTROY) {
            destroy();
            return true;
        }
        if (code != TX_PING && code != TX_LAUNCH_SPLIT) {
            return super.onTransact(code, data, reply, flags);
        }
        data.enforceInterface(DESCRIPTOR);
        String detail;
        boolean ok;
        try {
            if (code == TX_PING) {
                detail = "uid=" + android.os.Process.myUid()
                        + " pid=" + android.os.Process.myPid();
                ok = true;
            } else {
                detail = launchSplit(data.readString());
                ok = detail != null && detail.startsWith("launched ");
            }
        } catch (Exception e) {
            ok = false;
            detail = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        if (reply != null) {
            reply.writeNoException();
            reply.writeInt(ok ? 1 : 0);
            reply.writeString(detail == null ? "" : detail);
        }
        return true;
    }

    /**
     * Launch pkg's launcher intent into the split secondary pane
     * from shell identity: secondary windowing mode plus right-half
     * bounds when the hidden ActivityOptions setter is reachable
     * from this process, adjacent-launch flags always. Returns a
     * detail string starting "launched " when the launch was
     * dispatched; whether a pane actually formed is a device
     * question (dumpsys), never claimed here.
     */
    private String launchSplit(String pkg) {
        if (pkg == null || !PACKAGE_NAME.matcher(pkg).matches()) {
            return "bad_package";
        }
        if (pkg.equals(context.getPackageName())
                || pkg.equals("android")
                || pkg.equals("com.android.systemui")) {
            return "package_excluded";
        }
        Intent launch;
        try {
            launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
        } catch (Exception e) {
            return "launch_intent_failed:" + e.getClass().getSimpleName();
        }
        if (launch == null) return "no_launch_intent";
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_MULTIPLE_TASK
                | Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
                | FLAG_LAUNCH_ADJACENT_TO_RECENT);
        String mechanism = "adjacent";
        android.os.Bundle bundle = null;
        try {
            ActivityOptions opts = ActivityOptions.makeBasic();
            Method m = ActivityOptions.class.getMethod(
                    "setLaunchWindowingMode", int.class);
            m.invoke(opts, WINDOWING_MODE_SPLIT_SCREEN_SECONDARY);
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                opts.setLaunchBounds(new Rect(
                        dm.widthPixels / 2, 0, dm.widthPixels, dm.heightPixels));
            }
            bundle = opts.toBundle();
            mechanism = "secondary-windowing+adjacent";
        } catch (Exception ignored) {
            // Hidden setter unreachable even from shell: the adjacent
            // flags still go out, and the detail says so plainly.
            mechanism = "adjacent-only(windowing-setter-unavailable)";
        }
        try {
            if (bundle != null) {
                context.startActivity(launch, bundle);
            } else {
                context.startActivity(launch);
            }
        } catch (Exception e) {
            return "launch_failed:" + e.getClass().getSimpleName()
                    + ":" + e.getMessage();
        }
        return "launched " + pkg + " [" + mechanism + "] uid="
                + android.os.Process.myUid();
    }
}
