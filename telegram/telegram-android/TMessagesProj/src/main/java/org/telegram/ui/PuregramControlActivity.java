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
    private TextSettingsCell adultFormsCell;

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

        if (PuregramLock.isEnabled() && PuregramLock.hasPassword()) {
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

        final HeaderCell wordsHeader = new HeaderCell(getParentActivity());
        wordsHeader.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        wordsHeader.setText(PuregramRules.str(R.string.PuregramControlWords));
        add(wordsHeader);

        wordsCell = new TextSettingsCell(getParentActivity());
        wordsCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        wordsCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlWordsEdit),
                String.valueOf(PuregramLock.words().size()), true);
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

        adultFormsCell = new TextSettingsCell(getParentActivity());
        adultFormsCell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        adultFormsCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlAdultForms),
                adultFormsLabel(), true);
        adultFormsCell.setOnClickListener(v -> onAdultFormsClicked());
        add(adultFormsCell);

        final TextInfoPrivacyCell adultInfo = new TextInfoPrivacyCell(getParentActivity());
        adultInfo.setText(PuregramRules.str(R.string.PuregramControlAdultInfo));
        add(adultInfo);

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

    private void refresh() {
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
                    String.valueOf(PuregramLock.words().size()), true);
        }
        if (adultCell != null) {
            adultCell.setChecked(PuregramLock.adultFilter());
        }
        if (adultFormsCell != null) {
            adultFormsCell.setTextAndValue(PuregramRules.str(R.string.PuregramControlAdultForms),
                    adultFormsLabel(), true);
        }
    }

    /** How many pack forms are still blocking: everything he has not unticked. */
    private String adultFormsLabel() {
        final int left = Math.max(0, PuregramWords.adultFormCount() - PuregramLock.adultExcluded().size());
        return String.valueOf(left);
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

    /**
     * The pack itself, one row per form, ticked unless he has unticked it.
     * Unticking is stored on its own, so it survives the switch going off and on.
     */
    private void onAdultFormsClicked() {
        if (getParentActivity() == null) {
            return;
        }
        final java.util.LinkedHashMap<String, String> entries = PuregramWords.adultEntries();
        final java.util.Set<String> excluded = PuregramLock.adultExcluded();
        final List<String> keys = new ArrayList<>(entries.keySet());
        final List<String> labels = new ArrayList<>(entries.values());

        final LinearLayout list = new LinearLayout(getParentActivity());
        list.setOrientation(LinearLayout.VERTICAL);
        final List<TextCheckCell> cells = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            final TextCheckCell cell = new TextCheckCell(getParentActivity());
            cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            cell.setTextAndCheck(labels.get(i), !excluded.contains(keys.get(i)),
                    i < labels.size() - 1);
            list.addView(cell, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            cells.add(cell);
        }
        final ScrollView scroll = new ScrollView(getParentActivity());
        scroll.addView(list, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(360)));

        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramControlAdultFormsTitle))
                .setMessage(LocaleController.formatString(
                        R.string.PuregramControlAdultFormsInfo, labels.size()))
                .setView(scroll)
                .setPositiveButton(PuregramRules.str(R.string.PuregramControlSave),
                        (dialog, which) -> {
                            dialog.dismiss();
                            final java.util.Set<String> next = new java.util.HashSet<>();
                            for (int i = 0; i < keys.size(); i++) {
                                if (!cells.get(i).getCheckBox().isChecked()) {
                                    next.add(keys.get(i));
                                }
                            }
                            PuregramLock.setAdultExcluded(next);
                            refresh();
                            toast(PuregramRules.str(R.string.PuregramControlSaved));
                        })
                .setNeutralButton(PuregramRules.str(R.string.PuregramControlAdultTickAll),
                        (dialog, which) -> {
                            dialog.dismiss();
                            PuregramLock.clearAdultExcluded();
                            refresh();
                            toast(PuregramRules.str(R.string.PuregramControlSaved));
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    // ── The words ───────────────────────────────────────────────────────────

    /**
     * The list itself, one word per row. Tapping a word removes it (with a
     * confirmation, because a word he removes stops protecting him), and the
     * buttons add a word or put the built-in list back.
     */
    private void onWordsClicked() {
        if (getParentActivity() == null) {
            return;
        }
        final List<String> words = PuregramLock.words();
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
                            final List<String> words = new ArrayList<>(PuregramLock.words());
                            if (!words.contains(word)) {
                                words.add(word);
                            }
                            PuregramLock.setWords(words);
                            PuregramLock.forgetExclusions(word);
                            final java.util.Set<String> excluded = PuregramLock.excluded();
                            for (int i = 0; i < variants.size(); i++) {
                                if (!cells.get(i).getCheckBox().isChecked()) {
                                    excluded.add(word + "\t" + variants.get(i));
                                }
                            }
                            PuregramLock.setExcluded(excluded);
                            refresh();
                            toast(PuregramRules.str(R.string.PuregramControlWordSaved));
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (dialog, which) -> dialog.dismiss())
                .create());
    }

    private void toast(String text) {
        if (getParentActivity() != null) {
            android.widget.Toast.makeText(getParentActivity(), text,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
