package org.telegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Puregram — parental control: the switch, the password, the wait and the word
 * list. Everything here is local to this phone (SharedPreferences), because it
 * is a promise the owner makes to himself, not something a server needs to know.
 *
 * <p>The lock is off on a fresh install: Puregram behaves like stock Telegram
 * until it is turned on. With it on, a channel, group or bot opens only when the
 * password is typed, or after the wait has run out. A chat whose title matches a
 * word in the list is blocked for good the moment it is opened, with no dialog.
 *
 * <p>The password is stored as a salted PBKDF2-HMAC-SHA256 hash, never as text.
 * PBKDF2 is written out by hand because the platform provider only offers
 * HMAC-SHA256 PBKDF2 from API 26 and this app supports API 21.
 */
public final class PuregramLock {

    private static final String PREFS = "puregram_lock";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_SALT = "pass_salt";
    private static final String KEY_HASH = "pass_hash";
    private static final String KEY_SAFE_MODE = "safe_mode";
    private static final String KEY_SAFE_OFF_REQUESTED = "safe_off_requested";
    private static final String KEY_TIMER_MODE = "timer_mode";
    private static final String KEY_TIMER_ON_REQUESTED = "timer_on_requested";
    private static final String KEY_CHILD_MODE = "child_mode";
    private static final String KEY_CHILD_OFF_REQUESTED = "child_off_requested";
    public static final int SAFE_OFF_STARTED = 0, SAFE_OFF_WAITING = 1, SAFE_OFF_DONE = 2;
    private static final String KEY_WAIT = "wait_ms";
    private static final String KEY_WORDS = "words";
    private static final String KEY_UNLOCKED = "unlocked";
    private static final String KEY_EXCLUDED = "excluded";
    private static final String KEY_ADULT = "adult_filter";
    private static final String KEY_ADULT_WARNED = "adult_warned";
    private static final String KEY_ADULT_EXCLUDED = "adult_excluded";

    public static final long WEEK_MS = 7L * 24L * 60L * 60L * 1000L;
    /** Used until the owner picks one in the parental control screen. */
    public static final long DEFAULT_WAIT_MS = WEEK_MS;
    public static final long MIN_PASSWORD = 4;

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

    private PuregramLock() {
    }

