package org.telegram.ui;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.PuregramHelp;
import org.telegram.messenger.PuregramLock;
import org.telegram.messenger.PuregramRules;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

/**
 * Puregram — the locked-chat sheet.
 *
 * <p>The one screen a closed channel, group or bot shows: who it is, that it is
 * locked, and the ways to open it, as rows rather than dialog buttons. It is a
 * pure replacement for the old alert dialog: the same answers, in the same
 * conditions, wired to the same calls in {@link PuregramRules}.
 *
 * <p>Rows, in this order: open with the password (always), ask the saved number
 * for help (only when a number is set), start the countdown or the running
 * countdown (only while Timer mode is on), block forever (always), close
 * (always).
 */
public class PuregramLockSheet {

    /** What the rows do. The sheet never writes a rule itself. */
    public interface Listener {
        void onPassword();

        void onAskHelp();

        void onStartCountdown();

        void onCancelCountdown();

        void onBlock();
    }

    private static final int AMBER = 0xFFFFA726;
    private static final int GREY = 0xFF8A9AA9;

    public static void show(Context context, int account, long dialogId, long waitingMs,
                            String rejectedLine, final Listener listener) {
        if (context == null || listener == null) {
            return;
        }
        final BottomSheet sheet = new BottomSheet(context, false);
        sheet.setApplyTopPadding(false);
        sheet.setApplyBottomPadding(false);
        sheet.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        sheet.setCustomView(build(context, account, dialogId, waitingMs, rejectedLine, listener, sheet::dismiss));
        sheet.show();
    }

