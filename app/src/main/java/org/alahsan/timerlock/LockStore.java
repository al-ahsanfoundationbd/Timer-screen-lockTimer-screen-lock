package org.alahsan.timerlock;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Saved state: the emergency key (salted hash only — either the user's own PIN or a key the
 * app generates and shows once), the lock message and when the lock ends. A lock lasts only until the phone
 * restarts, so restarting the phone always unlocks it.
 */
final class LockStore {
    static final int KEY_LEN = 8;
    static final int MIN_PIN = 4;
    static final int MAX_FAILS = 5;
    static final long WAIT_MS = 30_000L;
    static final int MAX_MESSAGE = 200;
    static final String DEFAULT_MESSAGE = "এখন আপনার ফোন টেপার সময় নয়";

    private final Context app;
    private final SharedPreferences p;

    LockStore(Context c) {
        app = c.getApplicationContext();
        p = app.getSharedPreferences("lock", Context.MODE_PRIVATE);
    }

    boolean hasKey() { return p.contains("key_hash"); }

    /** Generates a new random emergency key, saves only its hash and returns the key to show once. */
    synchronized String generateKey() {
        SecureRandom r = new SecureRandom();
        StringBuilder k = new StringBuilder();
        for (int i = 0; i < KEY_LEN; i++) k.append((char) ('0' + r.nextInt(10)));
        byte[] salt = new byte[16];
        r.nextBytes(salt);
        String s = hex(salt);
        p.edit().putString("key_salt", s).putString("key_hash", hash(s, k.toString())).commit();
        return k.toString();
    }

    /** Saves the user's own PIN (4–8 digits, Bengali digits allowed). @return false when it is not valid. */
    synchronized boolean setPin(String pin) {
        String k = asciiDigits(pin);
        if (k == null || k.length() < MIN_PIN || k.length() > KEY_LEN) return false;
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String s = hex(salt);
        p.edit().putString("key_salt", s).putString("key_hash", hash(s, k)).commit();
        return true;
    }

    /** "১২৩৪" or "1234" -> "1234"; null when anything other than digits is present. */
    static String asciiDigits(String in) {
        if (in == null) return null;
        StringBuilder b = new StringBuilder();
        for (char ch : in.trim().toCharArray()) {
            if (ch >= '0' && ch <= '9') b.append(ch);
            else if (ch >= '০' && ch <= '৯') b.append((char) ('0' + (ch - '০')));
            else return null;
        }
        return b.toString();
    }

    boolean checkKey(String key) {
        String h = p.getString("key_hash", null);
        if (h == null || key == null) return false;
        String s = p.getString("key_salt", "");
        return MessageDigest.isEqual(h.getBytes(StandardCharsets.UTF_8), hash(s, key).getBytes(StandardCharsets.UTF_8));
    }

    String message() {
        String m = p.getString("message", DEFAULT_MESSAGE);
        return m == null || m.trim().isEmpty() ? DEFAULT_MESSAGE : m;
    }

    void setMessage(String m) {
        String t = m == null ? "" : m.trim();
        if (t.length() > MAX_MESSAGE) t = t.substring(0, MAX_MESSAGE);
        p.edit().putString("message", t).commit();
    }

    long endAt() { return p.getLong("end_at", 0L); }

    /** Locked while time is left and the phone has not restarted since the lock began. */
    boolean isLocked() {
        if (endAt() <= System.currentTimeMillis()) return false;
        int startedOnBoot = p.getInt("boot", -1);
        int bootNow = bootCount(app);
        return startedOnBoot == -1 || bootNow == -1 || startedOnBoot == bootNow;
    }

    void startLock(long endAt) {
        p.edit().putLong("end_at", endAt).putInt("boot", bootCount(app))
                .putInt("fails", 0).putLong("wait_until", 0L).commit();
        LockBus.changed();
    }

    void clearLock() {
        p.edit().remove("end_at").remove("boot").putInt("fails", 0).putLong("wait_until", 0L).commit();
        LockBus.changed();
    }

    /** How many times the phone has started; changes on every restart. -1 when the phone does not report it. */
    static int bootCount(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    int fails() { return p.getInt("fails", 0); }

    long waitUntil() { return p.getLong("wait_until", 0L); }

    /** Counts a wrong key; after MAX_FAILS wrong tries the keypad waits WAIT_MS. */
    void recordFail() {
        int f = fails() + 1;
        SharedPreferences.Editor e = p.edit();
        if (f >= MAX_FAILS) {
            e.putInt("fails", 0).putLong("wait_until", System.currentTimeMillis() + WAIT_MS);
        } else {
            e.putInt("fails", f);
        }
        e.commit();
    }

    private static String hash(String salt, String key) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            return hex(d.digest((salt + ":" + key).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