    private static SharedPreferences prefs() {
        final Context ctx = ApplicationLoader.applicationContext;
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ── The switch ──────────────────────────────────────────────────────────

    public static boolean isEnabled() {
        return prefs().getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(boolean on) {
        prefs().edit().putBoolean(KEY_ENABLED, on).apply();
    }

    public static boolean hidesNonContactInbox() {
        return isSafeMode() || isChildMode();
    }

    public static boolean isSafeMode() {
        return prefs().getBoolean(KEY_SAFE_MODE, false);
    }

    public static synchronized void enableSafeMode() {
        prefs().edit().putBoolean(KEY_SAFE_MODE, true).putLong(KEY_SAFE_OFF_REQUESTED, 0L).apply();
    }

    public static synchronized boolean hasSafeOffRequest() {
        return prefs().getLong(KEY_SAFE_OFF_REQUESTED, 0L) > 0;
    }

    public static synchronized long safeOffRemainingMs() {
        final long requested = prefs().getLong(KEY_SAFE_OFF_REQUESTED, 0L);
        return requested == 0 ? 0 : Math.max(0L, waitMs() - (System.currentTimeMillis() - requested));
    }

    public static synchronized void cancelSafeOffRequest() {
        prefs().edit().putLong(KEY_SAFE_OFF_REQUESTED, 0L).apply();
    }

    /** Only the successful password callback calls this; time alone cannot turn it off. */
    public static synchronized int requestSafeOffAfterPassword() {
        if (!isSafeMode()) {
            return SAFE_OFF_DONE;
        }
        if (!hasSafeOffRequest()) {
            prefs().edit().putLong(KEY_SAFE_OFF_REQUESTED, System.currentTimeMillis()).apply();
            return SAFE_OFF_STARTED;
        }
        if (safeOffRemainingMs() > 0) {
            return SAFE_OFF_WAITING;
        }
        prefs().edit().putBoolean(KEY_SAFE_MODE, false).putLong(KEY_SAFE_OFF_REQUESTED, 0L).apply();
        return SAFE_OFF_DONE;
    }

    public static boolean isChildMode() {
        return prefs().getBoolean(KEY_CHILD_MODE, false);
    }

    public static synchronized void enableChildMode() {
        prefs().edit().putBoolean(KEY_CHILD_MODE, true).putLong(KEY_CHILD_OFF_REQUESTED, 0L).apply();
    }

    public static synchronized boolean hasChildOffRequest() {
        return prefs().getLong(KEY_CHILD_OFF_REQUESTED, 0L) > 0;
    }

    public static synchronized long childOffRemainingMs() {
        final long requested = prefs().getLong(KEY_CHILD_OFF_REQUESTED, 0L);
        return requested == 0 ? 0 : Math.max(0L, waitMs() - (System.currentTimeMillis() - requested));
    }

    public static synchronized void cancelChildOffRequest() {
        prefs().edit().putLong(KEY_CHILD_OFF_REQUESTED, 0L).apply();
    }

    /** Only the successful password callback calls this; time alone cannot turn it off. */
    public static synchronized int requestChildOffAfterPassword() {
        if (!isChildMode()) {
            return SAFE_OFF_DONE;
        }
        if (!hasChildOffRequest()) {
            prefs().edit().putLong(KEY_CHILD_OFF_REQUESTED, System.currentTimeMillis()).apply();
            return SAFE_OFF_STARTED;
        }
        if (childOffRemainingMs() > 0) {
            return SAFE_OFF_WAITING;
        }
        prefs().edit().putBoolean(KEY_CHILD_MODE, false).putLong(KEY_CHILD_OFF_REQUESTED, 0L).apply();
        return SAFE_OFF_DONE;
    }

    public static boolean isTimerMode() {
        return prefs().getBoolean(KEY_TIMER_MODE, true);
    }

    // PuregramRules holds its wait-state lock when disabling timers.
    static synchronized void disableTimerMode() {
        prefs().edit().putBoolean(KEY_TIMER_MODE, false).putLong(KEY_TIMER_ON_REQUESTED, 0L).apply();
    }

    public static synchronized boolean hasTimerOnRequest() {
        return prefs().getLong(KEY_TIMER_ON_REQUESTED, 0L) > 0;
    }

    public static synchronized long timerOnRemainingMs() {
        final long requested = prefs().getLong(KEY_TIMER_ON_REQUESTED, 0L);
        return requested == 0 ? 0 : Math.max(0L, waitMs() - (System.currentTimeMillis() - requested));
    }

    public static synchronized void cancelTimerOnRequest() {
        prefs().edit().putLong(KEY_TIMER_ON_REQUESTED, 0L).apply();
    }

    /** Only a verified password can start or finish turning the chat timers back on. */
    static synchronized int requestTimerOnAfterPassword() {
        if (isTimerMode()) {
            return SAFE_OFF_DONE;
        }
        if (!hasTimerOnRequest()) {
            prefs().edit().putLong(KEY_TIMER_ON_REQUESTED, System.currentTimeMillis()).apply();
            return SAFE_OFF_STARTED;
        }
        if (timerOnRemainingMs() > 0) {
            return SAFE_OFF_WAITING;
        }
        prefs().edit().putBoolean(KEY_TIMER_MODE, true).putLong(KEY_TIMER_ON_REQUESTED, 0L).apply();
        return SAFE_OFF_DONE;
    }

    // ── The password ────────────────────────────────────────────────────────

    public static boolean hasPassword() {
        return !TextUtils.isEmpty(prefs().getString(KEY_HASH, ""));
    }

    public static void setPassword(String password) {
        final byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        final byte[] hash = pbkdf2(password, salt, ITERATIONS, KEY_BYTES);
        prefs().edit()
                .putString(KEY_SALT, hex(salt))
                .putString(KEY_HASH, hex(hash))
                .apply();
    }

    public static boolean verify(String password) {
        if (TextUtils.isEmpty(password) || !hasPassword()) {
            return false;
        }
        try {
            final byte[] salt = unhex(prefs().getString(KEY_SALT, ""));
            final byte[] expected = unhex(prefs().getString(KEY_HASH, ""));
            final byte[] actual = pbkdf2(password, salt, ITERATIONS, KEY_BYTES);
            return MessageDigest.isEqual(actual, expected);
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    // ── The wait ────────────────────────────────────────────────────────────

    public static long waitMs() {
        final long stored = prefs().getLong(KEY_WAIT, DEFAULT_WAIT_MS);
        return stored <= 0 ? DEFAULT_WAIT_MS : stored;
    }

    public static void setWaitMs(long ms) {
        prefs().edit().putLong(KEY_WAIT, ms <= 0 ? DEFAULT_WAIT_MS : ms).apply();
    }

    // ── Opened once, open for good ──────────────────────────────────────────

    /**
     * A chat the owner has opened: with the password, or by waiting the
     * countdown out. It is recorded here as well as in the rule list, because
     * this set never goes to the server and so no sync can drop it — "opened
     * once" has to keep holding on this phone, even offline. The key is the
     * same per-chat key the rules use, so the two always agree.
     */
    public static boolean isUnlocked(String key) {
        if (TextUtils.isEmpty(key)) {
            return false;
        }
        for (String stored : prefs().getString(KEY_UNLOCKED, "").split("\n")) {
            if (key.equals(stored.trim())) {
                return true;
            }
        }
        return false;
    }

    /** Mark a chat as opened (true), or put it back behind the gate (false). */
    public static void setUnlocked(String key, boolean unlocked) {
        if (TextUtils.isEmpty(key)) {
            return;
        }
        final StringBuilder sb = new StringBuilder();
        for (String stored : prefs().getString(KEY_UNLOCKED, "").split("\n")) {
            final String t = stored.trim();
            if (t.isEmpty() || t.equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t);
        }
        if (unlocked) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(key);
        }
        prefs().edit().putString(KEY_UNLOCKED, sb.toString()).apply();
    }

    // ── The forbidden words ─────────────────────────────────────────────────

    /** The list as stored, or the built-in one when nothing was saved yet. */
    public static List<String> words() {
        final SharedPreferences p = prefs();
        if (!p.contains(KEY_WORDS)) {
            return defaultWords();
        }
        final List<String> out = new ArrayList<>();
        for (String line : p.getString(KEY_WORDS, "").split("\n")) {
            final String w = line.trim();
            if (!w.isEmpty()) {
                out.add(w);
            }
        }
        return out;
    }

    public static void setWords(List<String> list) {
        final StringBuilder sb = new StringBuilder();
        for (String w : list) {
            final String t = w == null ? "" : w.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t);
        }
        prefs().edit().putString(KEY_WORDS, sb.toString()).apply();
    }

    /**
     * The starting list. Deliberately short and narrow: a match blocks a chat
     * for good, so an innocent word here is expensive. Every entry is a whole
     * word, matched after normalisation, never a fragment of one.
     */
    public static List<String> defaultWords() {
        final List<String> out = new ArrayList<>();
        out.add("سكس");
        out.add("سكسي");
        out.add("اباحي");
        out.add("اباحية");
        out.add("عاري");
        out.add("عارية");
        out.add("قحبة");
        out.add("شرموط");
        out.add("شرموطة");
        out.add("شهواني");
        out.add("porn");
        out.add("porno");
        out.add("xxx");
        out.add("nude");
        out.add("naked");
        return out;
    }

    /**
     * Does this title contain a forbidden word?
     *
     * <p>The matching itself is in {@link PuregramWords}: one typed word catches
     * its usual spellings in Latin, Arabic and Cyrillic, the two transliterations
     * of a word he added himself, and the versions written with digits or with
     * dots between the letters. Whole words only, never a piece of a longer one.
     */
    public static boolean isForbiddenTitle(String title) {
        return PuregramWords.isForbidden(title, words(), excluded(),
                adultFilter(), adultExcluded());
    }

    /** Lowercase, strip the marks, fold the letter shapes, keep letters and digits. */
    public static String normalize(String text) {
        return PuregramWords.normalize(text);
    }

    // ── The variants he chose to leave out ──────────────────────────────────

    /**
     * Entries of the form "word\tvariant": a spelling of a listed word that he
     * removed in the preview because it would have caught something innocent.
     */
    public static java.util.Set<String> excluded() {
        final java.util.Set<String> out = new java.util.HashSet<>();
        for (String line : prefs().getString(KEY_EXCLUDED, "").split("\n")) {
            final String t = line.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    public static void setExcluded(java.util.Set<String> set) {
        final StringBuilder sb = new StringBuilder();
        for (String entry : set) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(entry);
        }
        prefs().edit().putString(KEY_EXCLUDED, sb.toString()).apply();
    }

    /** Removing a word forgets the variants he had removed for it. */
    public static void forgetExclusions(String word) {
        final java.util.Set<String> kept = new java.util.HashSet<>();
        for (String entry : excluded()) {
            if (!entry.startsWith(word + "\t")) {
                kept.add(entry);
            }
        }
        setExcluded(kept);
    }

    public static void clearExclusions() {
        prefs().edit().putString(KEY_EXCLUDED, "").apply();
    }

    // ── The adult-content pack ──────────────────────────────────────────────

    /** The big built-in list. Off until he turns it on, and it stays off. */
    public static boolean adultFilter() {
        return prefs().getBoolean(KEY_ADULT, false);
    }

    public static void setAdultFilter(boolean on) {
        prefs().edit().putBoolean(KEY_ADULT, on).apply();
    }

    /** Whether he has already been shown the warning. Shown once, before it takes effect. */
    public static boolean adultWarned() {
        return prefs().getBoolean(KEY_ADULT_WARNED, false);
    }

    public static void setAdultWarned(boolean warned) {
        prefs().edit().putBoolean(KEY_ADULT_WARNED, warned).apply();
    }

    /**
     * The pack forms he unticked, as "p\tpart" or "w\tword". Kept when he turns
     * the switch off and on again, so unticking is not something he has to redo.
     */
    public static java.util.Set<String> adultExcluded() {
        final java.util.Set<String> out = new java.util.HashSet<>();
        for (String line : prefs().getString(KEY_ADULT_EXCLUDED, "").split("\n")) {
            final String t = line.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    public static void setAdultExcluded(java.util.Set<String> set) {
        final StringBuilder sb = new StringBuilder();
        for (String entry : set) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(entry);
        }
        prefs().edit().putString(KEY_ADULT_EXCLUDED, sb.toString()).apply();
    }

    public static void clearAdultExcluded() {
        prefs().edit().putString(KEY_ADULT_EXCLUDED, "").apply();
    }

    // ── Dialogs ─────────────────────────────────────────────────────────────

    /** Ask for the password; the answer comes back on the UI thread. */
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
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlUnlock), (dialog, which) -> {
                    dialog.dismiss();
                    final String entered = input.getText() == null ? "" : input.getText().toString();
                    Utilities.globalQueue.postRunnable(() -> {
                        final boolean ok = verify(entered);
                        AndroidUtilities.runOnUIThread(() -> {
                            if (!ok) {
                                toast(PuregramRules.str(R.string.PuregramControlPasswordWrong));
                            }
                            if (result != null) {
                                result.onResult(ok);
                            }
                        });
                    });
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel), (dialog, which) -> {
                    dialog.dismiss();
                    if (result != null) {
                        result.onResult(false);
                    }
                })
                .show();
    }

    /** Ask for a new password twice; only a matching pair is stored. */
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
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlPasswordSave), (dialog, which) -> {
                    dialog.dismiss();
                    final String a = first.getText() == null ? "" : first.getText().toString();
                    final String b = second.getText() == null ? "" : second.getText().toString();
                    if (a.length() < MIN_PASSWORD) {
                        toast(PuregramRules.str(R.string.PuregramControlPasswordShort));
                        return;
                    }
                    if (!a.equals(b)) {
                        toast(PuregramRules.str(R.string.PuregramControlPasswordMismatch));
                        return;
                    }
                    Utilities.globalQueue.postRunnable(() -> {
                        setPassword(a);
                        AndroidUtilities.runOnUIThread(() -> {
                            toast(PuregramRules.str(R.string.PuregramControlPasswordSaved));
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
                android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ── PBKDF2-HMAC-SHA256 (RFC 2898 §5.2), same bytes as hashlib ───────────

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
            return Arrays.copyOf(out, keyBytes);
        } catch (Throwable t) {
            FileLog.e(t);
            return new byte[keyBytes];
        }
    }

    private static String hex(byte[] bytes) {
        final StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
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

    // ── The item password: single chats locked one by one ────────────────────
    //
    // A second password, separate from the one that opens Parental control and the
    // gate, and the only thing that opens a chat he locked individually. Keeping it
    // separate is the point: someone given the gate password still cannot open a
    // chat he locked here. A locked chat opens for the rest of this run once the
    // password is in, so it locks itself again the next time the app starts.

    private static final String KEY_ITEM_SALT = "item_salt";
    private static final String KEY_ITEM_HASH = "item_hash";
    private static final String KEY_ITEM_LOCKED = "item_locked";
    private static final java.util.HashSet<Long> itemOpenNow = new java.util.HashSet<>();

    public static boolean hasItemPassword() {
        return !TextUtils.isEmpty(prefs().getString(KEY_ITEM_HASH, ""));
    }

    public static void setItemPassword(String password) {
        final byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        final byte[] hash = pbkdf2(password, salt, ITERATIONS, KEY_BYTES);
        prefs().edit()
                .putString(KEY_ITEM_SALT, hex(salt))
                .putString(KEY_ITEM_HASH, hex(hash))
                .apply();
    }

    public static boolean verifyItem(String password) {
        if (TextUtils.isEmpty(password) || !hasItemPassword()) {
            return false;
        }
        try {
            final byte[] salt = unhex(prefs().getString(KEY_ITEM_SALT, ""));
            final byte[] expected = unhex(prefs().getString(KEY_ITEM_HASH, ""));
            final byte[] actual = pbkdf2(password, salt, ITERATIONS, KEY_BYTES);
            return MessageDigest.isEqual(actual, expected);
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    public static boolean isItemLocked(long dialogId) {
        for (String stored : prefs().getString(KEY_ITEM_LOCKED, "").split("\n")) {
            if (stored.trim().equals(Long.toString(dialogId))) {
                return true;
            }
        }
        return false;
    }

    public static void setItemLocked(long dialogId, boolean locked) {
        final String key = Long.toString(dialogId);
        final StringBuilder sb = new StringBuilder();
        for (String stored : prefs().getString(KEY_ITEM_LOCKED, "").split("\n")) {
            final String t = stored.trim();
            if (t.isEmpty() || t.equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t);
        }
        if (locked) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(key);
        } else {
            itemOpenNow.remove(dialogId);
        }
        prefs().edit().putString(KEY_ITEM_LOCKED, sb.toString()).apply();
    }

    /** True while this chat still needs the item password to open. */
    public static boolean needsItemPassword(long dialogId) {
        return isItemLocked(dialogId) && !itemOpenNow.contains(dialogId);
    }

    /** The password was given: keep this chat open until the app restarts. */
    public static void openItemForNow(long dialogId) {
        itemOpenNow.add(dialogId);
    }

    /** Ask for the item password. The answer arrives on the UI thread. */
    public static void promptItemPassword(final Activity activity, final PasswordResult result) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        final LinearLayout layout = fieldLayout(activity);
        final EditText input = passwordField(activity,
                PuregramRules.str(R.string.PuregramItemPassword));
        layout.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(activity)
                .setTitle(PuregramRules.str(R.string.PuregramItemPasswordTitle))
                .setMessage(PuregramRules.str(R.string.PuregramItemPasswordEnter))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlUnlock), (dialog, which) -> {
                    dialog.dismiss();
                    final String entered = input.getText() == null ? "" : input.getText().toString();
                    Utilities.globalQueue.postRunnable(() -> {
                        final boolean ok = verifyItem(entered);
                        AndroidUtilities.runOnUIThread(() -> {
                            if (!ok) {
                                toast(PuregramRules.str(R.string.PuregramControlPasswordWrong));
                            }
                            if (result != null) {
                                result.onResult(ok);
                            }
                        });
                    });
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel), (dialog, which) -> {
                    dialog.dismiss();
                    if (result != null) {
                        result.onResult(false);
                    }
                })
                .show();
    }

    /** Ask for a new item password twice; only a matching pair is stored. */
    public static void promptNewItemPassword(final Activity activity, final PasswordSet result) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        final LinearLayout layout = fieldLayout(activity);
        final EditText first = passwordField(activity,
                PuregramRules.str(R.string.PuregramItemPasswordNew));
        final EditText second = passwordField(activity,
                PuregramRules.str(R.string.PuregramControlPasswordRepeat));
        layout.addView(first, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        layout.addView(second, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(activity)
                .setTitle(PuregramRules.str(R.string.PuregramItemPasswordTitle))
                .setMessage(PuregramRules.str(R.string.PuregramItemPasswordNewInfo))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlPasswordSave), (dialog, which) -> {
                    dialog.dismiss();
                    final String a = first.getText() == null ? "" : first.getText().toString();
                    final String b = second.getText() == null ? "" : second.getText().toString();
                    if (a.length() < MIN_PASSWORD) {
                        toast(PuregramRules.str(R.string.PuregramControlPasswordShort));
                        return;
                    }
                    if (!a.equals(b)) {
                        toast(PuregramRules.str(R.string.PuregramControlPasswordMismatch));
                        return;
                    }
                    Utilities.globalQueue.postRunnable(() -> {
                        setItemPassword(a);
                        AndroidUtilities.runOnUIThread(() -> {
                            toast(PuregramRules.str(R.string.PuregramItemPasswordSaved));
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

    // ── Hidden chats ─────────────────────────────────────────────────────────
    //
    // A hidden chat is not in the chat list at all and announces nothing, so a
    // notification cannot give it away. It comes back only when the item password is
    // typed into the search field, which is a switch rather than a query: the field
    // clears, the hidden chats appear, and typing it again puts them away. The next
    // time the app starts they are hidden again.

    private static final String KEY_HIDDEN = "item_hidden";
    private static boolean hiddenRevealed;

    public static boolean isHidden(long dialogId) {
        for (String stored : prefs().getString(KEY_HIDDEN, "").split("\n")) {
            if (stored.trim().equals(Long.toString(dialogId))) {
                return true;
            }
        }
        return false;
    }

    public static void setHidden(long dialogId, boolean hidden) {
        final String key = Long.toString(dialogId);
        final StringBuilder sb = new StringBuilder();
        for (String stored : prefs().getString(KEY_HIDDEN, "").split("\n")) {
            final String t = stored.trim();
            if (t.isEmpty() || t.equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(t);
        }
        if (hidden) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(key);
        }
        prefs().edit().putString(KEY_HIDDEN, sb.toString()).apply();
    }

    public static boolean isHiddenRevealed() {
        return hiddenRevealed;
    }

    /** Worth the cost of a password check? Cheap test, run on every keystroke. */
    public static boolean mayBeItemPassword(String typed) {
        return typed != null && typed.length() >= MIN_PASSWORD && typed.length() <= 64
                && hasItemPassword();
    }

    /**
     * The item password typed in the search field flips the hidden chats in or out.
     * Slow on purpose, so call it off the UI thread. True when it was the password.
     */
    public static boolean toggleHiddenIfPassword(String typed) {
        if (!mayBeItemPassword(typed) || !verifyItem(typed)) {
            return false;
        }
        hiddenRevealed = !hiddenRevealed;
        return true;
    }
}
