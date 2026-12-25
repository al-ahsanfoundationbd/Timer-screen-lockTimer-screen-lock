package org.alahsan.timerlock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.WindowManager;

import java.io.FileDescriptor;
import java.io.PrintWriter;

/**
 * Keeps the lock running: a foreground service with a "display over other apps" black window.
 * When the strict guard (accessibility) is on, the guard draws the black window instead, because
 * its window also covers the status bar and navigation bar; this service then only stays alive.
 */
public class OverlayService extends Service {
    private static final String CHANNEL = "lock";
    private LockHost host;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable front = this::frontTick;

    /** Every 400 ms during a lock: if anything moved the lock page away, bring it straight back. */
    private void frontTick() {
        handler.removeCallbacks(front);
        if (!new LockStore(this).isLocked()) return;
        if (Guard.SUPPORTED && !Guard.active()) Guard.repair(this); // the phone stopped the guard mid-lock
        LockFront.ensure(this);
        handler.postDelayed(front, 400);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startInForeground();
        host = new LockHost(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                () -> !Guard.active(), this::stopSelf);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        host.check();
        frontTick();
        return START_STICKY;
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "লক চলছে", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_gear)
                .setContentTitle("স্ক্রিন লক চলছে")
                .setContentText("ইমার্জেন্সি কী দিয়ে খোলা যাবে")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (host != null) host.onConfigurationChanged();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(front);
        if (host != null) host.destroy();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /** Plain-text state for `adb shell dumpsys activity service ...`, used by the automated emulator test. */
    @Override
    protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        pw.println("LOCKFRONT resumed=" + LockActivity.resumed + " focused=" + LockActivity.focused);
        pw.println("LOCKMODE " + (Guard.active() ? "strict" : "overlay"));
        pw.println("LOCKGUARD supported=" + Guard.SUPPORTED + " active=" + Guard.active() + " shadeClosed=" + Guard.shadeClosed() + Guard.stats() + " selfFix=" + Guard.canSelfFix(this));
        if (Guard.active()) Guard.dump(pw);
        else if (host != null) host.dump(pw);
    }
}
