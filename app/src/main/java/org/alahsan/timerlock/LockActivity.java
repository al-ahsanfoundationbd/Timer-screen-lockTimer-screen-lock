package org.alahsan.timerlock;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Full-screen black lock page that sits under the black lock window. It swallows back, hides the
 * status and navigation bars, and is put back in front by {@link LockFront} whenever a gesture or
 * button tries to leave it. It closes itself when the lock ends.
 */
public class LockActivity extends Activity {
    static volatile boolean resumed;
    /** False while something (the notification panel) lies over the lock page. */
    static volatile boolean focused;
    /** The lock page has had focus at least once, so a later loss of focus means it was covered. */
    static volatile boolean hadFocus;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable bus = this::refresh;
    private LockStore store;
    private TextView message;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new LockStore(this);
        focused = false;
        hadFocus = false;
        if (!store.isLocked()) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        message = new TextView(this);
        message.setTextColor(0xFFE5E7EB);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        message.setGravity(Gravity.CENTER);
        int pad = Math.round(28 * getResources().getDisplayMetrics().density);
        message.setPadding(pad, 0, pad, 0);
        message.setText(store.message());
        root.addView(message, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, () -> { });
        }
        LockBus.add(bus);
        hideBars();
    }

    private void refresh() {
        if (store == null) return;
        if (!store.isLocked()) {
            finish();
        } else if (message != null) {
            message.setText(store.message());
        }
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        refresh();
        hideBars();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
        handler.postDelayed(() -> LockFront.ensure(this), 150);
    }

    @Override
    protected void onStop() {
        super.onStop();
        LockFront.ensure(this);
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        LockFront.ensure(this, true);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        focused = hasFocus;
        if (hasFocus) {
            hadFocus = true;
            hideBars();
            return;
        }
        if (store == null || !store.isLocked()) return;
        // Pulling the notification panel / quick settings down takes focus from the lock page.
        Guard.poke();
        closeSystemDialogs();
        handler.postDelayed(this::closeSystemDialogs, 150);
    }

    /** Android 11 and older let an app close the panel this way; newer phones need the strict guard. */
    @SuppressWarnings("deprecation")
    private void closeSystemDialogs() {
        if (Build.VERSION.SDK_INT >= 31 || focused || store == null || !store.isLocked()) return;
        try {
            sendBroadcast(new android.content.Intent(android.content.Intent.ACTION_CLOSE_SYSTEM_DIALOGS));
        } catch (RuntimeException ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        // swallowed: back never leaves the lock
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_APP_SWITCH
                || code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_ASSIST) return true;
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onDestroy() {
        LockBus.remove(bus);
        handler.removeCallbacksAndMessages(null);
        resumed = false;
        focused = false;
        hadFocus = false;
        super.onDestroy();
    }
}
