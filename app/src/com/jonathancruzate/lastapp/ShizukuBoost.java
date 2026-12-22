package com.jonathancruzate.lastapp;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * ShizukuBoost, v0.2.2: the OPTIONAL Shizuku boost tier for Last App
 * (suite pattern: Device Assistance v1.57.0,
 * docs/v1.57.0-shizuku-boost-2026-12-22.md in that repo).
 *
 * Honest capability assessment for THIS app:
 * - Recent-app launch gains nothing. Usage Access recency plus a
 *   normal launch intent already works reliably, and binding a
 *   UserService from a short-lived trampoline would only add
 *   latency and a failure mode. That flow is untouched.
 * - Split launch is the one place shell identity may genuinely
 *   help. The v0.2.1 split engine depends on the accessibility
 *   global action GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN, which returns
 *   false on the Duo ROM and is unproven on the Fold. When that
 *   toggle fails and the boost is on, a shell-identity process can
 *   attempt the secondary-pane launch itself (windowing mode plus
 *   adjacent flags from uid 2000, where the window manager may
 *   honor what it ignores from an app uid). That is a fallback
 *   attempt, not a proven flow: it is logged with lane=shizuku and
 *   stays unproven until a device dumpsys shows a real split.
 *
 * Guardrails: absent Shizuku means a quiet "Boost: off" line in
 * Setup and zero behavior change. No prompt, dialog, or
 * notification when absent or ungranted; the Setup button only
 * REQUESTS access and Jonathan grants it inside Shizuku. The app
 * never grants itself access. The UserService exposes two narrow
 * verbs (ping, launch one package into split); no generic shell
 * passthrough, no argv, no intent passthrough, ever.
 */
public final class ShizukuBoost {
    private ShizukuBoost() {}

    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";

    // ---- detection ----------------------------------------------------

    public static final class State {
        public boolean installed;
        public boolean running;
        public boolean granted;
        public String shizukuVersion = "";
        public int serverVersion = -1;
        public int uid = -1;
        public boolean boostOn() { return installed && running && granted; }
    }

    /** Live detection; never throws, never prompts. */
    public static State state(Context ctx) {
        State s = new State();
        try {
            s.shizukuVersion = ctx.getPackageManager()
                    .getPackageInfo(SHIZUKU_PKG, 0).versionName;
            s.installed = true;
        } catch (PackageManager.NameNotFoundException e) {
            return s;
        } catch (Exception ignored) {
            return s;
        }
        try {
            s.running = Shizuku.pingBinder();
        } catch (Exception ignored) {
            s.running = false;
        }
        if (s.running) {
            try {
                s.granted = Shizuku.checkSelfPermission()
                        == PackageManager.PERMISSION_GRANTED;
            } catch (Exception ignored) {}
            try { s.serverVersion = Shizuku.getVersion(); }
            catch (Exception ignored) {}
            try { s.uid = Shizuku.getUid(); }
            catch (Exception ignored) {}
        }
        return s;
    }

    public static boolean boostOn(Context ctx) {
        return state(ctx).boostOn();
    }

    /** Quiet Setup-screen text. One line when Shizuku is absent. */
    public static String uiState(Context ctx) {
        State s = state(ctx);
        if (!s.installed) {
            return "Boost: off (Shizuku not installed, optional; "
                    + "everything works without it)";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Shizuku boost (optional): installed ")
          .append(s.shizukuVersion).append('\n');
        sb.append("Server: ").append(s.running ? "running" : "not running")
          .append(" · access for Last App: ")
          .append(s.granted ? "granted" : "not granted").append('\n');
        sb.append("Boost: ").append(s.boostOn()
                ? "ON (split fallback only)" : "off");
        if (s.running) {
            sb.append(" · server version ").append(s.serverVersion)
              .append(" · uid ").append(s.uid);
        }
        return sb.toString();
    }

    /**
     * One-tap grant REQUEST (the Setup button, shown only when
     * Shizuku is installed and running and access is not yet
     * granted). This only asks; Jonathan approves in Shizuku. The
     * app never grants itself. Returns null when the request was
     * sent, else a typed reason.
     */
    public static String requestPermission(Context ctx) {
        State s = state(ctx);
        if (!s.installed) return "shizuku_not_installed";
        if (!s.running) return "shizuku_not_running";
        if (s.granted) return "already_granted";
        try {
            Shizuku.requestPermission(221);
            Log.i(LastApp.TAG, "shizuku: permission requested from Setup");
            return null;
        } catch (Exception e) {
            return "request_failed:" + e.getClass().getSimpleName();
        }
    }

    // ---- UserService binding -------------------------------------------

    private static volatile IBinder serviceBinder;
    private static volatile boolean binding;
    private static CountDownLatch bindLatch;

    private static final ServiceConnection CONNECTION = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            serviceBinder = service;
            binding = false;
            CountDownLatch l = bindLatch;
            if (l != null) l.countDown();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBinder = null;
            binding = false;
        }
    };

    private static Shizuku.UserServiceArgs args(Context ctx) {
        return new Shizuku.UserServiceArgs(new ComponentName(
                ctx.getPackageName(), BoostUserService.class.getName()))
                .daemon(false)
                .tag("lastapp-boost")
                .version(1)
                .processNameSuffix("boost");
    }

    /** Bound UserService binder, binding on first use. Null when the
     *  boost is off or binding fails or times out (5 s). Blocking:
     *  call off the main thread. */
    private static IBinder service(Context ctx) {
        IBinder b = serviceBinder;
        if (b != null && b.isBinderAlive()) return b;
        serviceBinder = null;
        if (!boostOn(ctx)) return null;
        synchronized (ShizukuBoost.class) {
            b = serviceBinder;
            if (b != null && b.isBinderAlive()) return b;
            if (!binding) {
                binding = true;
                bindLatch = new CountDownLatch(1);
                try {
                    Shizuku.bindUserService(args(ctx), CONNECTION);
                } catch (Exception e) {
                    binding = false;
                    Log.w(LastApp.TAG, "shizuku: bind failed: "
                            + e.getClass().getSimpleName() + " " + e.getMessage());
                    return null;
                }
            }
        }
        try {
            CountDownLatch l = bindLatch;
            if (l != null) l.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        b = serviceBinder;
        return (b != null && b.isBinderAlive()) ? b : null;
    }

    /**
     * The one boosted verb: launch pkg into the split secondary
     * pane from the shell-identity UserService. Blocking (bind can
     * take seconds): call off the main thread. Returns a detail
     * string starting "ok:" when the launch was dispatched (pane
     * formation itself is only proven by device evidence), else a
     * typed reason. Never throws.
     */
    public static String launchSplit(Context ctx, String pkg) {
        IBinder b = service(ctx);
        if (b == null) return "shizuku_unavailable";
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BoostUserService.DESCRIPTOR);
            data.writeString(pkg);
            if (!b.transact(BoostUserService.TX_LAUNCH_SPLIT, data, reply, 0)) {
                return "boost_call_failed:transact_refused";
            }
            reply.readException();
            boolean ok = reply.readInt() == 1;
            String detail = reply.readString();
            return (ok ? "ok:" : "") + (detail == null ? "" : detail);
        } catch (Exception e) {
            serviceBinder = null;
            return "boost_call_failed:" + e.getClass().getSimpleName();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}
