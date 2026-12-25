package org.alahsan.timerlock;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArrayList;

/** Tells every lock window in the app at once that the lock started, ended or the guard changed. */
final class LockBus {
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private LockBus() { }

    static void add(Runnable r) { LISTENERS.addIfAbsent(r); }

    static void remove(Runnable r) { LISTENERS.remove(r); }

    static void changed() {
        MAIN.post(() -> {
            for (Runnable r : LISTENERS) r.run();
        });
    }
}
