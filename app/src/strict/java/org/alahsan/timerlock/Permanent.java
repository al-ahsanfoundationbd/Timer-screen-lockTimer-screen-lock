package org.alahsan.timerlock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/**
 * One-time permanent permission without a computer. The free "Shizuku" app runs a small helper with
 * the same rights as a computer's adb, started on the phone itself over Wireless debugging. Through it
 * the app grants itself WRITE_SECURE_SETTINGS once. That grant stays on the phone through restarts and
 * app updates (until the app is uninstalled), so the app can switch its own strict guard back on
 * every time the phone stops it, and Shizuku is no longer needed afterwards.
 */
final class Permanent {
    static final boolean SUPPORTED = true;
    static final String SHIZUKU = "moe.shizuku.privileged.api";
    private static final int REQ = 7301;

    enum Step { DONE, NO_SHIZUKU, NOT_RUNNING, NEED_ALLOW, READY }

    interface Result { void done(boolean ok, String message); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Permanent() { }

    static Step step(Context c) {
        if (Guard.canSelfFix(c)) return Step.DONE;
        if (!installed(c)) return Step.NO_SHIZUKU;
        if (!running()) return Step.NOT_RUNNING;
        if (!allowed()) return Step.NEED_ALLOW;
        return Step.READY;
    }

    static boolean installed(Context c) {
        try {
            c.getPackageManager().getPackageInfo(SHIZUKU, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean running() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11();
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean allowed() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private static volatile Runnable target;
    private static boolean listening;

    /** The screen to refresh whenever Shizuku starts or stops (null to stop refreshing). */
    static void onChange(Runnable r) {
        target = r;
        if (listening || r == null) return;
        listening = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(Permanent::changed);
            Shizuku.addBinderDeadListener(Permanent::changed);
        } catch (Throwable ignored) {
        }
    }

    private static void changed() {
        MAIN.post(() -> {
            Runnable r = target;
            if (r != null) r.run();
        });
    }

    /** Asks Shizuku for permission when needed, then grants the permanent permission. */
    static void grant(Context c, Result result) {
        final Context app = c.getApplicationContext();
        if (allowed()) {
            runGrant(app, result);
            return;
        }
        try {
            Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int code, int res) {
                    if (code != REQ) return;
                    Shizuku.removeRequestPermissionResultListener(this);
                    if (res == PackageManager.PERMISSION_GRANTED) runGrant(app, result);
                    else MAIN.post(() -> result.done(false, "Shizuku-তে অনুমতি দেওয়া হয়নি। আবার চাপ দিয়ে “Allow all the time” বেছে নিন।"));
                }
            });
            Shizuku.requestPermission(REQ);
        } catch (Throwable t) {
            result.done(false, "Shizuku চালু নেই। Shizuku খুলে “Start” চাপুন, তারপর আবার চেষ্টা করুন।");
        }
    }

    private static void runGrant(Context app, Result result) {
        new Thread(() -> {
            String pkg = app.getPackageName();
            String out = run("pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS");
            // Best effort extras, so the phone does not take the other permissions away either.
            run("appops set " + pkg + " SYSTEM_ALERT_WINDOW allow");
            if (Build.VERSION.SDK_INT >= 33) run("appops set " + pkg + " ACCESS_RESTRICTED_SETTINGS allow");
            run("dumpsys deviceidle whitelist +" + pkg);
            run("appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow");
            run("appops set " + pkg + " RUN_IN_BACKGROUND allow");
            boolean ok = Guard.canSelfFix(app);
            MAIN.post(() -> {
                if (ok) {
                    Guard.repair(app); // switch the strict guard on right away
                    result.done(true, "✓ স্থায়ী অনুমতি দেওয়া হয়েছে। এখন থেকে ফোন কঠোর সুরক্ষা থামালেও অ্যাপ নিজেই আবার চালু করবে — রিস্টার্ট ও আপডেটের পরেও। চাইলে এখন Shizuku মুছে ফেলতে পারেন।");
                } else if (out.contains("GRANT_RUNTIME_PERMISSIONS") || out.contains("SecurityException")) {
                    result.done(false, "ফোন অনুমতিটি আটকে দিয়েছে। Xiaomi / Redmi / POCO হলে Developer options-এ “USB debugging (Security settings)” চালু করুন (Mi অ্যাকাউন্ট ও SIM লাগতে পারে), তারপর আবার চাপুন।\n\n" + shorten(out));
                } else {
                    result.done(false, "অনুমতি দেওয়া যায়নি। Shizuku চালু আছে কি না দেখে আবার চেষ্টা করুন।\n\n" + shorten(out));
                }
            });
        }, "permanent-grant").start();
    }

    private static String shorten(String s) {
        s = s.trim();
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    /** Runs one shell command through Shizuku and returns its output (stdout + stderr). */
    private static String run(String cmd) {
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            Process p = (Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
            String out = read(p.getInputStream()) + read(p.getErrorStream());
            p.waitFor();
            return out;
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            return c.getClass().getSimpleName() + ": " + c.getMessage();
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }
}
