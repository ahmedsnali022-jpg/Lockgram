package org.telegram.ui;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.PuregramHelp;
import org.telegram.messenger.PuregramLock;
import org.telegram.messenger.PuregramRules;
import org.telegram.messenger.PuregramWords;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Puregram — parental control (FortGram style).
 *
 * <p>Everything the lock needs in one screen: the switch, the password, how long
 * a chat has to wait, and the words that block a title outright. The password is
 * the same one the allow dialog asks for.
 *
 * <p>Once the lock is on, this screen asks for the password before it opens, so
 * the switch cannot be flipped by whoever picks the phone up. The settings live
 * on this device only.
 */
public class PuregramControlActivity extends BaseFragment {

    private FrameLayout frameLayout;
    private LinearLayout content;

    private TextCheckCell lockCell;
    private TextSettingsCell passwordCell;
    private TextSettingsCell waitCell;
    private TextSettingsCell wordsCell;
    private TextCheckCell adultCell;
    private TextSettingsCell chatsCell;
    private TextSettingsCell helperCell;
    private TextSettingsCell helperStatus;
    private TextCheckCell timerModeCell;
    private TextSettingsCell timerModeStatus;
    private TextCheckCell childModeCell;
    private TextSettingsCell childModeStatus;
    private TextCheckCell safeModeCell;
    private TextSettingsCell safeModeStatus;
    private final Runnable refreshSafeModeStatus = this::refresh;

