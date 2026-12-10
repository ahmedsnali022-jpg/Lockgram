package org.telegram.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.PuregramPassbox;
import org.telegram.messenger.PuregramRules;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.List;

/**
 * Puregram — the passbox screen.
 *
 * <p>Four faces of the same box: not turned on yet, locked (password, or start
 * the countdown), counting (time left, and a cancel that puts it back to zero),
 * and open (the list plus the controls). It never shows an entry while the box
 * is locked, because the point of the thing is that the passwords are not one
 * tap away.
 */
public class PuregramPassboxActivity extends BaseFragment {

    private FrameLayout frameLayout;
    private LinearLayout content;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        return true;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(PuregramRules.str(R.string.PuregramPassbox));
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

        build();
        return fragmentView;
    }

    private void build() {
        if (frameLayout == null) {
            return;
        }
        frameLayout.removeAllViews();

        content = new LinearLayout(getParentActivity());
        content.setOrientation(LinearLayout.VERTICAL);

        final int state = PuregramPassbox.state();
        if (state == PuregramPassbox.OFF) {
            buildOff();
        } else if (state == PuregramPassbox.SETUP || state == PuregramPassbox.OPEN) {
            buildOpen();
        } else {
            buildLocked(state);
        }

        final ScrollView scroll = new ScrollView(getParentActivity());
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        frameLayout.addView(scroll, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    // ── Not turned on ───────────────────────────────────────────────────────

    private void buildOff() {
        final TextInfoPrivacyCell intro = new TextInfoPrivacyCell(getParentActivity());
        intro.setText(PuregramRules.str(R.string.PuregramPassboxIntro));
        add(intro);

        add(header(PuregramRules.str(R.string.PuregramPassboxSettings)));

        add(row(PuregramRules.str(R.string.PuregramPassboxWait),
                PuregramPassbox.durationLabel(PuregramPassbox.waitMs()),
                v -> pickDuration()));

        final TextInfoPrivacyCell note = new TextInfoPrivacyCell(getParentActivity());
        note.setText(PuregramRules.str(R.string.PuregramPassboxWaitInfo));
        add(note);

        add(row(PuregramRules.str(R.string.PuregramPassboxStart), "", v -> activate()));
    }

    /** Turning it on means choosing the password first: no password, no lock. */
    private void activate() {
        if (getParentActivity() == null) {
            return;
        }
        PuregramPassbox.promptNewPassword(getParentActivity(), password -> {
            PuregramPassbox.setState(PuregramPassbox.SETUP);
            toast(PuregramRules.str(R.string.PuregramPassboxStarted));
            build();
        });
    }

    // ── Locked / counting ───────────────────────────────────────────────────

    private void buildLocked(int state) {
        final TextInfoPrivacyCell locked = new TextInfoPrivacyCell(getParentActivity());
        locked.setText(PuregramRules.str(R.string.PuregramPassboxLocked));
        add(locked);

        final TextInfoPrivacyCell info = new TextInfoPrivacyCell(getParentActivity());
        if (state == PuregramPassbox.COUNTING) {
            info.setText(LocaleController.formatString(R.string.PuregramPassboxRemaining,
                    PuregramPassbox.formatRemaining(PuregramPassbox.remainingMs())));
        } else {
            info.setText(LocaleController.formatString(R.string.PuregramPassboxArmedInfo,
                    PuregramPassbox.durationLabel(PuregramPassbox.waitMs())));
        }
        add(info);

        add(row(PuregramRules.str(R.string.PuregramPassboxUnlock), "", v -> unlock()));

        if (state == PuregramPassbox.COUNTING) {
            add(row(PuregramRules.str(R.string.PuregramPassboxCancelCountdown), "",
                    v -> cancelCountdown()));
        } else {
            add(row(PuregramRules.str(R.string.PuregramPassboxStartCountdown), "",
                    v -> startCountdown()));
        }

        final TextInfoPrivacyCell tail = new TextInfoPrivacyCell(getParentActivity());
        tail.setText(PuregramRules.str(state == PuregramPassbox.COUNTING
                ? R.string.PuregramPassboxCountingInfo
                : R.string.PuregramPassboxStartInfo));
        add(tail);
    }

    private void unlock() {
        if (getParentActivity() == null) {
            return;
        }
        PuregramPassbox.promptPassword(getParentActivity(), accepted -> {
            if (accepted) {
                // The dialog has already checked the password; this only opens.
                PuregramPassbox.markOpen();
                build();
            }
        });
    }

    private void startCountdown() {
        if (PuregramPassbox.startCountdown()) {
            toast(LocaleController.formatString(R.string.PuregramPassboxCountdownStarted,
                    PuregramPassbox.durationLabel(PuregramPassbox.waitMs())));
            build();
        }
    }

    private void cancelCountdown() {
        if (PuregramPassbox.cancelCountdown()) {
            toast(PuregramRules.str(R.string.PuregramPassboxCountdownCancelled));
            build();
        }
    }

    // ── Open ────────────────────────────────────────────────────────────────

    private void buildOpen() {
        final List<PuregramPassbox.Entry> entries = PuregramPassbox.entries();

        add(header(PuregramRules.str(R.string.PuregramPassboxEntries)));

        if (entries.isEmpty()) {
            final TextInfoPrivacyCell empty = new TextInfoPrivacyCell(getParentActivity());
            empty.setText(PuregramRules.str(R.string.PuregramPassboxEmpty));
            add(empty);
        } else {
            for (final PuregramPassbox.Entry e : entries) {
                final String value = TextUtils.isEmpty(e.username) ? "" : e.username;
                final TextSettingsCell cell = row(e.title, value, v -> editEntry(e));
                cell.setOnLongClickListener(v -> {
                    confirmDelete(e);
                    return true;
                });
                add(cell);
            }
        }

        add(row(PuregramRules.str(R.string.PuregramPassboxAdd), "", v -> editEntry(null)));

        add(header(PuregramRules.str(R.string.PuregramPassboxSettings)));

        add(row(PuregramRules.str(R.string.PuregramPassboxWait),
                PuregramPassbox.durationLabel(PuregramPassbox.waitMs()),
                v -> pickDuration()));

        add(row(PuregramRules.str(R.string.PuregramPassboxChangePassword), "",
                v -> changePassword()));

        add(row(PuregramRules.str(R.string.PuregramPassboxSeal), "", v -> confirmLock()));

        final TextInfoPrivacyCell lockInfo = new TextInfoPrivacyCell(getParentActivity());
        lockInfo.setText(PuregramRules.str(R.string.PuregramPassboxSealInfo));
        add(lockInfo);

        add(header(PuregramRules.str(R.string.PuregramPassboxBackup)));

        add(row(PuregramRules.str(R.string.PuregramPassboxExport), "", v -> exportNow()));
        add(row(PuregramRules.str(R.string.PuregramPassboxImport), "", v -> importNow()));

        final TextInfoPrivacyCell backup = new TextInfoPrivacyCell(getParentActivity());
        backup.setText(PuregramRules.str(R.string.PuregramPassboxBackupInfo));
        add(backup);
    }

    private void confirmLock() {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramPassboxSeal))
                .setMessage(LocaleController.formatString(R.string.PuregramPassboxSealConfirm,
                        PuregramPassbox.durationLabel(PuregramPassbox.waitMs())))
                .setPositiveButton(PuregramRules.str(R.string.PuregramPassboxSeal),
                        (d, w) -> {
                            PuregramPassbox.lock();
                            toast(PuregramRules.str(R.string.PuregramPassboxSealed));
                            build();
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    private void changePassword() {
        if (getParentActivity() == null) {
            return;
        }
        PuregramPassbox.promptPassword(getParentActivity(), accepted -> {
            if (!accepted) {
                return;
            }
            PuregramPassbox.promptNewPassword(getParentActivity(), password -> {
                toast(PuregramRules.str(R.string.PuregramControlPasswordSaved));
                build();
            });
        });
    }

    // ── One entry ───────────────────────────────────────────────────────────

    private void editEntry(final PuregramPassbox.Entry existing) {
        if (getParentActivity() == null) {
            return;
        }
        final boolean fresh = existing == null;
        final PuregramPassbox.Entry entry = fresh
                ? new PuregramPassbox.Entry(PuregramPassbox.newEntryId())
                : existing;

        final LinearLayout layout = new LinearLayout(getParentActivity());
        layout.setOrientation(LinearLayout.VERTICAL);

        final EditText title = field(PuregramRules.str(R.string.PuregramPassboxTitle), false);
        final EditText user = field(PuregramRules.str(R.string.PuregramPassboxUsername), false);
        final EditText pass = field(PuregramRules.str(R.string.PuregramPassboxPassword), false);
        final EditText note = field(PuregramRules.str(R.string.PuregramPassboxNote), true);
        title.setText(entry.title == null ? "" : entry.title);
        user.setText(entry.username == null ? "" : entry.username);
        pass.setText(entry.password == null ? "" : entry.password);
        note.setText(entry.note == null ? "" : entry.note);
        layout.addView(title, wrap());
        layout.addView(user, wrap());
        layout.addView(pass, wrap());
        layout.addView(note, wrap());

        final AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(fresh
                        ? R.string.PuregramPassboxAdd
                        : R.string.PuregramPassboxEdit))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramPassboxSave), (d, w) -> {
                    d.dismiss();
                    entry.title = text(title);
                    entry.username = text(user);
                    entry.password = text(pass);
                    entry.note = text(note);
                    if (TextUtils.isEmpty(entry.title)) {
                        toast(PuregramRules.str(R.string.PuregramPassboxTitleNeeded));
                        return;
                    }
                    if (fresh) {
                        PuregramPassbox.addEntry(entry);
                    } else {
                        PuregramPassbox.updateEntry(entry);
                    }
                    toast(PuregramRules.str(R.string.PuregramPassboxSaved));
                    build();
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss());
        if (!fresh) {
            b.setNeutralButton(PuregramRules.str(R.string.PuregramPassboxCopy), (d, w) -> {
                d.dismiss();
                copy(PuregramRules.str(R.string.PuregramPassboxPassword),
                        entry.password == null ? "" : entry.password);
            });
        }
        showDialog(b.create());
    }

    private void confirmDelete(final PuregramPassbox.Entry entry) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramPassboxDelete))
                .setMessage(LocaleController.formatString(
                        R.string.PuregramPassboxDeleteConfirm, entry.title))
                .setPositiveButton(PuregramRules.str(R.string.PuregramPassboxDelete),
                        (d, w) -> {
                            PuregramPassbox.deleteEntry(entry.id);
                            toast(PuregramRules.str(R.string.PuregramPassboxDeleted));
                            build();
                        })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    // ── The wait ────────────────────────────────────────────────────────────

    private void pickDuration() {
        if (getParentActivity() == null) {
            return;
        }
        if (PuregramPassbox.state() == PuregramPassbox.COUNTING) {
            toast(PuregramRules.str(R.string.PuregramPassboxWaitLocked));
            return;
        }
        final CharSequence[] items = new CharSequence[PuregramPassbox.DURATIONS.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = PuregramRules.str(PuregramPassbox.DURATION_LABELS[i]);
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramPassboxWait))
                .setItems(items, (d, which) -> {
                    PuregramPassbox.setWaitMs(PuregramPassbox.DURATIONS[which]);
                    build();
                    d.dismiss();
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    // ── Export / import ─────────────────────────────────────────────────────

    private void exportNow() {
        if (getParentActivity() == null) {
            return;
        }
        if (PuregramPassbox.entries().isEmpty()) {
            toast(PuregramRules.str(R.string.PuregramPassboxEmpty));
            return;
        }
        final LinearLayout layout = new LinearLayout(getParentActivity());
        layout.setOrientation(LinearLayout.VERTICAL);
        final EditText first = field(PuregramRules.str(R.string.PuregramPassboxPassphrase), true);
        final EditText second = field(
                PuregramRules.str(R.string.PuregramPassboxPassphraseRepeat), true);
        layout.addView(first, wrap());
        layout.addView(second, wrap());

        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramPassboxExport))
                .setMessage(PuregramRules.str(R.string.PuregramPassboxExportInfo))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramPassboxExport), (d, w) -> {
                    d.dismiss();
                    final String a = text(first);
                    final String b = text(second);
                    if (a.length() < 8) {
                        toast(PuregramRules.str(R.string.PuregramPassboxPassphraseShort));
                        return;
                    }
                    if (!a.equals(b)) {
                        toast(PuregramRules.str(R.string.PuregramPassboxPassphraseMismatch));
                        return;
                    }
                    final String blob = PuregramPassbox.exportBlob(a);
                    if (blob == null) {
                        toast(PuregramRules.str(R.string.PuregramPassboxExportFailed));
                        return;
                    }
                    showBlob(blob);
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    private void showBlob(final String blob) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramPassboxExportDone))
                .setMessage(PuregramRules.str(R.string.PuregramPassboxExportDoneInfo))
                .setPositiveButton(PuregramRules.str(R.string.PuregramPassboxCopy), (d, w) -> {
                    d.dismiss();
                    copy(PuregramRules.str(R.string.PuregramPassbox), blob);
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramClose),
                        (d, w) -> d.dismiss())
                .create());
    }

    private void importNow() {
        if (getParentActivity() == null) {
            return;
        }
        final LinearLayout layout = new LinearLayout(getParentActivity());
        layout.setOrientation(LinearLayout.VERTICAL);
        final EditText blob = field(PuregramRules.str(R.string.PuregramPassboxBlobHint), true);
        blob.setMinLines(4);
        blob.setMaxLines(8);
        final EditText phrase = field(
                PuregramRules.str(R.string.PuregramPassboxPassphrase), true);
        layout.addView(blob, wrap());
        layout.addView(phrase, wrap());

        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramPassboxImport))
                .setMessage(PuregramRules.str(R.string.PuregramPassboxImportInfo))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramPassboxImport), (d, w) -> {
                    d.dismiss();
                    final int count = PuregramPassbox.importBlob(text(blob), text(phrase));
                    if (count < 0) {
                        toast(PuregramRules.str(R.string.PuregramPassboxImportFailed));
                        return;
                    }
                    toast(LocaleController.formatString(
                            R.string.PuregramPassboxImportDone, count));
                    build();
                })
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    // ── Small pieces ────────────────────────────────────────────────────────

    private void copy(String label, String value) {
        if (getParentActivity() == null || TextUtils.isEmpty(value)) {
            return;
        }
        try {
            final ClipboardManager cm = (ClipboardManager)
                    getParentActivity().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, value));
                toast(PuregramRules.str(R.string.PuregramPassboxCopied));
            }
        } catch (Throwable t) {
            toast(PuregramRules.str(R.string.PuregramPassboxCopyFailed));
        }
    }

    private HeaderCell header(String text) {
        final HeaderCell cell = new HeaderCell(getParentActivity());
        cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        cell.setText(text);
        return cell;
    }

    private TextSettingsCell row(String text, String value, View.OnClickListener listener) {
        final TextSettingsCell cell = new TextSettingsCell(getParentActivity());
        cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        cell.setTextAndValue(text, value, true);
        cell.setOnClickListener(listener);
        return cell;
    }

    private EditText field(String hint, boolean multiline) {
        final EditText input = new EditText(getParentActivity());
        input.setHint(hint);
        input.setSingleLine(!multiline);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE
                : InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        input.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
        return input;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static String text(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }

    private void add(View cell) {
        content.addView(cell, wrap());
    }

    private void toast(String text) {
        if (getParentActivity() != null) {
            android.widget.Toast.makeText(getParentActivity(), text,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
