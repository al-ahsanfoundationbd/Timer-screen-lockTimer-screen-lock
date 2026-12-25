package org.alahsan.timerlock;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Keeps the full-screen lock activity in front for the whole lock. Home, back, recents, the
 * left/right edge swipes and the bottom-bar swipe that switches apps all try to move another app
 * to the front; this puts the lock straight back, every time, until the time ends, the emergency
 * key is entered or the phone restarts.
 */
final class LockFront {
    private static long last;

    private LockFront() { }

    static void ensure(Context c) {
        ensure(c, false);
    }

    static void ensure(Context c, boolean now) {
        Context app = c.getApplicationContext();
        if (!new LockStore(app).isLocked() || LockActivity.resumed) return;
        PowerManager pm = app.getSystemService(PowerManager.class);
        if (pm != null && !pm.isInteractive()) return; // screen is off
        KeyguardManager km = app.getSystemService(KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) return; // the phone's own lock screen
        long t = SystemClock.uptimeMillis();
        if (!now && t - last < 250) return;
        last = t;
        Intent i = new Intent(app, LockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            app.startActivity(i);
        } catch (RuntimeException ignored) {
        }
    }
}