    private boolean built;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        return true;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(PuregramRules.str(R.string.PuregramControl));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        fragmentView = new FrameLayout(context);
        frameLayout = (FrameLayout) fragmentView;
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        if ((PuregramLock.isEnabled() || PuregramLock.isSafeMode() || PuregramLock.isChildMode())
                && PuregramLock.hasPassword()) {
            // The screen is the lock's own door: no password, no settings.
            PuregramLock.promptPassword(getParentActivity(), accepted -> {
                if (accepted) {
                    build();
                } else {
                    finishFragment();
                }
            });
        } else {
            build();
        }
        return fragmentView;
    }

    private void build() {
        if (built || frameLayout == null) {
            return;
        }
        built = true;

        content = new LinearLayout(getParentActivity());
        content.setOrientation(LinearLayout.VERTICAL);

        lockCell = new TextCheckCell(getParentActivity());
        lockCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        lockCell.setTextAndCheck(PuregramRules.str(R.string.PuregramControlLock),
                PuregramLock.isEnabled(), true);
        lockCell.setOnClickListener(v -> onLockClicked());
        add(lockCell);

        final TextInfoPrivacyCell lockInfo = new TextInfoPrivacyCell(getParentActivity());
        lockInfo.setText(PuregramRules.str(R.string.PuregramControlLockInfo));
        add(lockInfo);

        passwordCell = new TextSettingsCell(getParentActivity());
        passwordCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        passwordCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlPassword),
                PuregramLock.hasPassword()
                        ? PuregramRules.str(R.string.PuregramControlPasswordSet)
                        : PuregramRules.str(R.string.PuregramControlPasswordNotSet),
                true);
        passwordCell.setOnClickListener(v -> onPasswordClicked());
        add(passwordCell);

        waitCell = new TextSettingsCell(getParentActivity());
        waitCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        waitCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlWait),
                waitLabel(), true);
        waitCell.setOnClickListener(v -> onWaitClicked());
        add(waitCell);

        final HeaderCell safeHeader = new HeaderCell(getParentActivity());
        safeHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        safeHeader.setText(PuregramRules.str(R.string.PuregramSafeMode));
        add(safeHeader);

        safeModeCell = new TextCheckCell(getParentActivity());
        safeModeCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        safeModeCell.setTextAndCheck(PuregramRules.str(R.string.PuregramSafeSwitch),
                PuregramLock.isSafeMode(), true);
        safeModeCell.setOnClickListener(v -> onSafeModeClicked());
        add(safeModeCell);

        safeModeStatus = new TextSettingsCell(getParentActivity());
        safeModeStatus.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        safeModeStatus.setOnClickListener(v -> {
            PuregramLock.cancelSafeOffRequest();
            refresh();
        });
        add(safeModeStatus);

        final TextInfoPrivacyCell safeInfo = new TextInfoPrivacyCell(getParentActivity());
        safeInfo.setText(PuregramRules.str(R.string.PuregramSafeInfo));
        add(safeInfo);
        refresh();

        final HeaderCell childHeader = new HeaderCell(getParentActivity());
        childHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        childHeader.setText(PuregramRules.str(R.string.PuregramChildMode));
        add(childHeader);

        childModeCell = new TextCheckCell(getParentActivity());
        childModeCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        childModeCell.setTextAndCheck(PuregramRules.str(R.string.PuregramChildSwitch),
                PuregramLock.isChildMode(), true);
        childModeCell.setOnClickListener(v -> onChildModeClicked());
        add(childModeCell);

        childModeStatus = new TextSettingsCell(getParentActivity());
        childModeStatus.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        childModeStatus.setOnClickListener(v -> {
            PuregramLock.cancelChildOffRequest();
            refresh();
        });
        add(childModeStatus);

        final TextInfoPrivacyCell childInfo = new TextInfoPrivacyCell(getParentActivity());
        childInfo.setText(PuregramRules.str(R.string.PuregramChildInfo));
        add(childInfo);
        refresh();

        final HeaderCell timerHeader = new HeaderCell(getParentActivity());
        timerHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        timerHeader.setText(PuregramRules.str(R.string.PuregramTimerMode));
        add(timerHeader);

        timerModeCell = new TextCheckCell(getParentActivity());
        timerModeCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        timerModeCell.setTextAndCheck(PuregramRules.str(R.string.PuregramTimerSwitch),
                PuregramLock.isTimerMode(), true);
        timerModeCell.setOnClickListener(v -> onTimerModeClicked());
        add(timerModeCell);

        timerModeStatus = new TextSettingsCell(getParentActivity());
        timerModeStatus.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        timerModeStatus.setOnClickListener(v -> {
            PuregramLock.cancelTimerOnRequest();
            refresh();
        });
        add(timerModeStatus);

        final TextInfoPrivacyCell timerInfo = new TextInfoPrivacyCell(getParentActivity());
        timerInfo.setText(PuregramRules.str(R.string.PuregramTimerInfo));
        add(timerInfo);
        refresh();

        final HeaderCell wordsHeader = new HeaderCell(getParentActivity());
        wordsHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        wordsHeader.setText(PuregramRules.str(R.string.PuregramControlWords));
        add(wordsHeader);

        wordsCell = new TextSettingsCell(getParentActivity());
        wordsCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        wordsCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlWordsEdit),
                String.valueOf(visibleCustomWords().size()), true);
        wordsCell.setOnClickListener(v -> onWordsClicked());
        add(wordsCell);

        final TextInfoPrivacyCell wordsInfo = new TextInfoPrivacyCell(getParentActivity());
        wordsInfo.setText(PuregramRules.str(R.string.PuregramControlWordsInfo));
        add(wordsInfo);

        adultCell = new TextCheckCell(getParentActivity());
        adultCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        adultCell.setTextAndCheck(PuregramRules.str(R.string.PuregramControlAdult),
                PuregramLock.adultFilter(), true);
        adultCell.setOnClickListener(v -> onAdultClicked());
        add(adultCell);

        final TextInfoPrivacyCell adultInfo = new TextInfoPrivacyCell(getParentActivity());
        adultInfo.setText(PuregramRules.str(R.string.PuregramControlAdultInfo));
        add(adultInfo);

        final HeaderCell chatsHeader = new HeaderCell(getParentActivity());
        chatsHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        chatsHeader.setText(PuregramRules.str(R.string.PuregramChatsHeader));
        add(chatsHeader);

        chatsCell = new TextSettingsCell(getParentActivity());
        chatsCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        chatsCell.setTextAndValue(PuregramRules.str(R.string.PuregramChatsRow), chatsLabel(), true);
        chatsCell.setOnClickListener(v -> presentFragment(new PuregramChatsActivity()));
        add(chatsCell);

        final TextInfoPrivacyCell chatsInfo = new TextInfoPrivacyCell(getParentActivity());
        chatsInfo.setText(PuregramRules.str(R.string.PuregramChatsInfo));
        add(chatsInfo);

        final HeaderCell helpHeader = new HeaderCell(getParentActivity());
        helpHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        helpHeader.setText(PuregramRules.str(R.string.PuregramHelpHeader));
        add(helpHeader);

        helperCell = new TextSettingsCell(getParentActivity());
        helperCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        helperCell.setTextAndValue(PuregramRules.str(R.string.PuregramHelpRow), helperLabel(), true);
        helperCell.setOnClickListener(v -> onHelperClicked());
        add(helperCell);

        helperStatus = new TextSettingsCell(getParentActivity());
        helperStatus.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        helperStatus.setOnClickListener(v -> {
            PuregramHelp.getInstance().cancelChange();
            refresh();
        });
        add(helperStatus);

        final TextInfoPrivacyCell helpInfo = new TextInfoPrivacyCell(getParentActivity());
        helpInfo.setText(PuregramRules.str(R.string.PuregramHelpInfo));
        add(helpInfo);

        final ScrollView scroll = new ScrollView(getParentActivity());
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        frameLayout.addView(scroll, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private void add(View cell) {
        content.addView(cell, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onPause() {
        AndroidUtilities.cancelRunOnUIThread(refreshSafeModeStatus);
        super.onPause();
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(refreshSafeModeStatus);
        super.onFragmentDestroy();
    }

    private void refresh() {
        AndroidUtilities.cancelRunOnUIThread(refreshSafeModeStatus);
        final long safeLeft = updateModeStatus(safeModeCell, safeModeStatus,
                PuregramLock.isSafeMode(), PuregramLock.hasSafeOffRequest(), PuregramLock.safeOffRemainingMs(), false);
        final long childLeft = updateModeStatus(childModeCell, childModeStatus,
                PuregramLock.isChildMode(), PuregramLock.hasChildOffRequest(), PuregramLock.childOffRemainingMs(), false);
        final long timerLeft = updateModeStatus(timerModeCell, timerModeStatus,
                PuregramLock.isTimerMode(), PuregramLock.hasTimerOnRequest(), PuregramLock.timerOnRemainingMs(),
                true);
        final long helperLeft = updateHelperStatus();
        final long next = Math.min(helperLeft, Math.min(timerLeft, Math.min(safeLeft, childLeft)));
        if (next != Long.MAX_VALUE && !isPaused()) {
            AndroidUtilities.runOnUIThread(refreshSafeModeStatus, Math.min(60_000L, next));
        }
        if (lockCell != null) {
            lockCell.setChecked(PuregramLock.isEnabled());
        }
        if (passwordCell != null) {
            passwordCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlPassword),
                    PuregramLock.hasPassword()
                            ? PuregramRules.str(R.string.PuregramControlPasswordSet)
                            : PuregramRules.str(R.string.PuregramControlPasswordNotSet),
                    true);
        }
        if (waitCell != null) {
            waitCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlWait),
                    waitLabel(), true);
        }
        if (wordsCell != null) {
            wordsCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlWordsEdit),
                    String.valueOf(visibleCustomWords().size()), true);
        }
        if (adultCell != null) {
            adultCell.setChecked(PuregramLock.adultFilter());
        }
        if (chatsCell != null) {
            chatsCell.setTextAndValue(PuregramRules.str(R.string.PuregramChatsRow), chatsLabel(), true);
        }
    }

    /** "3 of 12 approved" — read-only, and never starts a wait. */
    private String chatsLabel() {
        final ArrayList<PuregramRules.ChatEntry> chats =
                PuregramRules.getInstance().lockableChats(currentAccount);
        int approved = 0;
        for (PuregramRules.ChatEntry chat : chats) {
            if (chat.approved) {
                approved++;
            }
        }
        return LocaleController.formatString(R.string.PuregramChatsCount, approved, chats.size());
    }

    private long updateModeStatus(TextCheckCell cell, TextSettingsCell status,
            boolean enabled, boolean requested, long left, boolean turningOn) {
        if (cell == null || status == null) {
            return Long.MAX_VALUE;
        }
        cell.setChecked(enabled);
        final boolean pending = requested && (turningOn ? !enabled : enabled);
        status.setVisibility(pending ? View.VISIBLE : View.GONE);
        if (pending) {
            status.setTextAndValue(PuregramRules.str(R.string.PuregramWaitCancel),
                    left == 0 ? PuregramRules.str(turningOn ? R.string.PuregramTimerReady : R.string.PuregramSafeReady)
                            : PuregramRules.formatWait(left), true);
        }
        return pending && left > 0 ? left : Long.MAX_VALUE;
    }

    /** The helper number and, when a change is waiting, its own countdown line. */
    private long updateHelperStatus() {
        if (helperCell != null) {
            helperCell.setTextAndValue(PuregramRules.str(R.string.PuregramHelpRow), helperLabel(), true);
        }
        if (helperStatus == null) {
            return Long.MAX_VALUE;
        }
        final boolean pending = PuregramHelp.getInstance().hasChangeRequest();
        helperStatus.setVisibility(pending ? View.VISIBLE : View.GONE);
        if (!pending) {
            return Long.MAX_VALUE;
        }
        final long left = PuregramHelp.getInstance().changeRemainingMs();
        helperStatus.setTextAndValue(PuregramRules.str(R.string.PuregramHelpChangeCancel),
                left == 0 ? PuregramRules.str(R.string.PuregramHelpChangeReady)
                        : LocaleController.formatString(R.string.PuregramHelpChangeWait,
                        PuregramRules.formatWait(left)),
                true);
        return left > 0 ? left : Long.MAX_VALUE;
    }

    private String helperLabel() {
        final String phone = PuregramHelp.phone();
        return TextUtils.isEmpty(phone)
                ? PuregramRules.str(R.string.PuregramHelpNotSet) : phone;
    }

    // ── Ask for help: the number ────────────────────────────────────────────

    /**
     * The number decides who can open chats, so it sits behind the same door as
     * the other protected settings: the password, and the wait before it moves.
     */
    private void onHelperClicked() {
        if (getParentActivity() == null) {
            return;
        }
        final android.app.Activity activity = getParentActivity();
        if (PuregramLock.isEnabled() && PuregramLock.hasPassword()) {
            PuregramLock.promptPassword(activity, accepted -> {
                if (accepted) {
                    editHelperNumber();
                }
            });
        } else {
            editHelperNumber();
        }
    }

    private void editHelperNumber() {
        final android.app.Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final String current = PuregramHelp.phone();
        final String pending = PuregramHelp.getInstance().pendingPhone();
        final EditText field = new EditText(activity);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setBackgroundDrawable(null);
        field.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        field.setSingleLine(true);
        field.setHint(PuregramRules.str(R.string.PuregramHelpPhoneHint));
        field.setText(TextUtils.isEmpty(pending) || PuregramHelp.REMOVE.equals(pending) ? current : pending);
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);

        final AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(PuregramRules.str(R.string.PuregramHelpPhoneTitle))
                .setMessage(PuregramRules.str(R.string.PuregramHelpPhoneInfo))
                .setView(field)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlPasswordSave), (d, w) -> {
                    d.dismiss();
                    saveHelperNumber(field.getText() == null ? "" : field.getText().toString());
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel), (d, w) -> d.dismiss());
        if (!TextUtils.isEmpty(current)) {
            builder.setNeutralButton(PuregramRules.str(R.string.PuregramHelpRemove), (d, w) -> {
                d.dismiss();
                applyHelperNumber(PuregramHelp.REMOVE);
            });
        }
        showDialog(builder.create());
    }

    private void saveHelperNumber(String raw) {
        final String value = TextUtils.isEmpty(raw.trim())
                ? PuregramHelp.REMOVE : PuregramHelp.normalizePhone(raw);
        if (TextUtils.isEmpty(value)) {
            toast(PuregramRules.str(R.string.PuregramHelpPhoneBad));
            return;
        }
        applyHelperNumber(value);
    }

    /** The first number needs the password only; moving it also takes the wait. */
    private void applyHelperNumber(String value) {
        if (TextUtils.isEmpty(PuregramHelp.phone())) {
            PuregramHelp.getInstance().setPhoneNow(value);
            toast(PuregramRules.str(R.string.PuregramHelpChanged));
            refresh();
            return;
        }
        final int result = PuregramHelp.getInstance().requestChangeAfterPassword(value);
        if (result == PuregramHelp.CHANGE_STARTED) {
            toast(LocaleController.formatString(R.string.PuregramHelpChangeStarted,
                    PuregramRules.formatWait(PuregramLock.waitMs())));
        } else if (result == PuregramHelp.CHANGE_WAITING) {
            toast(LocaleController.formatString(R.string.PuregramHelpChangeWait,
                    PuregramRules.formatWait(PuregramHelp.getInstance().changeRemainingMs())));
        } else if (result == PuregramHelp.CHANGE_DONE) {
            toast(PuregramRules.str(R.string.PuregramHelpChanged));
        }
        refresh();
    }

    private String waitLabel() {
        final long weeks = Math.max(1L, Math.round((double) PuregramLock.waitMs() / PuregramLock.WEEK_MS));
        switch ((int) weeks) {
            case 2:
                return PuregramRules.str(R.string.PuregramWeek2);
            case 3:
                return PuregramRules.str(R.string.PuregramWeek3);
            case 4:
                return PuregramRules.str(R.string.PuregramWeek4);
            default:
                return PuregramRules.str(R.string.PuregramWeek1);
        }
    }

    // ── The switch ──────────────────────────────────────────────────────────

    private void onLockClicked() {
        if (getParentActivity() == null) {
            return;
        }
        final boolean turningOn = !PuregramLock.isEnabled();
        if (turningOn) {
            if (!PuregramLock.hasPassword()) {
                // A lock without a password is not a lock: ask for one first.
                PuregramLock.promptNewPassword(getParentActivity(), password -> {
                    PuregramLock.setEnabled(true);
                    refresh();
                    toast(PuregramRules.str(R.string.PuregramControlEnabled));
                });
                return;
            }
            PuregramLock.setEnabled(true);
            refresh();
            toast(PuregramRules.str(R.string.PuregramControlEnabled));
            return;
        }
        // Turning it off is the one action that must never be a stray tap.
        PuregramLock.promptPassword(getParentActivity(), accepted -> {
            if (accepted) {
                PuregramLock.setEnabled(false);
                refresh();
                toast(PuregramRules.str(R.string.PuregramControlDisabled));
            } else if (lockCell != null) {
                lockCell.setChecked(true);
            }
        });
    }

    private void refreshSafeModeAccounts() {
        for (int account = 0; account < org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT; account++) {
            PuregramRules.refreshSafeModeAccount(account);
        }
        refresh();
    }

    private void onSafeModeClicked() {
        if (getParentActivity() == null) {
            return;
        }
        if (!PuregramLock.isSafeMode()) {
            if (!PuregramLock.hasPassword()) {
                PuregramLock.promptNewPassword(getParentActivity(), password -> {
                    PuregramLock.enableSafeMode();
                    refreshSafeModeAccounts();
                });
            } else {
                PuregramLock.enableSafeMode();
                refreshSafeModeAccounts();
            }
            return;
        }
        if (PuregramLock.safeOffRemainingMs() > 0) {
            toast(LocaleController.formatString(R.string.PuregramSafeWait,
                    PuregramRules.formatWait(PuregramLock.safeOffRemainingMs())));
            return;
        }
        PuregramLock.promptPassword(getParentActivity(), accepted -> {
            if (!accepted) {
                refresh();
                return;
            }
            final int result = PuregramLock.requestSafeOffAfterPassword();
            if (result == PuregramLock.SAFE_OFF_DONE) {
                refreshSafeModeAccounts();
            } else {
                toast(LocaleController.formatString(R.string.PuregramSafeWait,
                        PuregramRules.formatWait(PuregramLock.safeOffRemainingMs())));
                refresh();
            }
        });
    }

    private void onChildModeClicked() {
        if (getParentActivity() == null) {
            return;
        }
        if (!PuregramLock.isChildMode()) {
            if (!PuregramLock.hasPassword()) {
                PuregramLock.promptNewPassword(getParentActivity(), password -> {
                    PuregramLock.enableChildMode();
                    refreshSafeModeAccounts();
                });
            } else {
                PuregramLock.enableChildMode();
                refreshSafeModeAccounts();
            }
            return;
        }
        if (PuregramLock.childOffRemainingMs() > 0) {
            toast(LocaleController.formatString(R.string.PuregramChildWait,
                    PuregramRules.formatWait(PuregramLock.childOffRemainingMs())));
            return;
        }
        PuregramLock.promptPassword(getParentActivity(), accepted -> {
            if (!accepted) {
                refresh();
                return;
            }
            final int result = PuregramLock.requestChildOffAfterPassword();
            if (result == PuregramLock.SAFE_OFF_DONE) {
                refreshSafeModeAccounts();
            } else {
                toast(LocaleController.formatString(R.string.PuregramChildWait,
                        PuregramRules.formatWait(PuregramLock.childOffRemainingMs())));
                refresh();
            }
        });
    }

    private void onTimerModeClicked() {
        if (getParentActivity() == null) {
            return;
        }
        if (PuregramLock.isTimerMode()) {
            PuregramRules.getInstance().turnChatTimersOff();
            refresh();
            toast(PuregramRules.str(R.string.PuregramTimerOff));
            return;
        }
        if (PuregramLock.timerOnRemainingMs() > 0) {
            showTimerModeWait();
            return;
        }
        if (!PuregramLock.hasPassword()) {
            toast(PuregramRules.str(R.string.PuregramTimerSetPassword));
            return;
        }
        PuregramLock.promptPassword(getParentActivity(), accepted -> {
            if (accepted) {
                final int result = PuregramRules.getInstance().turnChatTimersOnAfterPassword();
                if (result != PuregramLock.SAFE_OFF_DONE) {
                    showTimerModeWait();
                }
            }
            refresh();
        });
    }

    private void showTimerModeWait() {
        toast(LocaleController.formatString(R.string.PuregramTimerWait,
                PuregramRules.formatWait(PuregramLock.timerOnRemainingMs())));
    }

    // ── The password ────────────────────────────────────────────────────────

    private void onPasswordClicked() {
        if (getParentActivity() == null) {
            return;
        }
        if (!PuregramLock.hasPassword()) {
            askNewPassword();
            return;
        }
        PuregramLock.promptPassword(getParentActivity(), accepted -> {
            if (accepted) {
                askNewPassword();
            }
        });
    }

    private void askNewPassword() {
        if (getParentActivity() == null) {
            return;
        }
        PuregramLock.promptNewPassword(getParentActivity(), password -> refresh());
    }

    // ── The wait ────────────────────────────────────────────────────────────

    private void onWaitClicked() {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlWait))
                .setItems(new CharSequence[]{
                        PuregramRules.str(R.string.PuregramWeek1),
                        PuregramRules.str(R.string.PuregramWeek2),
                        PuregramRules.str(R.string.PuregramWeek3),
                        PuregramRules.str(R.string.PuregramWeek4),
                }, (dialog, which) -> {
                    PuregramLock.setWaitMs((which + 1) * PuregramLock.WEEK_MS);
                    refresh();
                    dialog.dismiss();
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    // ── The adult-content pack ──────────────────────────────────────────────

    /**
     * The switch. Turning it on the first time is the one moment worth stopping
     * him: the pack is a wide net, and a wrong block here is permanent.
     */
    private void onAdultClicked() {
        if (getParentActivity() == null) {
            return;
        }
        if (PuregramLock.adultFilter()) {
            PuregramLock.setAdultFilter(false);
            refresh();
            toast(PuregramRules.str(R.string.PuregramControlAdultOff));
            return;
        }
        if (PuregramLock.adultWarned()) {
            PuregramLock.setAdultFilter(true);
            refresh();
            toast(PuregramRules.str(R.string.PuregramControlAdultOn));
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlAdultWarnTitle))
                .setMessage(PuregramRules.str(R.string.PuregramControlAdultWarn))
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlAdultWarnOn),
                        (dialog, which) -> {
                            dialog.dismiss();
                            PuregramLock.setAdultWarned(true);
                            PuregramLock.setAdultFilter(true);
                            refresh();
                            toast(PuregramRules.str(R.string.PuregramControlAdultOn));
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> {
                            dialog.dismiss();
                            if (adultCell != null) {
                                adultCell.setChecked(false);
                            }
                        })
                .create());
    }

    // ── The words ───────────────────────────────────────────────────────────

    /**
     * The list itself, one word per row. Tapping a word removes it (with a
     * confirmation, because a word he removes stops protecting him), and the
     * buttons add a word or put the built-in list back.
     */
    private static boolean isBuiltInForm(String word) {
        final String form = PuregramWords.normalize(PuregramWords.fold(word));
        if (PuregramWords.isExtraBuiltInForm(word)) {
            return true;
        }
        for (String root : PuregramLock.defaultWords()) {
            if (PuregramWords.previewVariants(root).contains(form)) {
                return true;
            }
        }
        for (String builtIn : PuregramWords.adultEntries().values()) {
            if (PuregramWords.normalize(PuregramWords.fold(builtIn)).equals(form)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> visibleCustomWords() {
        final List<String> visible = new ArrayList<>();
        for (String word : PuregramLock.words()) {
            if (!isBuiltInForm(word)) {
                visible.add(word);
            }
        }
        return visible;
    }

    private void onWordsClicked() {
        if (getParentActivity() == null) {
            return;
        }
        final List<String> words = visibleCustomWords();
        final CharSequence[] items = new CharSequence[words.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = words.get(i);
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlWords))
                .setItems(items, (dialog, which) -> {
                    dialog.dismiss();
                    confirmRemoveWord(words.get(which));
                })
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlAddWord),
                        (dialog, which) -> {
                            dialog.dismiss();
                            promptNewWord();
                        })
                .setNeutralButton(PuregramRules.str(R.string.PuregramControlWordsReset),
                        (dialog, which) -> {
                            dialog.dismiss();
                            PuregramLock.setWords(PuregramLock.defaultWords());
                            PuregramLock.clearExclusions();
                            refresh();
                            toast(PuregramRules.str(R.string.PuregramControlSaved));
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    private void confirmRemoveWord(final String word) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlWords))
                .setMessage(LocaleController.formatString(
                        R.string.PuregramControlWordRemoveConfirm, word))
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlWordRemove),
                        (dialog, which) -> {
                            dialog.dismiss();
                            final List<String> next = new ArrayList<>();
                            for (String existing : PuregramLock.words()) {
                                if (!existing.equals(word)) {
                                    next.add(existing);
                                }
                            }
                            PuregramLock.setWords(next);
                            PuregramLock.forgetExclusions(word);
                            refresh();
                            toast(PuregramRules.str(R.string.PuregramControlWordRemoved));
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    private void promptNewWord() {
        if (getParentActivity() == null) {
            return;
        }
        final LinearLayout layout = new LinearLayout(getParentActivity());
        layout.setOrientation(LinearLayout.VERTICAL);
        final EditText field = new EditText(getParentActivity());
        field.setSingleLine(true);
        field.setHint(PuregramRules.str(R.string.PuregramControlWordTitle));
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        layout.addView(field, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlAddWord))
                .setMessage(PuregramRules.str(R.string.PuregramControlWordAddInfo))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlNext),
                        (dialog, which) -> {
                            dialog.dismiss();
                            final String word = field.getText() == null
                                    ? "" : field.getText().toString().trim();
                            if (word.isEmpty()) {
                                return;
                            }
                            showVariants(word);
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    /**
     * Everything this one word would block, before it is saved. He can untick
     * any spelling he does not want caught — the screen exists because a wrong
     * match is permanent, and only he knows which spellings are innocent.
     */
    private void showVariants(final String word) {
        if (getParentActivity() == null) {
            return;
        }
        final List<String> variants = PuregramWords.previewVariants(word);
        if (variants.isEmpty()) {
            toast(PuregramRules.str(R.string.PuregramControlWordEmpty));
            return;
        }
        if (isBuiltInForm(word)) {
            // Keep the save explicit without repeating the built-in word.
            showDialog(new AlertDialog.Builder(getParentActivity())
                    .setTitle(PuregramRules.str(R.string.PuregramControlWordVariants))
                    .setMessage(PuregramRules.str(R.string.PuregramControlWordsInfo))
                    .setPositiveButton(PuregramRules.str(R.string.PuregramControlSave),
                            (dialog, which) -> {
                                dialog.dismiss();
                                saveWord(word, new ArrayList<>());
                            })
                    .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                            (dialog, which) -> dialog.dismiss())
                    .create());
            return;
        }
        variants.removeIf(PuregramControlActivity::isBuiltInForm);
        if (variants.isEmpty()) {
            toast(PuregramRules.str(R.string.PuregramControlWordEmpty));
            return;
        }
        final LinearLayout list = new LinearLayout(getParentActivity());
        list.setOrientation(LinearLayout.VERTICAL);
        final List<TextCheckCell> cells = new ArrayList<>();
        for (int i = 0; i < variants.size(); i++) {
            final TextCheckCell cell = new TextCheckCell(getParentActivity());
            cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            cell.setTextAndCheck(variants.get(i), true, i < variants.size() - 1);
            list.addView(cell, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cells.add(cell);
        }
        final ScrollView scroll = new ScrollView(getParentActivity());
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(320)));

        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlWordVariants))
                .setMessage(LocaleController.formatString(
                        R.string.PuregramControlWordVariantsInfo, word))
                .setView(scroll)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlSave),
                        (dialog, which) -> {
                            dialog.dismiss();
                            final List<String> unchecked = new ArrayList<>();
                            for (int i = 0; i < variants.size(); i++) {
                                if (!cells.get(i).getCheckBox().isChecked()) {
                                    unchecked.add(variants.get(i));
                                }
                            }
                            saveWord(word, unchecked);
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    private void saveWord(String word, List<String> unchecked) {
        final List<String> words = new ArrayList<>(PuregramLock.words());
        if (!words.contains(word)) {
            words.add(word);
        }
        PuregramLock.setWords(words);
        PuregramLock.forgetExclusions(word);
        final java.util.Set<String> excluded = PuregramLock.excluded();
        for (String variant : unchecked) {
            excluded.add(word + "\t" + variant);
        }
        PuregramLock.setExcluded(excluded);
        refresh();
        toast(PuregramRules.str(R.string.PuregramControlWordSaved));
    }

    private void toast(String text) {
        if (getParentActivity() != null) {
            android.widget.Toast.makeText(getParentActivity(), text,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
