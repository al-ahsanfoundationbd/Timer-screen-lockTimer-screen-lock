package org.alahsan.timerlock;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.PrintWriter;
import java.util.function.BooleanSupplier;

/**
 * Draws the black lock window (custom message in the middle, gear at the top right) above
 * everything else, until the chosen time ends or the emergency key is entered.
 * Shown by the overlay service, and in the strict build also by the accessibility guard,
 * whose window also covers the status bar and navigation bar.
 */
final class LockHost {
    interface Listener { void onLockEnded(); }

    private static final String[] KEYS = {"১", "২", "৩", "৪", "৫", "৬", "৭", "৮", "৯", "মুছুন", "০", "খুলুন"};
    private static final String[] DIGITS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", ""};

    private final Context ctx;
    private final int windowType;
    private final Listener listener;
    private final BooleanSupplier showWhen;
    private final Runnable busListener = this::check;
    private final LockStore store;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::check;
    private final StringBuilder entered = new StringBuilder();

    private FrameLayout overlay;
    private WindowManager.LayoutParams lp;
    private View gear;
    private View pad;
    private TextView messageView;
    private TextView dots;
    private TextView msg;
    private final Button[] keyButtons = new Button[12];

    LockHost(Context ctx, int windowType, BooleanSupplier showWhen, Listener listener) {
        this.ctx = ctx;
        this.windowType = windowType;
        this.showWhen = showWhen;
        this.listener = listener;
        LockBus.add(busListener);
        this.store = new LockStore(ctx);
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean isShown() { return overlay != null; }

    /** Shows or removes the black screen depending on the saved end time. */
    void check() {
        handler.removeCallbacks(tick);
        if (store.isLocked()) {
            if (showWhen == null || showWhen.getAsBoolean()) show(); else hide();
            if (messageView != null) messageView.setText(store.message());
            long left = store.endAt() - System.currentTimeMillis();
            handler.postDelayed(tick, Math.max(500L, Math.min(15_000L, left)));
        } else {
            if (store.endAt() != 0L) store.clearLock();
            hide();
            if (listener != null) listener.onLockEnded();
        }
    }

    /**
     * Makes sure the black window is really on screen during a lock. Some phones quietly remove
     * an overlay; this puts it back so every lock stays fully covered.
     */
    void ensureShown() {
        if (!store.isLocked() || (showWhen != null && !showWhen.getAsBoolean())) return;
        if (overlay == null) {
            show();
            return;
        }
        try {
            wm.updateViewLayout(overlay, lp); // throws when the window manager no longer has the view
        } catch (RuntimeException e) {
            overlay = null;
            pad = null;
            gear = null;
            messageView = null;
            show();
        }
    }

    void destroy() {
        LockBus.remove(busListener);
        handler.removeCallbacks(tick);
        hide();
    }

    void onConfigurationChanged() {
        if (overlay != null && lp != null) {
            sizeToScreen();
            try {
                wm.updateViewLayout(overlay, lp);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void show() {
        if (overlay != null) return;
        overlay = new FrameLayout(ctx);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setClickable(true); // every touch stops here
        overlay.setOnClickListener(v -> setPadVisible(false));

        messageView = new TextView(ctx);
        messageView.setText(store.message());
        messageView.setTextColor(0xFFE5E7EB);
        messageView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        messageView.setGravity(Gravity.CENTER);
        messageView.setLineSpacing(0, 1.2f);
        messageView.setPadding(dp(28), 0, dp(28), 0);
        overlay.addView(messageView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        ImageButton g = new ImageButton(ctx);
        g.setImageResource(R.drawable.ic_gear);
        g.setBackgroundColor(Color.TRANSPARENT);
        g.setScaleType(ImageButton.ScaleType.FIT_CENTER);
        g.setPadding(dp(12), dp(12), dp(12), dp(12));
        g.setContentDescription("ইমার্জেন্সি কী");
        g.setOnClickListener(v -> setPadVisible(pad.getVisibility() != View.VISIBLE));
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP | Gravity.END);
        gl.topMargin = dp(36);
        gl.rightMargin = dp(12);
        overlay.addView(g, gl);
        gear = g;

        pad = buildPad();
        pad.setVisibility(View.GONE);
        overlay.addView(pad, new FrameLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        lp = new WindowManager.LayoutParams(
                windowType,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 0;
        lp.y = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        sizeToScreen();
        try {
            wm.addView(overlay, lp);
        } catch (RuntimeException e) {
            overlay = null;
            pad = null;
        }
    }

    private void sizeToScreen() {
        if (lp == null) return;
        Point p = realSize();
        lp.width = p.x;
        lp.height = p.y;
    }

    private Point realSize() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            return new Point(b.width(), b.height());
        }
        Point p = new Point();
        //noinspection deprecation
        wm.getDefaultDisplay().getRealSize(p);
        return p;
    }

    private void hide() {
        entered.setLength(0);
        if (overlay == null) return;
        try {
            wm.removeView(overlay);
        } catch (RuntimeException ignored) {
        }
        overlay = null;
        pad = null;
        gear = null;
        messageView = null;
    }

    private View buildPad() {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(20), dp(20), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1F2937);
        bg.setCornerRadius(dp(16));
        box.setBackground(bg);
        box.setClickable(true);

        TextView title = text("ইমার্জেন্সি কী দিন", 18, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        dots = text("", 26, Color.WHITE);
        dots.setMinHeight(dp(44));
        box.addView(dots, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        msg = text("", 14, 0xFFF87171);
        box.addView(msg);

        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 3; c++) {
                final int i = r * 3 + c;
                Button b = new Button(ctx);
                b.setText(KEYS[i]);
                b.setAllCaps(false);
                b.setTextColor(Color.WHITE);
                b.setTextSize(TypedValue.COMPLEX_UNIT_SP, i == 9 || i == 11 ? 15 : 22);
                GradientDrawable kb = new GradientDrawable();
                kb.setColor(i == 11 ? 0xFF4A90E2 : 0xFF374151);
                kb.setCornerRadius(dp(12));
                b.setBackground(kb);
                b.setOnClickListener(v -> onKey(i));
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(56), 1f);
                bl.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(b, bl);
                keyButtons[i] = b;
            }
            box.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        TextView forgot = text("কী হারিয়ে গেলে ফোন রিস্টার্ট দিন, লক খুলে যাবে", 12, 0xFF9CA3AF);
        forgot.setPadding(0, dp(10), 0, 0);
        box.addView(forgot);

        Button cancel = new Button(ctx);
        cancel.setText("বাতিল");
        cancel.setAllCaps(false);
        cancel.setTextColor(0xFF9CA3AF);
        cancel.setBackgroundColor(Color.TRANSPARENT);
        cancel.setOnClickListener(v -> setPadVisible(false));
        box.addView(cancel);
        return box;
    }

    private void setPadVisible(boolean visible) {
        if (pad == null) return;
        entered.setLength(0);
        if (dots != null) dots.setText("");
        if (msg != null) msg.setText("");
        pad.setVisibility(visible ? View.VISIBLE : View.GONE);
        // the message hides behind the keypad so the two never overlap
        if (messageView != null) messageView.setVisibility(visible ? View.INVISIBLE : View.VISIBLE);
    }

    private void onKey(int i) {
        if (i == 9) {
            if (entered.length() > 0) entered.setLength(entered.length() - 1);
        } else if (i == 11) {
            submit();
            return;
        } else if (entered.length() < LockStore.KEY_LEN) {
            entered.append(DIGITS[i]);
        }
        msg.setText("");
        StringBuilder d = new StringBuilder();
        for (int k = 0; k < entered.length(); k++) d.append("● ");
        dots.setText(d.toString().trim());
    }

    private void submit() {
        long wait = store.waitUntil() - System.currentTimeMillis();
        if (wait > 0) {
            msg.setText("অনেকবার ভুল হয়েছে। " + toBn(String.valueOf((wait + 999) / 1000)) + " সেকেন্ড পরে চেষ্টা করুন");
            return;
        }
        if (entered.length() == 0) return;
        if (store.checkKey(entered.toString())) {
            store.clearLock();
            check();
            return;
        }
        store.recordFail();
        entered.setLength(0);
        dots.setText("");
        msg.setText(store.waitUntil() > System.currentTimeMillis() ? "অনেকবার ভুল হয়েছে। ৩০ সেকেন্ড অপেক্ষা করুন" : "ভুল কী");
    }

    /** Plain-text state for `adb shell dumpsys activity service ...`, used by the automated emulator test. */
    void dump(PrintWriter pw) {
        pw.println("LOCKSTATE type=" + windowType + " locked=" + store.isLocked() + " shown=" + isShown()
                + " pad=" + (pad != null && pad.getVisibility() == View.VISIBLE));
        if (messageView != null) pw.println("LOCKMSG " + messageView.getText());
        if (msg != null) pw.println("LOCKERR " + msg.getText());
        if (gear != null) pos(pw, "gear", gear);
        if (pad != null && pad.getVisibility() == View.VISIBLE) {
            for (int i = 0; i < 12; i++) {
                String name = i == 9 ? "del" : i == 11 ? "ok" : DIGITS[i];
                pos(pw, "key" + name, keyButtons[i]);
            }
        }
    }

    private static void pos(PrintWriter pw, String name, View v) {
        int[] xy = new int[2];
        v.getLocationOnScreen(xy);
        pw.println("LOCKPOS " + name + " " + (xy[0] + v.getWidth() / 2) + " " + (xy[1] + v.getHeight() / 2));
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    static String toBn(String s) {
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(ch >= '0' && ch <= '9' ? (char) ('০' + (ch - '0')) : ch);
        return b.toString();
    }
}
