package org.alahsan.timerlock;

import android.content.Context;

/** Basic build: there is no strict guard, so there is nothing to keep switched on. */
final class Permanent {
    static final boolean SUPPORTED = false;
    static final String SHIZUKU = "moe.shizuku.privileged.api";

    enum Step { DONE, NO_SHIZUKU, NOT_RUNNING, NEED_ALLOW, READY }

    interface Result { void done(boolean ok, String message); }

    private Permanent() { }

    static Step step(Context c) { return Step.NO_SHIZUKU; }

    static boolean installed(Context c) { return false; }

    static void onChange(Runnable r) { }

    static void grant(Context c, Result result) { result.done(false, ""); }
}
