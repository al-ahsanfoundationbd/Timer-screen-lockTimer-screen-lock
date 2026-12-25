package org.alahsan.timerlock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final long MIN = 60_000L;
    private static final int MAX_CUSTOM_MIN = 24 * 60; // up to 24 hours
    private static final String[] CHIP_LABELS = {"১০ মিনিট", "১৫ মিনিট", "৩০ মিনিট", "১ ঘণ্টা"};
    private static final long[] CHIP_MS = {10 * MIN, 15 * MIN, 30 * MIN, 60 * MIN};

    static final int BLUE = 0xFF4A90E2;
    private static final int BLUE_PRESSED = 0x334A90E2;
    private static final int BLUE_SOFT = 0xFFEDF4FC;
    private static final int INK = 0xFF1F2937;
    private static final int MUTED = 0xFF6B7280;
    private static final int HINT = 0xFF9CA3AF;
    private static final int LINE = 0xFFE5E9F0;
    private static final int GREEN = 0xFF15803D;
    private static final int GREEN_SOFT = 0xFFEAF7EE;
    private static final int RED = 0xFFB91C1C;
    private static final int RED_SOFT = 0xFFFDEEEE;
    private static final int AMBER = 0xFF92400E;
    private static final int AMBER_SOFT = 0xFFFEF6E7;

    private LockStore store;
    private TextView overlayStatus;
    private Button overlayButton;
    private TextView guardStatus;
    private Button guardButton;
    private TextView permStatus;
    private Button permButton;
    private TextView batteryStatus;
    private Button batteryButton;
    private int startRetries;
    private TextView miuiStatus;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private EditText messageField;
    private LinearLayout keyBox;
    private final List<Button> chips = new ArrayList<>();
    private int selected = 2; // 30 minutes
    private EditText customNum;
    private TextView summary;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new LockStore(this);
        setContentView(build());
    }

    @Override
    protected void onResume() {
        super.onResume();
        Permanent.onChange(this::refreshPermissions);
        refreshPermissions();
        renderKey();
        updateSummary();
    }

    @Override
    protected void onPause() {
        Permanent.onChange(null);
        super.onPause();
    }

    // ---------- Layout ----------
    private View build() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(32));
        scroll.addView(root);

        LinearLayout head = hrow();
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(round(BLUE, 14, 0, 0));
        ImageView lock = new ImageView(this);
        lock.setImageResource(R.drawable.ic_launcher_foreground);
        lock.setScaleType(ImageView.ScaleType.CENTER_CROP);
        badge.addView(lock, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        head.addView(badge, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView h = text(getString(R.string.app_name), 24, INK);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setPadding(dp(14), 0, 0, 0);
        head.addView(h);
        root.addView(head);

        TextView sub = text("সময় চালু করলে ফোনের পুরো স্ক্রিন কালো হয়ে যাবে, সামনে আপনার লেখা দেখাবে, আর ফোনের কিছুই কাজ করবে না। আগে খুলতে হলে উপরের ডান কোণার গিয়ার আইকনে চাপ দিয়ে ইমার্জেন্সি কী দিন। ফোন রিস্টার্ট দিলেও লক খুলে যায়।", 14, MUTED);
        sub.setLineSpacing(0, 1.25f);
        sub.setPadding(0, dp(14), 0, dp(18));
        root.addView(sub);

        // 1. Permissions
        LinearLayout c1 = card(root, "১. প্রয়োজনীয় অনুমতি");
        c1.addView(bold("অন্য অ্যাপের উপরে দেখানো (আবশ্যক)"));
        overlayStatus = status();
        c1.addView(overlayStatus, gap(8));
        overlayButton = button("অনুমতি দিন", true);
        overlayButton.setOnClickListener(v -> {
            toast("“" + getString(R.string.app_name) + "”-এর জন্য অনুমতিটি চালু করুন");
            open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        });
        c1.addView(overlayButton, full());

        if (Guard.SUPPORTED) {
            TextView gt = bold("কঠোর সুরক্ষা — উপর থেকে নোটিফিকেশন প্যানেল নামানো বন্ধ");
            gt.setPadding(0, dp(18), 0, 0);
            c1.addView(gt);
            guardStatus = status();
            c1.addView(guardStatus, gap(8));
            guardButton = button("কঠোর সুরক্ষা চালু করুন", true);
            guardButton.setOnClickListener(v -> showGuardHelp());
            c1.addView(guardButton, full());

            TextView pt = bold("একবারেই স্থায়ী অনুমতি — কম্পিউটার ছাড়া (সুপারিশকৃত)");
            pt.setPadding(0, dp(18), 0, 0);
            c1.addView(pt);
            permStatus = status();
            c1.addView(permStatus, gap(8));
            permButton = button("স্থায়ী অনুমতি দিন", true);
            permButton.setOnClickListener(v -> permanentFlow());
            c1.addView(permButton, full());
        }

        TextView bt = bold("ব্যাটারি সীমা বন্ধ (সুপারিশকৃত)");
        bt.setPadding(0, dp(18), 0, 0);
        c1.addView(bt);
        batteryStatus = status();
        c1.addView(batteryStatus, gap(8));
        batteryButton = button("ব্যাটারি সীমা বন্ধ করুন", false);
        batteryButton.setOnClickListener(v -> open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName()))));
        c1.addView(batteryButton, full());

        if (isXiaomi()) {
            TextView mt = bold("Xiaomi / Redmi / POCO: অটোস্টার্ট চালু (আবশ্যক)");
            mt.setPadding(0, dp(18), 0, 0);
            c1.addView(mt);
            miuiStatus = status();
            c1.addView(miuiStatus, gap(8));
            Button auto = button("অটোস্টার্ট চালু করুন", true);
            auto.setOnClickListener(v -> {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean("miui_auto", true).apply();
                toast("“" + getString(R.string.app_name) + "”-এর সুইচটি চালু করুন");
                openMiui("com.miui.permcenter.autostart.AutoStartManagementActivity", null);
            });
            c1.addView(auto, full());
            Button other = button("অন্যান্য অনুমতি (পপ-আপ ও লক স্ক্রিন)", false);
            other.setOnClickListener(v -> {
                getSharedPreferences("setup", MODE_PRIVATE).edit().putBoolean("miui_other", true).apply();
                toast("“Display pop-up windows while running in background” ও “Show on Lock screen” চালু করুন");
                openMiui("com.miui.permcenter.permissions.PermissionsEditorActivity", "extra_pkgname");
            });
            c1.addView(other, full());
        }

        // 2. Emergency key
        LinearLayout c2 = card(root, "২. ইমার্জেন্সি কী");
        keyBox = new LinearLayout(this);
        keyBox.setOrientation(LinearLayout.VERTICAL);
        c2.addView(keyBox);

        // 3. Message
        LinearLayout cm = card(root, "৩. কালো স্ক্রিনে কী লেখা দেখাবে");
        messageField = field();
        messageField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        messageField.setMinLines(2);
        messageField.setHint("যেমন: " + LockStore.DEFAULT_MESSAGE);
        messageField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LockStore.MAX_MESSAGE)});
        messageField.setText(store.message());
        cm.addView(messageField);

        // 4. Time
        LinearLayout c3 = card(root, "৪. কতক্ষণ লক থাকবে");
        LinearLayout row1 = hrow(), row2 = hrow();
        for (int i = 0; i < CHIP_LABELS.length; i++) {
            final int k = i;
            Button chip = button(CHIP_LABELS[i], false);
            chip.setOnClickListener(v -> {
                selected = k;
                customNum.setText("");
                paintChips();
                updateSummary();
            });
            chips.add(chip);
            (i < 2 ? row1 : row2).addView(chip, weight());
        }
        c3.addView(row1);
        c3.addView(row2);

        TextView or = text("অথবা কাস্টম সময় (মিনিটে):", 14, MUTED);
        or.setPadding(0, dp(14), 0, dp(6));
        c3.addView(or);
        customNum = field();
        customNum.setInputType(InputType.TYPE_CLASS_NUMBER);
        customNum.setHint("কত মিনিট? যেমন ৪৫");
        customNum.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        c3.addView(customNum);
        customNum.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (s.length() > 0) { selected = -1; paintChips(); }
                updateSummary();
            }
        });

        summary = text("", 14, BLUE);
        summary.setTypeface(Typeface.DEFAULT_BOLD);
        summary.setPadding(0, dp(14), 0, 0);
        c3.addView(summary);

        Button start = button("লক চালু করুন", true);
        start.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        start.setOnClickListener(v -> confirmStart());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        sl.topMargin = dp(4);
        root.addView(start, sl);

        paintChips();
        return scroll;
    }

    // ---------- Permissions ----------
    private void refreshPermissions() {
        boolean ov = LockStarter.overlayOn(this);
        overlayStatus.setText(ov ? "✓ চালু আছে — লক চলার সময় পুরো স্ক্রিন কালো থাকবে।"
                : "বন্ধ। নিচের বাটনে চাপ দিয়ে “" + getString(R.string.app_name) + "”-এর জন্য অনুমতিটি চালু করুন।");
        if (ov) paintStatus(overlayStatus, GREEN, GREEN_SOFT);
        else paintStatus(overlayStatus, RED, RED_SOFT);
        overlayButton.setVisibility(ov ? View.GONE : View.VISIBLE);

        if (Guard.SUPPORTED) {
            boolean on = Guard.enabled(this);
            boolean g = on && Guard.active();
            boolean fixing = !g && Guard.repair(this); // one-time computer grant: the app fixes it by itself
            if (fixing) ui.postDelayed(this::refreshPermissions, 1500);
            String auto = Guard.canSelfFix(this) ? "\n✓ স্বয়ংক্রিয় মেরামত চালু — ফোন থামালেও অ্যাপ নিজেই আবার চালু করবে।" : "";
            guardStatus.setText(g ? "✓ চালু আছে — লক চলার সময় উপর থেকে নোটিফিকেশন বা কুইক সেটিংস নামানো যাবে না, স্ট্যাটাস বার ও নিচের বারও কালো থাকবে।" + auto
                    : fixing ? "ফোন সুরক্ষাটি থামিয়ে দিয়েছিল — অ্যাপ নিজেই আবার চালু করছে…"
                    : on ? "চালু দেখাচ্ছে, কিন্তু ফোন সুরক্ষাটি থামিয়ে দিয়েছে। নিচের বাটনে চাপ দিয়ে সুইচটি একবার বন্ধ করে আবার চালু করুন। এটি চালু না হলে লক শুরু হবে না।"
                    : "বন্ধ। এটি চালু না করলে লক শুরু হবে না, কারণ তখন উপর থেকে নোটিফিকেশন প্যানেল নামানো যায়।");
            if (g) paintStatus(guardStatus, GREEN, GREEN_SOFT);
            else paintStatus(guardStatus, AMBER, AMBER_SOFT);
            guardButton.setText(on ? "সুরক্ষা আবার চালু করুন" : "কঠোর সুরক্ষা চালু করুন");
            guardButton.setVisibility(g || fixing ? View.GONE : View.VISIBLE);
        }

        if (Permanent.SUPPORTED && permStatus != null) {
            Permanent.Step st = Permanent.step(this);
            permStatus.setText(st == Permanent.Step.DONE
                    ? "✓ স্থায়ী অনুমতি দেওয়া আছে — ফোন কঠোর সুরক্ষা থামালেও অ্যাপ নিজেই আবার চালু করে। রিস্টার্ট ও আপডেটের পরেও থাকে, আর কখনো Accessibility-তে যেতে হবে না।"
                    : st == Permanent.Step.READY || st == Permanent.Step.NEED_ALLOW
                    ? "Shizuku চালু আছে। নিচের বাটনে চাপ দিন — একবারই।"
                    : Build.VERSION.SDK_INT < 30
                    ? "এই ফোনে (Android ১০ বা পুরোনো) কম্পিউটার ছাড়া এটি করা যায় না। কঠোর সুরক্ষা থেমে গেলে উপরের বাটন দিয়ে আবার চালু করুন।"
                    : "এটি না দিলে ফোন মাঝে মাঝে কঠোর সুরক্ষা থামিয়ে দেয়, তখন আবার Accessibility-তে যেতে হয়। ফোনের ভেতরেই একবার করুন (৫ মিনিট) — এরপর চিরদিন চলবে।");
            if (st == Permanent.Step.DONE) paintStatus(permStatus, GREEN, GREEN_SOFT);
            else paintStatus(permStatus, AMBER, AMBER_SOFT);
            permButton.setVisibility(st == Permanent.Step.DONE || Build.VERSION.SDK_INT < 30 ? View.GONE : View.VISIBLE);
        }

        if (miuiStatus != null) {
            android.content.SharedPreferences sp = getSharedPreferences("setup", MODE_PRIVATE);
            boolean done = sp.getBoolean("miui_auto", false) && sp.getBoolean("miui_other", false);
            miuiStatus.setText(done ? "✓ খোলা হয়েছে। সুইচগুলো চালু আছে কি না একবার দেখে নিন — বন্ধ থাকলে ফোন কঠোর সুরক্ষা থামিয়ে দেয়।"
                    : "এই ফোন অটোস্টার্ট বন্ধ থাকলে কঠোর সুরক্ষা নিজে থেকে থামিয়ে দেয়। নিচের দুটি বাটনে চাপ দিয়ে এই অ্যাপের সুইচগুলো চালু করুন — একবারই করতে হবে।");
            if (done) paintStatus(miuiStatus, GREEN, GREEN_SOFT);
            else paintStatus(miuiStatus, AMBER, AMBER_SOFT);
        }

        PowerManager pm = getSystemService(PowerManager.class);
        boolean free = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        batteryStatus.setText(free ? "✓ ব্যাটারি সীমা বন্ধ — ফোন অ্যাপটিকে মাঝপথে বন্ধ করবে না।"
                : "চালু আছে। কিছু ফোন লম্বা সময়ের লক মাঝপথে বন্ধ করে দিতে পারে, তাই বন্ধ করে দিন।");
        if (free) paintStatus(batteryStatus, GREEN, GREEN_SOFT);
        else paintStatus(batteryStatus, AMBER, AMBER_SOFT);
        batteryButton.setVisibility(free ? View.GONE : View.VISIBLE);
    }

    private static boolean isXiaomi() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco");
    }

    /** Opens a page of Xiaomi's Security app; falls back to this app's info page. */
    private void openMiui(String activity, String pkgExtra) {
        Intent i = new Intent();
        i.setClassName("com.miui.securitycenter", activity);
        if (pkgExtra != null) i.putExtra(pkgExtra, getPackageName());
        try {
            startActivity(i);
            return;
        } catch (RuntimeException ignored) {
        }
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    /** The guard's own switch page when the phone supports it, otherwise the Accessibility list. */
    private void openGuardSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            Intent i = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
            i.putExtra(Intent.EXTRA_COMPONENT_NAME,
                    new android.content.ComponentName(getPackageName(), getPackageName() + ".GuardService").flattenToString());
            try {
                startActivity(i);
                return;
            } catch (RuntimeException ignored) {
            }
        }
        open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    // ---------- One-time permanent permission (Shizuku, no computer) ----------
    private void permanentFlow() {
        Permanent.Step st = Permanent.step(this);
        if (st == Permanent.Step.DONE) { refreshPermissions(); return; }
        if (st == Permanent.Step.READY || st == Permanent.Step.NEED_ALLOW) {
            toast("Shizuku জিজ্ঞেস করলে “Allow all the time” চাপুন");
            permButton.setEnabled(false);
            Permanent.grant(this, (ok, msg) -> {
                permButton.setEnabled(true);
                refreshPermissions();
                ui.postDelayed(this::refreshPermissions, 1500);
                AlertDialog d = new AlertDialog.Builder(this)
                        .setTitle(ok ? "হয়ে গেছে" : "হয়নি")
                        .setMessage(msg)
                        .setPositiveButton("ঠিক আছে", null)
                        .create();
                dialogBlue(d);
                d.show();
            });
            return;
        }
        boolean xiaomi = isXiaomi();
        String steps = "কম্পিউটার ছাড়াই, ফোনের ভেতরেই একবার করতে হবে (প্রায় ৫ মিনিট)। Wi-Fi-তে যুক্ত থাকুন — ইন্টারনেট না থাকলেও চলবে।\n\n"
                + "১. নিচের বাটন থেকে বিনামূল্যের “Shizuku” অ্যাপ ইনস্টল করুন।\n\n"
                + "২. ফোনের Settings → About phone → " + (xiaomi ? "“OS version / MIUI version”" : "“Build number”") + "-এ পরপর ৭ বার চাপুন। “Developer options” চালু হবে।\n\n"
                + "৩. Settings → " + (xiaomi ? "Additional settings → " : "System → ") + "Developer options → “Wireless debugging” চালু করুন।"
                + (xiaomi ? " একই পাতায় “USB debugging (Security settings)”-ও চালু করুন।" : "") + "\n\n"
                + "৪. Shizuku খুলুন → “Pairing” → “Developer options”-এ গিয়ে “Wireless debugging” → “Pair device with pairing code” চাপুন → যে ৬ সংখ্যার কোড দেখাবে, তা Shizuku-র নোটিফিকেশনে লিখুন।\n\n"
                + "৫. Shizuku-তে ফিরে “Start” চাপুন।\n\n"
                + "৬. এখানে ফিরে আবার “স্থায়ী অনুমতি দিন” চাপুন, Shizuku জিজ্ঞেস করলে “Allow all the time”।\n\n"
                + "এরপর অনুমতিটি ফোনে স্থায়ী থাকবে — রিস্টার্ট ও অ্যাপ আপডেটের পরেও। Shizuku মুছে ফেললেও চলবে। শুধু এই অ্যাপ আনইনস্টল করলে আবার করতে হবে।";
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(st == Permanent.Step.NO_SHIZUKU ? "একবারেই স্থায়ী অনুমতি" : "Shizuku চালু করুন")
                .setMessage(st == Permanent.Step.NO_SHIZUKU ? steps
                        : "Shizuku ইনস্টল করা আছে, কিন্তু চালু নেই। ফোন রিস্টার্টের পরে এমন হয় — তবে স্থায়ী অনুমতি একবার দেওয়া হয়ে গেলে আর Shizuku লাগবে না।\n\n" + steps.substring(steps.indexOf("২.")))
                .setNegativeButton("বাতিল", null);
        if (st == Permanent.Step.NO_SHIZUKU) {
            b.setPositiveButton("Shizuku ইনস্টল করুন", (x, y) -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + Permanent.SHIZUKU)));
                } catch (RuntimeException e) {
                    open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + Permanent.SHIZUKU)));
                }
            });
        } else {
            b.setPositiveButton("Shizuku খুলুন", (x, y) -> {
                Intent i = getPackageManager().getLaunchIntentForPackage(Permanent.SHIZUKU);
                if (i != null) open(i);
            });
            b.setNeutralButton("Developer options", (x, y) -> open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));
        }
        AlertDialog d = b.create();
        dialogBlue(d);
        d.show();
    }

    private void showGuardHelp() {
        if (Guard.repair(this)) {
            toast("অ্যাপ নিজেই কঠোর সুরক্ষা চালু করছে…");
            ui.postDelayed(this::refreshPermissions, 1500);
            return;
        }
        boolean stopped = Guard.enabled(this) && !Guard.active();
        String once = Guard.canSelfFix(this) ? "" : "\n\nআর যেন কখনো এটা করতে না হয়: এই পাতার “একবারেই স্থায়ী অনুমতি” অংশটি একবার সেরে নিন — কম্পিউটার লাগে না।";
        String miui = isXiaomi() ? "\n\nআবার যেন না থামায়: এই পাতার “অটোস্টার্ট চালু করুন” বাটন থেকে অ্যাপটির অটোস্টার্ট চালু করুন।" : "";
        if (stopped) {
            AlertDialog d = new AlertDialog.Builder(this)
                    .setTitle("সুরক্ষা আবার চালু করুন")
                    .setMessage("ফোন কঠোর সুরক্ষাটি থামিয়ে দিয়েছে (সাধারণত অ্যাপ আপডেট বা ব্যাটারি সেভারের পরে হয়)।\n\nপরের পাতায় “" + Guard.label(this)
                            + "”-এর সুইচটি একবার বন্ধ করুন, তারপর আবার চালু করুন।" + miui + once)
                    .setNegativeButton("বাতিল", null)
                    .setPositiveButton("সেটিংস খুলুন", (x, y) -> openGuardSettings())
                    .create();
            dialogBlue(d);
            d.show();
            return;
        }
        String extra = Build.VERSION.SDK_INT >= 33
                ? "\n\nসুইচটি ধূসর হয়ে থাকলে বা “Restricted setting” দেখালে: ফোনের Settings → Apps → “" + getString(R.string.app_name) + "” → উপরের ডানে ⋮ → “Allow restricted settings” চাপুন, তারপর আবার এখানে আসুন।"
                : "";
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("কঠোর সুরক্ষা চালু করুন")
                .setMessage("পরের পাতায় “Installed apps / ডাউনলোড করা অ্যাপ” থেকে “" + Guard.label(this)
                        + "” খুলে সুইচটি চালু করুন।\n\nএটি শুধু লক চলার সময় নোটিফিকেশন প্যানেল বন্ধ রাখে; কোনো লেখা পড়ে না, কোথাও কিছু পাঠায় না।" + extra + miui + once)
                .setNegativeButton("বাতিল", null)
                .setPositiveButton("সেটিংস খুলুন", (x, y) -> openGuardSettings())
                .create();
        dialogBlue(d);
        d.show();
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            toast("সেটিংস খোলা যায়নি, ফোনের সেটিংস থেকে খুঁজে নিন");
        }
    }

    // ---------- Emergency key: the user's own PIN, or one the app generates ----------
    private void renderKey() {
        keyBox.removeAllViews();
        TextView info = text("লক চলার সময় শুধু এই কী দিয়েই ফোন খোলা যাবে। নিজের পছন্দের ৪–৮ সংখ্যার পিন দিন, অথবা অ্যাপ দিয়ে একটি ৮ সংখ্যার কী তৈরি করুন। কী মনে রাখুন বা লিখে রাখুন।", 14, MUTED);
        info.setLineSpacing(0, 1.2f);
        keyBox.addView(info);
        TextView st = status();
        if (store.hasKey()) {
            st.setText("✓ ইমার্জেন্সি কী সেট করা আছে");
            paintStatus(st, GREEN, GREEN_SOFT);
        } else {
            st.setText("এখনো কোনো কী সেট করা হয়নি");
            paintStatus(st, RED, RED_SOFT);
        }
        keyBox.addView(st, gap(10));
        Button own = button(store.hasKey() ? "নিজের পিন বদলান" : "নিজের পিন সেট করুন", !store.hasKey());
        own.setOnClickListener(v -> replaceKeyThen(this::askPin));
        keyBox.addView(own, full());
        Button gen = button("অ্যাপ দিয়ে কী তৈরি করুন", false);
        gen.setOnClickListener(v -> replaceKeyThen(() -> showKey(store.generateKey())));
        keyBox.addView(gen, full());
    }

    /** Runs next right away when there is no key yet, otherwise after the user agrees to replace it. */
    private void replaceKeyThen(Runnable next) {
        if (!store.hasKey()) { next.run(); return; }
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("কী বদলাবেন?")
                .setMessage("নতুন কী সেট করলে আগের কী আর কাজ করবে না।")
                .setNegativeButton("বাতিল", null)
                .setPositiveButton("হ্যাঁ, বদলান", (x, y) -> next.run())
                .create();
        dialogBlue(d);
        d.show();
    }

    /** The user types their own PIN twice. */
    private void askPin() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(24), dp(8), dp(24), 0);
        EditText p1 = field();
        p1.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        p1.setHint("নতুন পিন (৪–৮ সংখ্যা)");
        p1.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LockStore.KEY_LEN)});
        f.addView(p1);
        EditText p2 = field();
        p2.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        p2.setHint("আবার একই পিন দিন");
        p2.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LockStore.KEY_LEN)});
        f.addView(p2, gap(10));
        TextView err = text("", 13, RED);
        err.setPadding(0, dp(8), 0, 0);
        f.addView(err);
        TextView note = text("পিন ভুলে গেলে লক চলার সময় ফোন রিস্টার্ট দিন — লক খুলে যাবে।", 13, MUTED);
        note.setPadding(0, dp(8), 0, 0);
        f.addView(note);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("নিজের পিন সেট করুন")
                .setView(f)
                .setNegativeButton("বাতিল", null)
                .setPositiveButton("সেভ করুন", null)
                .create();
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
            Button ok = d.getButton(AlertDialog.BUTTON_POSITIVE);
            ok.setTextColor(BLUE);
            ok.setOnClickListener(v -> {
                String a = LockStore.asciiDigits(p1.getText().toString());
                String b2 = LockStore.asciiDigits(p2.getText().toString());
                if (a == null || a.length() < LockStore.MIN_PIN || a.length() > LockStore.KEY_LEN) {
                    err.setText("পিন ৪ থেকে ৮টি সংখ্যার হতে হবে");
                } else if (!a.equals(b2)) {
                    err.setText("দুটি পিন মেলেনি, আবার দিন");
                } else if (store.setPin(a)) {
                    d.dismiss();
                    toast("পিন সেভ হয়েছে");
                    renderKey();
                }
            });
        });
        d.show();
    }

    /** Shows a freshly generated key once, large, so it can be photographed or written down. */
    private void showKey(String key) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(24), dp(8), dp(24), 0);
        TextView big = text(grouped(LockHost.toBn(key)), 34, BLUE);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setGravity(Gravity.CENTER);
        big.setPadding(dp(12), dp(18), dp(12), dp(18));
        big.setBackground(round(BLUE_SOFT, 14, 0, 0));
        big.setContentDescription("KEY:" + key);
        f.addView(big);
        TextView t = text("এই কী-টি এখনই ছবি তুলে বা কাগজে লিখে রাখুন। এই পাতা বন্ধ করলে কী আর কোথাও দেখা যাবে না।\n\nকী হারিয়ে গেলে লক চলার সময় ফোন রিস্টার্ট দিন — লক খুলে যাবে। পরে অ্যাপ থেকে নতুন কী তৈরি করে নিন।", 14, INK);
        t.setLineSpacing(0, 1.25f);
        t.setPadding(0, dp(16), 0, 0);
        f.addView(t);
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("আপনার ইমার্জেন্সি কী")
                .setView(f)
                .setCancelable(false)
                .setPositiveButton("লিখে রেখেছি", (x, y) -> renderKey())
                .create();
        dialogBlue(d);
        d.show();
    }

    private static String grouped(String s) {
        int h = s.length() / 2;
        return s.substring(0, h) + " " + s.substring(h);
    }

    // ---------- Time ----------
    private long chosenMs() {
        String n = customNum.getText().toString().trim();
        if (!n.isEmpty()) {
            try {
                long v = Long.parseLong(n);
                return v <= 0 ? 0 : v * MIN;
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return selected >= 0 ? CHIP_MS[selected] : 0;
    }

    private void updateSummary() {
        if (summary == null) return;
        long ms = chosenMs();
        if (ms <= 0) { summary.setText("একটি সময় বাছাই করুন"); return; }
        if (ms > MAX_CUSTOM_MIN * MIN) { summary.setText("সর্বোচ্চ ১৪৪০ মিনিট (২৪ ঘণ্টা) দেওয়া যায়"); return; }
        summary.setText("লক থাকবে: " + endText(System.currentTimeMillis() + ms) + " পর্যন্ত");
    }

    private void paintChips() {
        for (int i = 0; i < chips.size(); i++) style(chips.get(i), i == selected);
    }

    private void confirmStart() {
        if (!LockStarter.overlayOn(this)) {
            toast("আগে “অন্য অ্যাপের উপরে দেখানো” অনুমতি চালু করুন");
            refreshPermissions();
            return;
        }
        if (!store.hasKey()) { toast("আগে ইমার্জেন্সি কী সেট করুন"); return; }
        long ms = chosenMs();
        if (ms <= 0) { toast("একটি সময় বাছাই করুন"); return; }
        if (ms > MAX_CUSTOM_MIN * MIN) { toast("সর্বোচ্চ ১৪৪০ মিনিট দেওয়া যায়"); return; }
        store.setMessage(messageField.getText().toString());
        long end = System.currentTimeMillis() + ms;
        if (Guard.SUPPORTED && !(Guard.enabled(this) && Guard.active()) && startRetries < 4 && Guard.repair(this)) {
            // permanent permission: the app switches its stopped guard back on, then starts the lock
            startRetries++;
            toast("কঠোর সুরক্ষা আবার চালু হচ্ছে…");
            ui.postDelayed(this::confirmStart, 1200);
            return;
        }
        startRetries = 0;
        if (Guard.SUPPORTED && !(Guard.enabled(this) && Guard.active())) {
            // Strict build: never start a lock that the panel could be pulled down over.
            toast("আগে “কঠোর সুরক্ষা” চালু করুন — না হলে উপর থেকে টেনে নামানো যায়");
            refreshPermissions();
            showGuardHelp();
            return;
        }
        String guardNote = "";
        AlertDialog dd = new AlertDialog.Builder(this)
                .setTitle("লক চালু করবেন?")
                .setMessage(endText(end) + " পর্যন্ত ফোনের স্ক্রিন কালো থাকবে, কিছুই কাজ করবে না।\n\nআগে খুলতে হলে উপরের ডানে গিয়ার আইকনে চাপ দিয়ে ইমার্জেন্সি কী দিন। কী হারালে ফোন রিস্টার্ট দিন।" + guardNote)
                .setNegativeButton("বাতিল", null)
                .setPositiveButton("চালু করুন", (x, y) -> {
                    if (!LockStarter.start(this, System.currentTimeMillis() + ms)) {
                        toast("আগে অনুমতি চালু করুন");
                        refreshPermissions();
                    }
                })
                .create();
        dialogBlue(dd);
        dd.show();
    }

    private String endText(long t) {
        String s = new SimpleDateFormat("d MMMM, h:mm a", new Locale("bn", "BD")).format(new Date(t));
        return LockHost.toBn(s);
    }

    private TextView bold(String s) {
        TextView t = text(s, 15, INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    // ---------- Small UI helpers ----------
    private int sectionNo = 0;

    /** A white card with a thin grey border and a numbered blue badge before its title. */
    private LinearLayout card(LinearLayout root, String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(18));
        c.setBackground(round(Color.WHITE, 16, 1, LINE));

        // "১. অনুমতি" -> badge "১" + title "অনুমতি"
        String num = String.valueOf(++sectionNo), name = title;
        int dot = title.indexOf(". ");
        if (dot > 0) { num = title.substring(0, dot); name = title.substring(dot + 2); }
        LinearLayout row = hrow();
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = text(num, 14, BLUE);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        n.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(BLUE_SOFT);
        n.setBackground(circle);
        row.addView(n, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView t = text(name, 17, INK);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(12), 0, 0, 0);
        row.addView(t);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.bottomMargin = dp(12);
        c.addView(row, rl);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        root.addView(c, lp);
        return c;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    /** A soft coloured note, used for permission and PIN status. */
    private TextView status() {
        TextView t = text("", 14, INK);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        return t;
    }

    private void paintStatus(TextView t, int fg, int bg) {
        t.setTextColor(fg);
        t.setBackground(round(bg, 10, 0, 0));
    }

    private Button button(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setStateListAnimator(null); // flat, no grey shadow
        b.setElevation(0);
        style(b, primary);
        return b;
    }

    /** Filled blue for the main action / chosen chip, white with a blue outline otherwise. */
    private void style(Button b, boolean on) {
        GradientDrawable bg = on ? round(BLUE, 12, 0, 0) : round(Color.WHITE, 12, 1, BLUE);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(on ? 0x33FFFFFF : BLUE_PRESSED), bg, null));
        b.setTextColor(on ? Color.WHITE : BLUE);
    }

    private GradientDrawable round(int fill, int radiusDp, int strokeDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }

    /** Text box with a light border that turns blue while typing. */
    private EditText field() {
        EditText e = new EditText(this);
        e.setTextColor(INK);
        e.setHintTextColor(HINT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, round(Color.WHITE, 10, 2, BLUE));
        s.addState(new int[]{}, round(Color.WHITE, 10, 1, LINE));
        e.setBackground(s);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        return e;
    }

    private void dialogBlue(AlertDialog d) {
        d.setOnShowListener(x -> {
            d.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(BLUE);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
        });
    }

    private LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private LinearLayout hrow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private LinearLayout.LayoutParams full() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(12);
        return lp;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
