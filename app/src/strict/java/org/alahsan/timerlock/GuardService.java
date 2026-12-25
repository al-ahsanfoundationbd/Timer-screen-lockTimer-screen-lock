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
    private final Runnable recheck = this::recheckShade;
    private LockStore store;
    private LockHost host;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        store = new LockStore(this);
        instance = this;
        try {
            host = new LockHost(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null, null);
            LockBus.add(onBus);
            LockBus.changed(); // the overlay service hands its window over to this one
            onLockChanged();
        } catch (RuntimeException ignored) {
            // never crash, see watchTick
        }
    }

    /** How often the guard looks for an open panel during a lock. */
    private static final long WATCH_MS = 100;
    /** The lock page has been covered this long (panel pulled down): close whatever covers it. */
    private static final long COVERED_MS = 300;
    private int ticks;
    private long unfocusedSince;
    /** Closes made because the lock page looked covered; capped so an idle lock is never spammed. */
    private int coverTries;
    private static final int MAX_COVER_TRIES = 3;
    static volatile int byPanel, byCover;

    private void onLockChanged() {
        try {
            lockChanged();
        } catch (RuntimeException ignored) {
            // never crash, see watchTick
        }
    }

    private void lockChanged() {
        if (host == null) return;
        // Start every lock from a clean state, so the second, third ... lock is guarded exactly like the first.
        handler.removeCallbacksAndMessages(null);
        unfocusedSince = 0;
        ticks = 0;
        coverTries = 0;
        host.check();
        if (store.isLocked()) {
            host.ensureShown();
            handler.postDelayed(watch, WATCH_MS);
        }
    }

    /**
     * Runs every 100 ms for the whole lock: closes the panel, keeps the black window attached and
     * the lock page in front. Does not depend on the phone reporting the panel as an event.
     */
    private void watchTick() {
        if (store == null || !store.isLocked()) return;
        try {
            if (shadeOpen()) {
                byPanel++;
                closeShade();
            } else if (coverNeedsClose()) {
                closeShade(); // something the window list does not show is lying over the lock page
            }
            if (++ticks % 10 == 0 && host != null) host.ensureShown(); // about once a second
            LockFront.ensure(this);
        } catch (RuntimeException ignored) {
            // never crash: the phone keeps a crashed guard "on" in settings but stops running it
        } finally {
            handler.postDelayed(watch, WATCH_MS);
        }
    }

    /** The lock page is open but lost focus (the panel is over it) for longer than COVERED_MS. */
    private boolean coveredTooLong() {
        if (LockActivity.focused) coverTries = 0; // focus came back: the next cover is a new one
        if (!LockActivity.resumed || !LockActivity.hadFocus || LockActivity.focused || keyguardOn()
                || !otherWindowFocused()) {
            unfocusedSince = 0;
            return false;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (unfocusedSince == 0) unfocusedSince = now;
        return now - unfocusedSince >= COVERED_MS;
    }

    /**
     * Close for a covered lock page at most MAX_COVER_TRIES times in a row. When focus does not come
     * back after that, nothing is really covering it, and closing again would only spam the phone.
     */
    private boolean coverNeedsClose() {
        if (coverTries >= MAX_COVER_TRIES || !coveredTooLong()) return false;
        coverTries++;
        byCover++;
        return true;
    }

    /**
     * Whether a window that is not ours holds focus. Our own black window and the lock page never
     * count, and when the phone reports no focused window at all, nothing is lying over the lock.
     */
    private boolean otherWindowFocused() {
        List<AccessibilityWindowInfo> ws;
        try {
            ws = getWindows();
        } catch (RuntimeException ex) {
            return false;
        }
        for (AccessibilityWindowInfo w : ws) {
            if (!w.isFocused()) continue;
            if (w.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) return false;
            CharSequence pkg = null;
            try {
                android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                if (root != null) pkg = root.getPackageName();
            } catch (RuntimeException ignored) {
            }
            return pkg == null || !getPackageName().contentEquals(pkg);
        }
        return false;
    }

    /** Called by the lock page the moment it loses focus, which is what pulling the panel down does. */
    void poke() {
        if (store == null || !store.isLocked()) return;
        coverTries = 0; // the lock page just lost focus: a fresh cover
        if (shadeOpen()) { byPanel++; closeShade(); }
        for (long d : new long[]{60, 150, 320, 600}) {
            handler.postDelayed(() -> {
                try {
                    if (!store.isLocked()) return;
                    if (shadeOpen()) { byPanel++; closeShade(); }
                    else if (coverNeedsClose()) closeShade();
                } catch (RuntimeException ignored) {
                }
            }, d);
        }
    }

    private void recheckShade() {
        try {
            if (store != null && store.isLocked() && shadeOpen()) { byPanel++; closeShade(); }
        } catch (RuntimeException ignored) {
        }
    }

    private boolean keyguardOn() {
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        return km != null && km.isKeyguardLocked();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        try {
            handleEvent(e);
        } catch (RuntimeException ignored) {
            // never crash, see watchTick
        }
    }

    private void handleEvent(AccessibilityEvent e) {
        if (store == null || !store.isLocked() || e == null) return;
        CharSequence pkg = e.getPackageName();
        if (pkg != null && SYSTEM_UI.contentEquals(pkg)) {
            // any System UI window or content change during a lock: the panel may be coming down
            if (shadeOpen()) { byPanel++; closeShade(); }
            else {
                handler.removeCallbacks(recheck);
                handler.postDelayed(recheck, 80);
            }
        } else if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg != null
                && !getPackageName().contentEquals(pkg)) {
            // home screen, recents or another app came to the front: put the lock back at once
            LockFront.ensure(this, true);
        } else if (e.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED && shadeOpen()) {
            byPanel++;
            closeShade();
        }
    }

    /** True when a System UI window (notification panel, quick settings) covers a large part of the screen. */
    private boolean shadeOpen() {
        if (keyguardOn()) return false; // the phone's own lock screen, not the panel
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
            // Some phones hide the panel's content from the window list for a moment (root is null);
            // a large system window over the lock is treated as the panel all the same.
            if (SYSTEM_UI.contentEquals(pkg)) return true;
            // Hidden content: only a panel when it took focus away from the lock page.
            if (pkg == null && !LockActivity.focused) return true;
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
        unfocusedSince = 0;
        // A fast second swipe can reopen it; check again shortly.
        handler.postDelayed(() -> {
            try {
                if (store.isLocked() && shadeOpen()) { byPanel++; closeShade(); }
            } catch (RuntimeException ignored) {
            }
        }, 120);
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
        try {
            if (host != null) host.destroy();
        } catch (RuntimeException ignored) {
        }
        host = null;
        LockBus.changed(); // the overlay service takes the black window back
    }
}
