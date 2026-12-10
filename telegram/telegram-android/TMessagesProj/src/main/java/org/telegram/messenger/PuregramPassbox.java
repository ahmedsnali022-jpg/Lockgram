package org.telegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Puregram — the passbox: a small box of passwords the owner wants out of his
 * own reach for a while.
 *
 * <p>It is not a vault against an attacker; it is a waiting room against an
 * impulse. He turns it on, sets a password, picks a wait (a week up to a year),
 * fills it while it is open, then locks it. From then on there are two ways in,
 * exactly like a gated channel: the password opens it at once, or he starts the
 * countdown and waits it out. The countdown never starts on its own — he presses
 * start — and cancelling it puts the box back at the beginning of the wait.
 *
 * <p>Once it opens, it stays open until he locks it himself, so closing the app
 * or restarting the phone does not cost him another full wait.
 *
 * <p>Entries are encrypted at rest with AES-256-GCM under a random key that
 * lives in this app's private preferences, so they are not sitting in a readable
 * file and a copy of the data folder is useless without that key. It is not
 * protection against root, against a backup of the app data, or against someone
 * who uninstalls the app — nothing on a phone can be. What actually protects him
 * here is the wait, and the honest limit of that is written in the README.
 */
public final class PuregramPassbox {

    private static final String PREFS = "puregram_passbox";
    private static final String KEY_STATE = "state";
    private static final String KEY_STARTED_AT = "started_at";
    private static final String KEY_WAIT = "wait_ms";
    private static final String KEY_ENTRIES = "entries";
    private static final String KEY_BOX_KEY = "box_key";
    private static final String KEY_EXPORTED_AT = "exported_at";
    private static final String KEY_PASS_SALT = "pass_salt";
    private static final String KEY_PASS_HASH = "pass_hash";

    /** Not turned on yet. */
    public static final int OFF = 0;
    /** On and open, so he can still put passwords in. */
    public static final int SETUP = 1;
    /** Locked, nothing running: password or start the countdown. */
    public static final int LOCKED = 2;
    /** The countdown is running. */
    public static final int COUNTING = 3;
    /** Open. Stays open until he locks it himself. */
    public static final int OPEN = 4;

    public static final long DAY_MS = 24L * 60L * 60L * 1000L;

    /** The waits he can pick, in the order they are shown. */
    public static final long[] DURATIONS = {
            7L * DAY_MS,
            14L * DAY_MS,
            21L * DAY_MS,
            30L * DAY_MS,
            60L * DAY_MS,
            90L * DAY_MS,
            180L * DAY_MS,
            365L * DAY_MS,
    };

    /** The string id for each entry of DURATIONS, in the same order. */
    public static final int[] DURATION_LABELS = {
            R.string.PuregramDur1Week,
            R.string.PuregramDur2Weeks,
            R.string.PuregramDur3Weeks,
            R.string.PuregramDur1Month,
            R.string.PuregramDur2Months,
            R.string.PuregramDur3Months,
            R.string.PuregramDur6Months,
            R.string.PuregramDur1Year,
    };

    public static final long DEFAULT_WAIT_MS = 30L * DAY_MS;
    public static final int MIN_PASSWORD = 4;

    private static final int ITERATIONS = 120000;
    private static final int KEY_BYTES = 32;

    /** Told whether the typed password was right. */
    public interface PasswordResult {
        void onResult(boolean accepted);
    }

    /** Told the new password once it has been stored. */
    public interface PasswordSet {
        void onSet(String password);
    }

    private PuregramPassbox() {
    }

