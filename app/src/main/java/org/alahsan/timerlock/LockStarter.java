package org.alahsan.timerlock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/** Starts a lock. A phone restart always ends the lock (the way out when the key is lost). */
public class LockStarter extends BroadcastReceiver {

    static boolean overlayOn(Context c) {
        return Settings.canDrawOverlays(c);
    }

    /** @return false when the "display over other apps" permission is off. */
    static boolean start(Context c, long endAt) {
        if (!overlayOn(c)) return false;
        new LockStore(c).startLock(endAt);
        c.startForegroundService(new Intent(c, OverlayService.class));
        LockFront.ensure(c, true);
        return true;
    }

    /** Keeps a running lock on screen, for example after the app was updated. */
    static void ensureRunning(Context c) {
        if (!new LockStore(c).isLocked() || !overlayOn(c)) return;
        try {
            c.startForegroundService(new Intent(c, OverlayService.class));
        } catch (RuntimeException ignored) {
        }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        Context app = c.getApplicationContext();
        Guard.repair(app); // after an update or restart some phones leave the guard stopped
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) {
            new LockStore(app).clearLock();
            return;
        }
        ensureRunning(app);
    }
}
