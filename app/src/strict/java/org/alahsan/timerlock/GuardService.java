package org.alahsan.timerlock;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;

import java.io.PrintWriter;
import java.util.List;

/**
 * Strict guard. Only while a lock is running it:
 * - draws the black lock window as an accessibility overlay, which sits above the status bar and
 *   navigation bar, so the whole screen is black;
 * - closes the notification panel / quick settings as soon as someone pulls it down.
 * It reads no screen text and sends nothing anywhere.
 */
public class GuardService extends AccessibilityService {
    static volatile GuardService instance;
    static volatile int shadeClosed;

    private static final String SYSTEM_UI = "com.android.systemui";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable watch = this::watchTick;
    private final Runnable onBus = this::onLockChanged;
    private LockStore store;
    private LockHost host;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        store = new LockStore(this);
        host = new LockHost(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null, null);
        instance = this;
        LockBus.add(onBus);
        LockBus.changed(); // the overlay service hands its window over to this one
        onLockChanged();
    }

    private void onLockChanged() {
        if (host == null) return;
        host.check();
        handler.removeCallbacks(watch);
        if (store.isLocked()) handler.postDelayed(watch, 400);
    }

    /** Safety net for phones that do not report the panel opening as an event. */
    private void watchTick() {
        if (store == null || !store.isLocked()) return;
        if (shadeOpen()) closeShade();
        LockFront.ensure(this);
        handler.postDelayed(watch, 400);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (store == null || !store.isLocked() || e == null) return;
        CharSequence pkg = e.getPackageName();
        if (pkg != null && SYSTEM_UI.contentEquals(pkg)) {
            if (shadeOpen()) closeShade();
        } else if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != null
                && !getPackageName().contentEquals(pkg)) {
            // home screen, recents or another app came to the front: put the lock back at once
            LockFront.ensure(this, true);
        } else if (e.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED && shadeOpen()) {
            closeShade();
        }
    }

    /** True when a System UI window (notification panel, quick settings) covers a large part of the screen. */
    private boolean shadeOpen() {
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) return false; // the phone's own lock screen, not the panel
        List<AccessibilityWindowInfo> ws;
        try {
            ws = getWindows();
        } catch (RuntimeException ex) {
            return false;
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int bigH = dm.heightPixels / 3;
        Rect r = new Rect();
        for (AccessibilityWindowInfo w : ws) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_SYSTEM) continue;
            w.getBoundsInScreen(r);
            if (r.height() < bigH) continue; // the thin status bar / navigation bar
            CharSequence pkg = null;
            try {
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                if (root != null) pkg = root.getPackageName();
            } catch (RuntimeException ignored) {
            }
            if (pkg != null && SYSTEM_UI.contentEquals(pkg)) return true;
        }
        return false;
    }

    private void closeShade() {
        boolean done = false;
        if (Build.VERSION.SDK_INT >= 31) {
            done = performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        }
        if (!done) performGlobalAction(GLOBAL_ACTION_BACK);
        shadeClosed++;
        // A fast second swipe can reopen it; check again shortly.
        handler.postDelayed(() -> {
            if (store.isLocked() && shadeOpen()) closeShade();
        }, 250);
    }

    void dumpHost(PrintWriter pw) {
        if (host != null) host.dump(pw);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (host != null) host.onConfigurationChanged();
    }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent intent) {
        shutdown();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        if (instance == this) instance = null;
        handler.removeCallbacksAndMessages(null);
        LockBus.remove(onBus);
        if (host != null) host.destroy();
        host = null;
        LockBus.changed(); // the overlay service takes the black window back
    }
}