    private static View build(Context context, int account, long dialogId, long waitingMs,
                              String rejectedLine, final Listener listener, final Runnable dismiss) {
        final MessagesController mc = MessagesController.getInstance(account);
        String title = null;
        String username = null;
        TLObject peer = null;
        String kind = PuregramRules.KIND_CHANNEL;
        if (DialogObject.isUserDialog(dialogId)) {
            final TLRPC.User user = mc.getUser(dialogId);
            if (user != null) {
                title = UserObject.getUserName(user);
                username = UserObject.getPublicUsername(user);
                peer = user;
                kind = user.bot ? PuregramRules.KIND_BOT : PuregramRules.KIND_USER;
            }
        } else {
            final TLRPC.Chat chat = mc.getChat(-dialogId);
            if (chat != null) {
                title = chat.title;
                username = ChatObject.getPublicUsername(chat);
                peer = chat;
                kind = ChatObject.isChannelAndNotMegaGroup(chat)
                        ? PuregramRules.KIND_CHANNEL : PuregramRules.KIND_GROUP;
            }
        }
        if (TextUtils.isEmpty(title)) {
            title = TextUtils.isEmpty(username) ? String.valueOf(dialogId) : "@" + username;
        }

        final int sheetColor = Theme.getColor(Theme.key_windowBackgroundGray);
        final int rowColor = Theme.getColor(Theme.key_windowBackgroundWhite);
        final int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText);
        final int hintColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        final int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        final int red = Theme.getColor(Theme.key_text_RedRegular);

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(LocaleController.isRTL
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        content.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8),
                AndroidUtilities.dp(16), AndroidUtilities.dp(16));

        // The grab handle.
        final View handle = new View(context);
        final GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(hintColor);
        handleBg.setCornerRadius(AndroidUtilities.dp(2));
        handle.setBackground(handleBg);
        handle.setAlpha(0.5f);
        final LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(
                AndroidUtilities.dp(36), AndroidUtilities.dp(4));
        handleParams.gravity = Gravity.CENTER_HORIZONTAL;
        handleParams.topMargin = AndroidUtilities.dp(2);
        handleParams.bottomMargin = AndroidUtilities.dp(14);
        content.addView(handle, handleParams);

        // Who is locked.
        final LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        final BackupImageView avatar = new BackupImageView(context);
        avatar.setRoundRadius(AndroidUtilities.dp(26));
        if (peer != null) {
            final AvatarDrawable avatarDrawable = new AvatarDrawable();
            avatarDrawable.setInfo(account, peer);
            avatar.setForUserOrChat(peer, avatarDrawable);
        }
        header.addView(avatar, new LinearLayout.LayoutParams(
                AndroidUtilities.dp(52), AndroidUtilities.dp(52)));

        final LinearLayout names = new LinearLayout(context);
        names.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout.LayoutParams namesParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        namesParams.leftMargin = AndroidUtilities.dp(12);
        namesParams.rightMargin = AndroidUtilities.dp(12);
        header.addView(names, namesParams);

        final TextView nameView = new TextView(context);
        nameView.setText(title);
        nameView.setTextColor(textColor);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(nameView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!TextUtils.isEmpty(username)) {
            final TextView handleView = new TextView(context);
            handleView.setText("@" + username);
            handleView.setTextColor(hintColor);
            handleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            handleView.setSingleLine(true);
            handleView.setEllipsize(TextUtils.TruncateAt.END);
            final LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hp.topMargin = AndroidUtilities.dp(2);
            names.addView(handleView, hp);
        }

        final TextView chip = new TextView(context);
        chip.setText(PuregramRules.str(R.string.PuregramLockChip));
        chip.setTextColor(accent);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setCompoundDrawablePadding(AndroidUtilities.dp(4));
        final Drawable chipLock = context.getResources().getDrawable(R.drawable.ic_lock_white);
        if (chipLock != null) {
            chipLock.setColorFilter(accent, PorterDuff.Mode.SRC_IN);
            chip.setCompoundDrawablesWithIntrinsicBounds(chipLock, null, null, null);
        }
        final GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(0);
        chipBg.setCornerRadius(AndroidUtilities.dp(16));
        chipBg.setStroke(AndroidUtilities.dp(1), accent);
        chip.setBackground(chipBg);
        chip.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(5),
                AndroidUtilities.dp(10), AndroidUtilities.dp(5));
        header.addView(chip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // One line, then the rows.
        final TextView choose = new TextView(context);
        choose.setText(PuregramRules.str(PuregramRules.KIND_GROUP.equals(kind)
                ? R.string.PuregramLockChooseGroup
                : PuregramRules.KIND_BOT.equals(kind)
                        ? R.string.PuregramLockChooseBot : R.string.PuregramLockChooseChannel));
        choose.setTextColor(hintColor);
        choose.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        final LinearLayout.LayoutParams chooseParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chooseParams.topMargin = AndroidUtilities.dp(14);
        chooseParams.bottomMargin = AndroidUtilities.dp(12);
        content.addView(choose, chooseParams);

        if (!TextUtils.isEmpty(rejectedLine)) {
            final TextView rejected = new TextView(context);
            rejected.setText(rejectedLine);
            rejected.setTextColor(red);
            rejected.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            final LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.bottomMargin = AndroidUtilities.dp(10);
            content.addView(rejected, rp);
        }

        content.addView(row(context, PuregramRules.str(R.string.PuregramLockPassword),
                        PuregramRules.str(R.string.PuregramLockPasswordHint),
                        R.drawable.ic_lock_white, accent, tint(accent, 0x33), true, textColor, hintColor,
                        rowColor, accent, v -> {
                            dismiss.run();
                            listener.onPassword();
                        }),
                rowParams());

        if (PuregramHelp.isConfigured()) {
            content.addView(row(context, PuregramRules.str(R.string.PuregramLockAsk),
                            PuregramRules.str(R.string.PuregramLockAskHint),
                            R.drawable.msg_send, accent, tint(accent, 0x33), false, textColor, hintColor,
                            rowColor, accent, v -> {
                                dismiss.run();
                                listener.onAskHelp();
                            }),
                    rowParams());
        }

        if (waitingMs > 0) {
            final float fraction = Math.max(0.02f,
                    Math.min(1f, (float) waitingMs / (float) Math.max(1L, PuregramLock.waitMs())));
            content.addView(row(context, PuregramRules.str(R.string.PuregramLockRunning),
                            LocaleController.formatString(R.string.PuregramLockRunningHint,
                                    PuregramRules.formatWait(waitingMs)),
                            R.drawable.msg_autodelete, AMBER, tint(AMBER, 0x33), false, textColor, hintColor,
                            rowColor, AMBER, fraction, v -> {
                                dismiss.run();
                                listener.onCancelCountdown();
                            }),
                    rowParams());
        } else if (PuregramLock.isTimerMode()) {
            content.addView(row(context, PuregramRules.str(R.string.PuregramLockStart),
                            LocaleController.formatString(R.string.PuregramLockStartHint,
                                    PuregramRules.formatWait(PuregramLock.waitMs())),
                            R.drawable.msg_autodelete, AMBER, tint(AMBER, 0x33), false, textColor, hintColor,
                            rowColor, AMBER, v -> {
                                dismiss.run();
                                listener.onStartCountdown();
                            }),
                    rowParams());
        }

        content.addView(row(context, PuregramRules.str(R.string.PuregramLockBlock),
                        PuregramRules.str(R.string.PuregramLockBlockHint),
                        R.drawable.msg_block, red, tint(red, 0x2E), false, textColor, hintColor,
                        rowColor, red, v -> {
                            dismiss.run();
                            listener.onBlock();
                        }),
                rowParams());

        content.addView(row(context, PuregramRules.str(R.string.PuregramClose), null,
                        R.drawable.msg_close, GREY, tint(GREY, 0x22), false, textColor, hintColor,
                        rowColor, GREY, v -> dismiss.run()),
                rowParams());

        final FrameLayout wrapper = new FrameLayout(context);
        wrapper.setBackgroundColor(sheetColor);
        wrapper.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrapper;
    }

    private static LinearLayout.LayoutParams rowParams() {
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = AndroidUtilities.dp(8);
        return params;
    }

    private static int tint(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static View row(Context context, String label, String hint, int iconRes, int iconTint,
                            int tileColor, boolean primary, int textColor, int hintColor,
                            int rowColor, int strokeColor, View.OnClickListener click) {
        return row(context, label, hint, iconRes, iconTint, tileColor, primary, textColor, hintColor,
                rowColor, strokeColor, -1f, click);
    }

    /**
     * One row: text on the leading side, a rounded icon tile on the trailing
     * side. {@code progress} draws the amber bar under a running countdown.
     */
    private static View row(Context context, String label, String hint, int iconRes, int iconTint,
                            int tileColor, boolean primary, int textColor, int hintColor,
                            int rowColor, int strokeColor, float progress, View.OnClickListener click) {
        final LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? tint(strokeColor, 0x1F) : rowColor);
        bg.setCornerRadius(AndroidUtilities.dp(16));
        if (primary) {
            bg.setStroke(AndroidUtilities.dp(1), strokeColor);
        }
        outer.setBackground(bg);
        outer.setOnClickListener(click);
        outer.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10),
                AndroidUtilities.dp(12), AndroidUtilities.dp(10));

        final LinearLayout inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        outer.addView(inner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout.LayoutParams textsParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsParams.leftMargin = AndroidUtilities.dp(12);
        textsParams.rightMargin = AndroidUtilities.dp(12);
        inner.addView(texts, textsParams);

        final TextView labelView = new TextView(context);
        labelView.setText(label);
        labelView.setTextColor(textColor);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        labelView.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(labelView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!TextUtils.isEmpty(hint)) {
            final TextView hintView = new TextView(context);
            hintView.setText(hint);
            hintView.setTextColor(hintColor);
            hintView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            final LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hp.topMargin = AndroidUtilities.dp(2);
            texts.addView(hintView, hp);
        }

        final FrameLayout tile = new FrameLayout(context);
        final GradientDrawable tileBg = new GradientDrawable();
        tileBg.setColor(tileColor);
        tileBg.setCornerRadius(AndroidUtilities.dp(12));
        tile.setBackground(tileBg);
        final ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
        tile.addView(icon, new FrameLayout.LayoutParams(
                AndroidUtilities.dp(22), AndroidUtilities.dp(22), Gravity.CENTER));
        inner.addView(tile, new LinearLayout.LayoutParams(
                AndroidUtilities.dp(40), AndroidUtilities.dp(40)));

        if (progress >= 0f) {
            final LinearLayout track = new LinearLayout(context);
            track.setOrientation(LinearLayout.HORIZONTAL);
            final GradientDrawable filledBg = new GradientDrawable();
            filledBg.setColor(AMBER);
            filledBg.setCornerRadius(AndroidUtilities.dp(2));
            final View filled = new View(context);
            filled.setBackground(filledBg);
            final View rest = new View(context);
            track.addView(filled, new LinearLayout.LayoutParams(0, AndroidUtilities.dp(3), progress));
            track.addView(rest, new LinearLayout.LayoutParams(0, AndroidUtilities.dp(3), 1f - progress));
            final LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(3));
            tp.topMargin = AndroidUtilities.dp(8);
            outer.addView(track, tp);
        }
        return outer;
    }
}