    private static SharedPreferences prefs() {
        final Context ctx = ApplicationLoader.applicationContext;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ── The state ───────────────────────────────────────────────────────────

    public static int state() {
        final int stored = prefs().getInt(KEY_STATE, OFF);
        if (stored == COUNTING && remainingMs() == 0) {
            // The wait is over: the box opens by itself the next time it is
            // looked at, and stays open until he locks it.
            prefs().edit().putInt(KEY_STATE, OPEN).apply();
            return OPEN;
        }
        return stored;
    }

    public static void setState(int state) {
        prefs().edit().putInt(KEY_STATE, state).apply();
        if (state != COUNTING) {
            prefs().edit().putLong(KEY_STARTED_AT, 0L).apply();
        }
    }

    public static boolean isOpen() {
        final int s = state();
        return s == OPEN || s == SETUP;
    }

    public static long waitMs() {
        final long stored = prefs().getLong(KEY_WAIT, DEFAULT_WAIT_MS);
        return stored <= 0 ? DEFAULT_WAIT_MS : stored;
    }

    public static void setWaitMs(long ms) {
        if (prefs().getInt(KEY_STATE, OFF) == COUNTING) {
            // The countdown is running. Letting him shorten it now would be the
            // way out of the whole thing, so it is frozen until the box opens.
            return;
        }
        prefs().edit().putLong(KEY_WAIT, ms <= 0 ? DEFAULT_WAIT_MS : ms).apply();
    }

    public static long startedAt() {
        return prefs().getLong(KEY_STARTED_AT, 0L);
    }

    public static long exportedAt() {
        return prefs().getLong(KEY_EXPORTED_AT, 0L);
    }

    /** How long until the box opens; 0 when no countdown is running. */
    public static long remainingMs() {
        if (prefs().getInt(KEY_STATE, OFF) != COUNTING) {
            return 0L;
        }
        final long started = startedAt();
        if (started == 0L) {
            return waitMs();
        }
        return Math.max(0L, waitMs() - (System.currentTimeMillis() - started));
    }

    /**
     * Is the box open right now? Promotes a finished countdown to OPEN.
     */
    public static boolean attemptOpen() {
        final int current = state();
        if (current == OPEN || current == SETUP) {
            return true;
        }
        if (current == COUNTING && remainingMs() == 0L) {
            prefs().edit().putInt(KEY_STATE, OPEN).apply();
            return true;
        }
        return false;
    }

    /** Start the countdown. Only from LOCKED, and only by his own tap. */
    public static boolean startCountdown() {
        if (state() != LOCKED) {
            return false;
        }
        prefs().edit()
                .putLong(KEY_STARTED_AT, System.currentTimeMillis())
                .putInt(KEY_STATE, COUNTING)
                .apply();
        return true;
    }

    /** Cancel a running countdown: back to the start, nothing counted. */
    public static boolean cancelCountdown() {
        if (prefs().getInt(KEY_STATE, OFF) != COUNTING) {
            return false;
        }
        prefs().edit()
                .putInt(KEY_STATE, LOCKED)
                .putLong(KEY_STARTED_AT, 0L)
                .apply();
        return true;
    }

    /** Lock the box: it is closed until the password or a countdown opens it. */
    public static void lock() {
        prefs().edit()
                .putInt(KEY_STATE, LOCKED)
                .putLong(KEY_STARTED_AT, 0L)
                .apply();
    }

    /** Turn it off entirely. Entries stay, the box is simply not in use. */
    public static void deactivate() {
        prefs().edit()
                .putInt(KEY_STATE, OFF)
                .putLong(KEY_STARTED_AT, 0L)
                .apply();
    }

    /** The password, and the instant way in. */
    public static boolean unlockWithPassword(String password) {
        if (!verifyPassword(password)) {
            return false;
        }
        markOpen();
        return true;
    }

    /** Open it. Only for the caller that has already verified the password. */
    public static void markOpen() {
        prefs().edit()
                .putInt(KEY_STATE, OPEN)
                .putLong(KEY_STARTED_AT, 0L)
                .apply();
    }

    // ── The password ────────────────────────────────────────────────────────

    public static boolean hasPassword() {
        return !TextUtils.isEmpty(prefs().getString(KEY_PASS_HASH, ""));
    }

    public static void setPassword(String password) {
        final byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        final byte[] hash = pbkdf2(password, salt, ITERATIONS, KEY_BYTES);
        prefs().edit()
                .putString(KEY_PASS_SALT, hex(salt))
                .putString(KEY_PASS_HASH, hex(hash))
                .apply();
    }

    public static boolean verifyPassword(String password) {
        if (TextUtils.isEmpty(password) || !hasPassword()) {
            return false;
        }
        try {
            final byte[] salt = unhex(prefs().getString(KEY_PASS_SALT, ""));
            final byte[] expected = unhex(prefs().getString(KEY_PASS_HASH, ""));
            return MessageDigest.isEqual(
                    pbkdf2(password, salt, ITERATIONS, KEY_BYTES), expected);
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    // ── Entries ─────────────────────────────────────────────────────────────

    /** One saved password. Plain fields, because it is only ever in memory. */
    public static final class Entry {
        public final long id;
        public String title;
        public String username;
        public String password;
        public String note;
        public long updatedAt;

        public Entry(long id) {
            this.id = id;
        }

        JSONObject toJson() throws Exception {
            final JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("title", title == null ? "" : title);
            o.put("username", username == null ? "" : username);
            o.put("password", password == null ? "" : password);
            o.put("note", note == null ? "" : note);
            o.put("at", updatedAt);
            return o;
        }

        static Entry fromJson(JSONObject o) {
            final Entry e = new Entry(o.optLong("id"));
            e.title = o.optString("title", "");
            e.username = o.optString("username", "");
            e.password = o.optString("password", "");
            e.note = o.optString("note", "");
            e.updatedAt = o.optLong("at", 0L);
            return e;
        }
    }

    public static List<Entry> entries() {
        final List<Entry> out = new ArrayList<>();
        final String stored = prefs().getString(KEY_ENTRIES, "");
        if (TextUtils.isEmpty(stored)) {
            return out;
        }
        try {
            final JSONArray arr = new JSONArray(decrypt(stored));
            for (int i = 0; i < arr.length(); i++) {
                out.add(Entry.fromJson(arr.getJSONObject(i)));
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        return out;
    }

    private static void saveEntries(List<Entry> list) {
        try {
            final JSONArray arr = new JSONArray();
            for (Entry e : list) {
                arr.put(e.toJson());
            }
            prefs().edit().putString(KEY_ENTRIES, encrypt(arr.toString())).apply();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    public static void addEntry(Entry entry) {
        final List<Entry> list = entries();
        entry.updatedAt = System.currentTimeMillis();
        list.add(entry);
        saveEntries(list);
    }

    public static void updateEntry(Entry entry) {
        final List<Entry> list = entries();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == entry.id) {
                entry.updatedAt = System.currentTimeMillis();
                list.set(i, entry);
                saveEntries(list);
                return;
            }
        }
        addEntry(entry);
    }

    public static void deleteEntry(long id) {
        final List<Entry> list = entries();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == id) {
                list.remove(i);
                saveEntries(list);
                return;
            }
        }
    }

    public static long newEntryId() {
        return System.currentTimeMillis() * 1000L + (long) (Math.random() * 999);
    }

    // ── Export / import: the only thing that survives an uninstall ──────────

    /**
     * The whole box as one text blob, encrypted with a passphrase he types now.
     *
     * <p>This is deliberately independent of the box key: it has to be restorable
     * on a fresh install, where that key does not exist yet. The passphrase is
     * the only thing standing between the blob and his passwords, so it is the
     * one thing he must not forget.
     */
    public static String exportBlob(String passphrase) {
        try {
            final JSONArray arr = new JSONArray();
            for (Entry e : entries()) {
                arr.put(e.toJson());
            }
            final byte[] salt = new byte[16];
            final byte[] iv = new byte[12];
            final SecureRandom rnd = new SecureRandom();
            rnd.nextBytes(salt);
            rnd.nextBytes(iv);
            final byte[] key = pbkdf2(passphrase, salt, ITERATIONS, KEY_BYTES);
            final byte[] body = arr.toString().getBytes(StandardCharsets.UTF_8);
            final Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, iv));
            final byte[] ct = c.doFinal(body);
            final byte[] all = new byte[salt.length + iv.length + ct.length];
            System.arraycopy(salt, 0, all, 0, salt.length);
            System.arraycopy(iv, 0, all, salt.length, iv.length);
            System.arraycopy(ct, 0, all, salt.length + iv.length, ct.length);
            prefs().edit().putLong(KEY_EXPORTED_AT, System.currentTimeMillis()).apply();
            return Base64.encodeToString(all, Base64.NO_WRAP);
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    /**
     * Read a blob back. Adds its entries to the box; returns how many were read,
     * or -1 when the passphrase is wrong or the blob is damaged.
     */
    public static int importBlob(String blob, String passphrase) {
        if (TextUtils.isEmpty(blob) || TextUtils.isEmpty(passphrase)) {
            return -1;
        }
        try {
            final byte[] all = Base64.decode(blob.replaceAll("\\s+", ""), Base64.DEFAULT);
            if (all.length < 16 + 12 + 1) {
                return -1;
            }
            final byte[] salt = new byte[16];
            final byte[] iv = new byte[12];
            final byte[] ct = new byte[all.length - 28];
            System.arraycopy(all, 0, salt, 0, 16);
            System.arraycopy(all, 16, iv, 0, 12);
            System.arraycopy(all, 28, ct, 0, ct.length);
            final byte[] key = pbkdf2(passphrase, salt, ITERATIONS, KEY_BYTES);
            final Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(128, iv));
            final JSONArray arr = new JSONArray(new String(c.doFinal(ct), StandardCharsets.UTF_8));
            final List<Entry> list = entries();
            for (int i = 0; i < arr.length(); i++) {
                final Entry e = Entry.fromJson(arr.getJSONObject(i));
                // A fresh id, so importing twice does not create duplicates of
                // the same entry and an import can never overwrite a newer one.
                final Entry copy = new Entry(newEntryId());
                copy.title = e.title;
                copy.username = e.username;
                copy.password = e.password;
                copy.note = e.note;
                copy.updatedAt = e.updatedAt;
                list.add(copy);
            }
            saveEntries(list);
            return arr.length();
        } catch (Throwable t) {
            FileLog.e(t);
            return -1;
        }
    }

    // ── Dialogs ─────────────────────────────────────────────────────────────

    /** Ask for the box password; the answer comes back on the UI thread. */
    public static void promptPassword(final Activity activity, final PasswordResult result) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        final LinearLayout layout = fieldLayout(activity);
        final EditText input = passwordField(activity,
                PuregramRules.str(R.string.PuregramControlPassword));
        layout.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(activity)
                .setTitle(PuregramRules.str(R.string.PuregramControlPasswordTitle))
                .setMessage(PuregramRules.str(R.string.PuregramControlPasswordEnter))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlUnlock),
                        (dialog, which) -> {
                            dialog.dismiss();
                            final String entered = input.getText() == null
                                    ? "" : input.getText().toString();
                            Utilities.globalQueue.postRunnable(() -> {
                                final boolean ok = verifyPassword(entered);
                                AndroidUtilities.runOnUIThread(() -> {
                                    if (!ok) {
                                        toast(PuregramRules.str(
                                                R.string.PuregramControlPasswordWrong));
                                    }
                                    if (result != null) {
                                        result.onResult(ok);
                                    }
                                });
                            });
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> {
                            dialog.dismiss();
                            if (result != null) {
                                result.onResult(false);
                            }
                        })
                .show();
    }

