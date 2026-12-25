package org.alahsan.timerlock;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.PrintWriter;

/** Strict build: the accessibility guard that keeps the notification panel closed during a lock. */
final class Guard {
    static final boolean SUPPORTED = true;

    private Guard() { }

    /** Whether the user switched the guard on in Accessibility settings. */
    static boolean enabled(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(c, GuardService.class);
        for (String s : on.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(s);
            if (me.equals(cn)) return true;
        }
        return false;
    }

    /** Whether the guard is running right now and drawing the lock window. */
    static boolean active() { return GuardService.instance != null; }

    /** The lock page lost focus: let the guard close the panel at once. */
    static void poke() {
        GuardService g = GuardService.instance;
        if (g != null) g.poke();
    }

    static int shadeClosed() { return GuardService.shadeClosed; }

    /** Why the guard closed: a panel it saw, or a lock page that looked covered. For the emulator test. */
    static String stats() { return " byPanel=" + GuardService.byPanel + " byCover=" + GuardService.byCover; }

    static void dump(PrintWriter pw) {
        GuardService g = GuardService.instance;
        if (g != null) g.dumpHost(pw);
    }

    static String label(Context c) { return c.getString(R.string.guard_label); }

    private static final String WSS = "android.permission.WRITE_SECURE_SETTINGS";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long lastRepair;

    /**
     * Whether the app may switch the guard on by itself. Granted once from a computer with
     * `adb shell pm grant org.alahsan.timerlock android.permission.WRITE_SECURE_SETTINGS`;
     * the grant survives app updates and phone restarts.
     */
    static boolean canSelfFix(Context c) {
        return c.checkSelfPermission(WSS) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Turns the guard on when it is off, or off and on again when the phone stopped it
     * (shown as on in settings, but not running). Only works after the one-time grant above.
     * @return true when a repair was started.
     */
    static boolean repair(Context c) {
        if (active() || !canSelfFix(c)) return false;
        long now = SystemClock.uptimeMillis();
        if (lastRepair != 0 && now - lastRepair < 3000) return true; // a repair is already under way
        lastRepair = now;
        final Context app = c.getApplicationContext();
        final ContentResolver cr = app.getContentResolver();
        final String me = new ComponentName(app, GuardService.class).flattenToString();
        try {
            String on = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            StringBuilder others = new StringBuilder();
            if (on != null) {
                for (String s : on.split(":")) {
                    if (s.isEmpty()) continue;
                    ComponentName cn = ComponentName.unflattenFromString(s);
                    if (cn != null && cn.getPackageName().equals(app.getPackageName())) continue;
                    if (others.length() > 0) others.append(':');
                    others.append(s);
                }
            }
            final String rest = others.toString();
            // off first, so the phone really starts the guard again ...
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, rest);
            // ... then on again a moment later
            MAIN.postDelayed(() -> {
                try {
                    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                            rest.isEmpty() ? me : rest + ":" + me);
                    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                } catch (RuntimeException ignored) {
                }
            }, 400);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
