package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Puregram — "ask for help": a locked chat can be sent to one trusted number,
 * who answers with a plain Telegram message.
 *
 * <p>The request leaves as a normal message from this account, so the helper
 * needs nothing but Telegram on that number — no bot, no server, no special
 * app. Every request carries its own short code, and a reply only counts when
 * it comes from the helper's own account in the helper's own chat and names
 * that code, so one answer can never open a different chat.
 *
 * <p>An approval is the password's own decision: the chat is allowed for good,
 * exactly as if the password had been typed. A refusal leaves the chat closed
 * and cancels any countdown running on it, so waiting cannot open it either.
 *
 * <p>Replies are read as they arrive, and again whenever the app opens, so a
 * reply that landed while the app was closed is still picked up.
 */
public final class PuregramHelp {

    /** What requestChangeAfterPassword() did. */
    public static final int CHANGE_NONE = 0;      // nothing to change
    public static final int CHANGE_STARTED = 1;   // the wait has just begun
    public static final int CHANGE_WAITING = 2;   // the wait is still running
    public static final int CHANGE_DONE = 3;      // the number is saved

    private static final String PREFS = "puregram_help";
    private static final String KEY_PHONE = "helper_phone";
    private static final String KEY_USER = "helper_user";
    private static final String KEY_NAME = "helper_name";
    private static final String KEY_PENDING = "pending_requests";
    private static final String KEY_OUTCOMES = "outcomes";
    private static final String KEY_CHANGE_AT = "change_requested";
    private static final String KEY_CHANGE_PHONE = "change_phone";
    private static final long CATCH_UP_INTERVAL_MS = 60 * 1000L;
    private static final int MAX_OUTCOMES = 20;
    /** Stored as the pending number when the helper is being removed. */
    public static final String REMOVE = "-";

    private static volatile PuregramHelp instance;

    /** One request waiting for an answer. The code is what ties a reply to it. */
    public static final class Pending {
        public final String code;
        public final long dialogId;
        public final String name;
        public final long sentAt;

        Pending(String code, long dialogId, String name, long sentAt) {
            this.code = code;
            this.dialogId = dialogId;
            this.name = name;
            this.sentAt = sentAt;
        }
    }

    /** What the helper answered, kept so the refusal dialog can say it. */
    public static final class Outcome {
        public final long dialogId;
        public final String name;
        public final boolean approved;
        public final long at;

        Outcome(long dialogId, String name, boolean approved, long at) {
            this.dialogId = dialogId;
            this.name = name;
            this.approved = approved;
            this.at = at;
        }
    }

    private final java.util.Map<Integer, Long> lastCatchUp = new java.util.concurrent.ConcurrentHashMap<>();

    public static PuregramHelp getInstance() {
        if (instance == null) {
            synchronized (PuregramHelp.class) {
                if (instance == null) {
                    instance = new PuregramHelp();
                }
            }
        }
        return instance;
    }

    private static SharedPreferences prefs() {
        final Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return null;
        }
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ── The chosen number ───────────────────────────────────────────────────

    public static String phone() {
        final SharedPreferences p = prefs();
        return p == null ? "" : p.getString(KEY_PHONE, "");
    }

    public static long helperUserId() {
        final SharedPreferences p = prefs();
        return p == null ? 0 : p.getLong(KEY_USER, 0);
    }

    public static String helperName() {
        final SharedPreferences p = prefs();
        return p == null ? "" : p.getString(KEY_NAME, "");
    }

    public static boolean isConfigured() {
        return !TextUtils.isEmpty(phone());
    }

