package org.alahsan.timerlock;

import android.content.ComponentName;
import android.content.Context;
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

    static void dump(PrintWriter pw) {
        GuardService g = GuardService.instance;
        if (g != null) g.dumpHost(pw);
    }

    static String label(Context c) { return c.getString(R.string.guard_label); }
}
