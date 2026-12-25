package org.alahsan.timerlock;

import android.content.Context;

import java.io.PrintWriter;

/** Basic build: no accessibility guard. */
final class Guard {
    static final boolean SUPPORTED = false;

    private Guard() { }

    static boolean enabled(Context c) { return false; }

    static boolean active() { return false; }

    static void poke() { }

    static int shadeClosed() { return 0; }

    static String stats() { return ""; }

    static void dump(PrintWriter pw) { }

    static String label(Context c) { return ""; }

    static boolean canSelfFix(Context c) { return false; }

    static boolean repair(Context c) { return false; }
}