    /** The number as typed, reduced to digits and a leading +. */
    public static String normalizePhone(String raw) {
        if (raw == null) {
            return "";
        }
        final StringBuilder digits = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            final char c = raw.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            }
        }
        if (digits.length() < 7) {
            return "";
        }
        return "+" + digits;
    }

    // ── Changing the number: the password, then the wait ────────────────────

    public boolean hasChangeRequest() {
        final SharedPreferences p = prefs();
        return p != null && p.getLong(KEY_CHANGE_AT, 0) != 0;
    }

    public long changeRemainingMs() {
        final SharedPreferences p = prefs();
        if (p == null) {
            return 0;
        }
        final long at = p.getLong(KEY_CHANGE_AT, 0);
        return at == 0 ? 0 : Math.max(0L, PuregramLock.waitMs() - (System.currentTimeMillis() - at));
    }

    public String pendingPhone() {
        final SharedPreferences p = prefs();
        return p == null ? "" : p.getString(KEY_CHANGE_PHONE, "");
    }

    public void cancelChange() {
        final SharedPreferences p = prefs();
        if (p != null) {
            p.edit().remove(KEY_CHANGE_AT).remove(KEY_CHANGE_PHONE).apply();
        }
    }

    /**
     * A change of number is a change of who can open chats, so it takes the
     * password and then the wait, exactly like turning Safe mode off: the first
     * confirmation starts the clock, and the number only changes after the wait
     * with a second confirmation.
     */
    public int requestChangeAfterPassword(String newPhone) {
        final SharedPreferences p = prefs();
        if (p == null || TextUtils.isEmpty(newPhone)) {
            return CHANGE_NONE;
        }
        final String current = phone();
        if (REMOVE.equals(newPhone) ? TextUtils.isEmpty(current) : newPhone.equals(current)) {
            return CHANGE_DONE;
        }
        final long at = p.getLong(KEY_CHANGE_AT, 0);
        if (at == 0 || !newPhone.equals(pendingPhone())) {
            p.edit().putLong(KEY_CHANGE_AT, System.currentTimeMillis())
                    .putString(KEY_CHANGE_PHONE, newPhone).apply();
            return CHANGE_STARTED;
        }
        if (System.currentTimeMillis() - at < PuregramLock.waitMs()) {
            return CHANGE_WAITING;
        }
        applyPhone(newPhone);
        return CHANGE_DONE;
    }

    /** The first number needs no wait: there is nothing yet to protect. */
    public void setPhoneNow(String newPhone) {
        applyPhone(newPhone);
    }

    private void applyPhone(String newPhone) {
        final SharedPreferences p = prefs();
        if (p == null) {
            return;
        }
        p.edit().putString(KEY_PHONE, REMOVE.equals(newPhone) ? "" : newPhone)
                .remove(KEY_USER).remove(KEY_NAME)
                .remove(KEY_CHANGE_AT).remove(KEY_CHANGE_PHONE)
                .remove(KEY_PENDING) // a new helper cannot answer the old requests
                .apply();
    }

    // ── Asking ──────────────────────────────────────────────────────────────

    public synchronized ArrayList<Pending> pending() {
        final ArrayList<Pending> out = new ArrayList<>();
        final SharedPreferences p = prefs();
        if (p == null) {
            return out;
        }
        try {
            final JSONArray array = new JSONArray(p.getString(KEY_PENDING, "[]"));
            for (int i = 0; i < array.length(); i++) {
                final JSONObject row = array.optJSONObject(i);
                if (row == null) {
                    continue;
                }
                final String code = row.optString("code", "");
                final long dialogId = row.optLong("dialog", 0);
                if (TextUtils.isEmpty(code) || dialogId == 0) {
                    continue;
                }
                out.add(new Pending(code, dialogId, row.optString("name", ""),
                        row.optLong("sent", 0)));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public int pendingCount() {
        return pending().size();
    }

    private synchronized void writePending(ArrayList<Pending> list) {
        final SharedPreferences p = prefs();
        if (p == null) {
            return;
        }
        final JSONArray array = new JSONArray();
        for (Pending entry : list) {
            try {
                final JSONObject row = new JSONObject();
                row.put("code", entry.code);
                row.put("dialog", entry.dialogId);
                row.put("name", entry.name == null ? "" : entry.name);
                row.put("sent", entry.sentAt);
                array.put(row);
            } catch (Throwable ignored) {
            }
        }
        p.edit().putString(KEY_PENDING, array.toString()).apply();
    }

    /**
     * Send one request. The code goes out with the chat's name, so the helper
     * can see what is being asked and answer with that exact code.
     */
    public void ask(final int account, final long dialogId, final String name) {
        if (!isConfigured()) {
            toast(str(R.string.PuregramHelpNoNumber));
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            long helper = helperUserId();
            if (helper == 0) {
                helper = resolvePhoneBlocking(account, phone());
            }
            if (helper == 0) {
                toast(str(R.string.PuregramHelpUnreachable));
                return;
            }
            final long peer = helper;
            final String code = newCode();
            final String label = TextUtils.isEmpty(name) ? String.valueOf(dialogId) : name;
            final String text = LocaleController.formatString(R.string.PuregramHelpRequest, label, code);
            final Pending entry = new Pending(code, dialogId, label, System.currentTimeMillis());
            AndroidUtilities.runOnUIThread(() -> {
                SendMessagesHelper.getInstance(account)
                        .sendMessage(SendMessagesHelper.SendMessageParams.of(text, peer));
                final ArrayList<Pending> list = pending();
                list.add(entry);
                writePending(list);
                final String who = TextUtils.isEmpty(helperName()) ? phone() : helperName();
                toast(LocaleController.formatString(R.string.PuregramHelpSent, who));
            });
        });
    }

    /** Six characters, no lookalikes, so a code survives being retyped by hand. */
    private static String newCode() {
        final String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        final java.security.SecureRandom random = new java.security.SecureRandom();
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static long resolvePhoneBlocking(int account, String phone) {
        final long[] result = new long[]{0};
        final String[] name = new String[]{""};
        final CountDownLatch latch = new CountDownLatch(1);
        final TLRPC.TL_contacts_resolvePhone req = new TLRPC.TL_contacts_resolvePhone();
        req.phone = phone;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TLRPC.TL_contacts_resolvedPeer) {
                final TLRPC.TL_contacts_resolvedPeer res = (TLRPC.TL_contacts_resolvedPeer) response;
                MessagesController.getInstance(account).putUsers(res.users, false);
                MessagesController.getInstance(account).putChats(res.chats, false);
                for (TLRPC.User user : res.users) {
                    if (user != null && user.id != 0 && !user.bot) {
                        result[0] = user.id;
                        name[0] = UserObject.getUserName(user);
                        break;
                    }
                }
            }
            latch.countDown();
        });
        try {
            latch.await(15, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        if (result[0] != 0) {
            final SharedPreferences p = prefs();
            if (p != null) {
                p.edit().putLong(KEY_USER, result[0]).putString(KEY_NAME, name[0]).apply();
            }
        }
        return result[0];
    }

    // ── Reading the answer ──────────────────────────────────────────────────

    /** New messages, straight from MessagesController. */
    public void onNewMessages(int account, long dialogId, ArrayList<MessageObject> messages) {
        final long helper = helperUserId();
        if (helper == 0 || dialogId != helper || messages == null || messages.isEmpty()) {
            return;
        }
        for (MessageObject message : messages) {
            if (message == null || message.messageOwner == null || message.messageOwner.out) {
                continue;
            }
            if (MessageObject.getFromChatId(message.messageOwner) != helper) {
                continue;
            }
            handleReply(account, message.messageOwner.message);
        }
    }

    /**
     * A reply that arrived while the app was closed is still in the helper's
     * chat, so the recent history is read again when the app opens.
     */
    public void catchUp(final int account) {
        if (!isConfigured() || pending().isEmpty()) {
            return;
        }
        final long now = System.currentTimeMillis();
        final Long last = lastCatchUp.get(account);
        if (last != null && now - last < CATCH_UP_INTERVAL_MS) {
            return;
        }
        lastCatchUp.put(account, now);
        Utilities.globalQueue.postRunnable(() -> {
            long resolved = helperUserId();
            if (resolved == 0) {
                resolved = resolvePhoneBlocking(account, phone());
            }
            final long helper = resolved;
            if (helper == 0) {
                return;
            }
            final TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
            req.peer = MessagesController.getInstance(account).getInputPeer(helper);
            req.limit = 20;
            final CountDownLatch latch = new CountDownLatch(1);
            ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
                if (response instanceof TLRPC.messages_Messages) {
                    final TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                    for (int i = res.messages.size() - 1; i >= 0; i--) {
                        final TLRPC.Message message = res.messages.get(i);
                        if (message == null || message.out) {
                            continue;
                        }
                        if (MessageObject.getFromChatId(message) != helper) {
                            continue;
                        }
                        handleReply(account, message.message);
                    }
                }
                latch.countDown();
            });
            try {
                latch.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
    }

    /**
     * One code, one verdict. A reply with the code but no verdict is ignored and
     * the request stays open, so a stray quote cannot decide anything.
     */
    private synchronized void handleReply(int account, String text) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        final String upper = text.toUpperCase(Locale.ROOT);
        final ArrayList<Pending> list = pending();
        for (int i = 0; i < list.size(); i++) {
            final Pending entry = list.get(i);
            if (!containsToken(upper, entry.code)) {
                continue;
            }
            final Boolean approve = verdict(upper);
            if (approve == null) {
                continue;
            }
            list.remove(i);
            writePending(list);
            final boolean allowed = approve;
            AndroidUtilities.runOnUIThread(() -> applyOutcome(account, entry, allowed));
            return;
        }
    }

    private static boolean containsToken(String upper, String token) {
        for (String word : upper.split("[^A-Z0-9]+")) {
            if (word.equals(token)) {
                return true;
            }
        }
        return false;
    }

    /** null when the reply names the code but says neither yes nor no. */
    private static Boolean verdict(String upper) {
        boolean approve = false;
        boolean reject = false;
        for (String word : upper.split("[^A-Z0-9\\u0600-\\u06FF]+")) {
            if (word.equals("OK") || word.equals("YES") || word.equals("ALLOW")
                    || word.equals("APPROVE") || word.equals("موافق") || word.equals("تمام")
                    || word.equals("نعم") || word.equals("اوك") || word.equals("أوك")) {
                approve = true;
            } else if (word.equals("NO") || word.equals("REJECT") || word.equals("DENY")
                    || word.equals("رفض") || word.equals("مرفوض") || word.equals("لا")
                    || word.equals("لأ")) {
                reject = true;
            }
        }
        if (approve == reject) {
            return null; // neither, or both: not an answer
        }
        return approve;
    }

    private void applyOutcome(int account, Pending entry, boolean approved) {
        if (approved) {
            PuregramRules.getInstance().setChatApproved(account, entry.dialogId, true);
            toast(str(R.string.PuregramHelpApproved));
        } else {
            // A refusal closes the chat for good: a countdown that is already
            // running would otherwise open it anyway.
            PuregramRules.getInstance().cancelAllowRequest(account, entry.dialogId);
            toast(LocaleController.formatString(R.string.PuregramHelpRejected, entry.name));
        }
        writeOutcome(new Outcome(entry.dialogId, entry.name, approved, System.currentTimeMillis()));
    }

    // ── What the helper last said about a chat ──────────────────────────────

    private synchronized void writeOutcome(Outcome outcome) {
        final SharedPreferences p = prefs();
        if (p == null) {
            return;
        }
        JSONObject all = new JSONObject();
        try {
            all = new JSONObject(p.getString(KEY_OUTCOMES, "{}"));
        } catch (Throwable ignored) {
        }
        try {
            final JSONObject row = new JSONObject();
            row.put("name", outcome.name == null ? "" : outcome.name);
            row.put("approved", outcome.approved);
            row.put("at", outcome.at);
            all.put(String.valueOf(outcome.dialogId), row);
            while (all.length() > MAX_OUTCOMES) {
                all.remove(all.keys().next());
            }
        } catch (Throwable ignored) {
        }
        p.edit().putString(KEY_OUTCOMES, all.toString()).apply();
    }

    public synchronized Outcome outcomeFor(long dialogId) {
        final SharedPreferences p = prefs();
        if (p == null) {
            return null;
        }
        try {
            final JSONObject all = new JSONObject(p.getString(KEY_OUTCOMES, "{}"));
            final JSONObject row = all.optJSONObject(String.valueOf(dialogId));
            if (row == null) {
                return null;
            }
            return new Outcome(dialogId, row.optString("name", ""),
                    row.optBoolean("approved", false), row.optLong("at", 0));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String str(int resId) {
        return PuregramRules.str(resId);
    }

    private static void toast(String text) {
        AndroidUtilities.runOnUIThread(() -> android.widget.Toast.makeText(
                ApplicationLoader.applicationContext, text,
                android.widget.Toast.LENGTH_SHORT).show());
    }
}