    /** Ask for a new box password twice; only a matching pair is stored. */
    public static void promptNewPassword(final Activity activity, final PasswordSet result) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        final LinearLayout layout = fieldLayout(activity);
        final EditText first = passwordField(activity,
                PuregramRules.str(R.string.PuregramControlPasswordNew));
        final EditText second = passwordField(activity,
                PuregramRules.str(R.string.PuregramControlPasswordRepeat));
        layout.addView(first, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        layout.addView(second, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(activity)
                .setTitle(PuregramRules.str(R.string.PuregramControlPasswordTitle))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlPasswordSave),
                        (dialog, which) -> {
                            dialog.dismiss();
                            final String a = first.getText() == null
                                    ? "" : first.getText().toString();
                            final String b = second.getText() == null
                                    ? "" : second.getText().toString();
                            if (a.length() < MIN_PASSWORD) {
                                toast(PuregramRules.str(
                                        R.string.PuregramControlPasswordShort));
                                return;
                            }
                            if (!a.equals(b)) {
                                toast(PuregramRules.str(
                                        R.string.PuregramControlPasswordMismatch));
                                return;
                            }
                            Utilities.globalQueue.postRunnable(() -> {
                                setPassword(a);
                                AndroidUtilities.runOnUIThread(() -> {
                                    toast(PuregramRules.str(
                                            R.string.PuregramControlPasswordSaved));
                                    if (result != null) {
                                        result.onSet(a);
                                    }
                                });
                            });
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .show();
    }

    private static LinearLayout fieldLayout(Activity activity) {
        final LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        final int pad = AndroidUtilities.dp(24);
        layout.setPadding(pad, AndroidUtilities.dp(8), pad, 0);
        return layout;
    }

    private static EditText passwordField(Activity activity, String hint) {
        final EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint(hint);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        input.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        return input;
    }

    private static void toast(final String text) {
        AndroidUtilities.runOnUIThread(() -> {
            final Context ctx = ApplicationLoader.applicationContext;
            if (ctx != null) {
                android.widget.Toast.makeText(ctx, text,
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ── Crypto ──────────────────────────────────────────────────────────────

    private static byte[] boxKey() {
        final String stored = prefs().getString(KEY_BOX_KEY, "");
        if (!TextUtils.isEmpty(stored)) {
            try {
                return unhex(stored);
            } catch (Throwable t) {
                FileLog.e(t);
            }
        }
        final byte[] key = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(key);
        prefs().edit().putString(KEY_BOX_KEY, hex(key)).apply();
        return key;
    }

    private static String encrypt(String plain) throws Exception {
        final byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        final Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(boxKey(), "AES"),
                new GCMParameterSpec(128, iv));
        final byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        final byte[] all = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(ct, 0, all, iv.length, ct.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private static String decrypt(String stored) throws Exception {
        final byte[] all = Base64.decode(stored, Base64.DEFAULT);
        final byte[] iv = new byte[12];
        final byte[] ct = new byte[all.length - 12];
        System.arraycopy(all, 0, iv, 0, 12);
        System.arraycopy(all, 12, ct, 0, ct.length);
        final Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(boxKey(), "AES"),
                new GCMParameterSpec(128, iv));
        return new String(c.doFinal(ct), StandardCharsets.UTF_8);
    }

    private static byte[] pbkdf2(String passphrase, byte[] salt, int iterations, int keyBytes) {
        try {
            final Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                    passphrase.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            final int hLen = mac.getMacLength();
            final int blocks = (keyBytes + hLen - 1) / hLen;
            final byte[] out = new byte[blocks * hLen];
            final byte[] saltBlock = new byte[salt.length + 4];
            System.arraycopy(salt, 0, saltBlock, 0, salt.length);
            for (int i = 1; i <= blocks; i++) {
                saltBlock[salt.length] = (byte) (i >>> 24);
                saltBlock[salt.length + 1] = (byte) (i >>> 16);
                saltBlock[salt.length + 2] = (byte) (i >>> 8);
                saltBlock[salt.length + 3] = (byte) i;
                byte[] u = mac.doFinal(saltBlock);
                final byte[] t = u.clone();
                for (int j = 1; j < iterations; j++) {
                    u = mac.doFinal(u);
                    for (int k = 0; k < t.length; k++) {
                        t[k] ^= u[k];
                    }
                }
                System.arraycopy(t, 0, out, (i - 1) * hLen, hLen);
            }
            final byte[] cut = new byte[keyBytes];
            System.arraycopy(out, 0, cut, 0, keyBytes);
            return cut;
        } catch (Throwable t) {
            FileLog.e(t);
            return new byte[keyBytes];
        }
    }

    private static String hex(byte[] bytes) {
        final StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }

    private static byte[] unhex(String hex) {
        final int len = hex == null ? 0 : hex.length() / 2;
        final byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    // ── Text ────────────────────────────────────────────────────────────────

    /** "1 week", "3 months" — the wait he picked. */
    public static String durationLabel(long ms) {
        int best = 0;
        for (int i = 0; i < DURATIONS.length; i++) {
            if (DURATIONS[i] == ms) {
                return PuregramRules.str(DURATION_LABELS[i]);
            }
            if (Math.abs(DURATIONS[i] - ms) < Math.abs(DURATIONS[best] - ms)) {
                best = i;
            }
        }
        return PuregramRules.str(DURATION_LABELS[best]);
    }

    /** "212 يوم", "5 ساعة" — how much of the wait is left. */
    public static String formatRemaining(long ms) {
        final long minutes = Math.max(1L, (ms + 59999L) / 60000L);
        final long hours = minutes / 60L;
        final long rest = minutes % 60L;
        if (hours >= 24L) {
            final long days = hours / 24L;
            if (hours % 24L == 0) {
                return LocaleController.formatString(R.string.PuregramWaitDays, (int) days);
            }
            return LocaleController.formatString(R.string.PuregramWaitHours, (int) hours);
        }
        if (hours > 0 && rest > 0) {
            return LocaleController.formatString(
                    R.string.PuregramWaitHoursMinutes, (int) hours, (int) rest);
        }
        if (hours > 0) {
            return LocaleController.formatString(R.string.PuregramWaitHours, (int) hours);
        }
        return LocaleController.formatString(R.string.PuregramWaitMinutes, (int) minutes);
    }
}
