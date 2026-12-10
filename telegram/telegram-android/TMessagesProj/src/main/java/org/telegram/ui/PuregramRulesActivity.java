package org.telegram.ui;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.PuregramLock;
import org.telegram.messenger.PuregramRules;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Date;

/**
 * Puregram rules screen (POLICY_SPEC.md §7).
 *
 * <p>Allowed chats and active waits are listed. Permanent blocks stay enforced
 * but their names are not displayed here.
 *
 * <p>Rules can be added from the refusal dialog. "Add by link"
 * exists for the other case: a list of links to deal with in one go, without
 * opening any of them.
 */
public class PuregramRulesActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private RecyclerListView listView;
    private ListAdapter adapter;

    private ArrayList<PuregramRules.Rule> allowed = new ArrayList<>();
    private ArrayList<PuregramRules.Waiting> waiting = new ArrayList<>();
    private boolean resumed;
    private final Runnable refreshWaits = this::refresh;

    private int statusRow;
    private int addRow;
    private int addInfoRow;
    private int allowedHeaderRow;
    private int allowedStartRow;
    private int allowedEndRow;
    private int allowedInfoRow;
    private int waitingHeaderRow;
    private int waitingStartRow;
    private int waitingEndRow;
    private int waitingInfoRow;
    private int eraseRow;
    private int eraseInfoRow;
    private int rowCount;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        updateRows();
        return true;
    }

    private void updateRows() {
        final PuregramRules rules = PuregramRules.getInstance();
        allowed = rules.rulesOf(currentAccount, PuregramRules.RULE_ALLOW);
        waiting = rules.waitingOf(currentAccount);

        rowCount = 0;
        statusRow = rowCount++;
        addRow = rowCount++;
        addInfoRow = rowCount++;

        allowedHeaderRow = rowCount++;
        if (allowed.isEmpty()) {
            allowedStartRow = allowedEndRow = -1;
        } else {
            allowedStartRow = rowCount;
            rowCount += allowed.size();
            allowedEndRow = rowCount;
        }
        allowedInfoRow = rowCount++;

        waitingHeaderRow = rowCount++;
        waitingStartRow = rowCount;
        rowCount += waiting.size();
        waitingEndRow = rowCount;
        waitingInfoRow = waiting.isEmpty() ? rowCount++ : -1;

        eraseRow = rowCount++;
        eraseInfoRow = rowCount++;
    }

    private void refresh() {
        updateRows();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        AndroidUtilities.cancelRunOnUIThread(refreshWaits);
        if (resumed && !waiting.isEmpty()) {
            final long untilFirstEnds = waiting.get(0).opensAt - System.currentTimeMillis();
            AndroidUtilities.runOnUIThread(refreshWaits, Math.max(1L, untilFirstEnds));
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!resumed) {
            resumed = true;
            NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.dialogsNeedReload);
        }
        refresh();
    }

    private void stopWaitRefresh() {
        if (resumed) {
            resumed = false;
            NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.dialogsNeedReload);
        }
        AndroidUtilities.cancelRunOnUIThread(refreshWaits);
    }

    @Override
    public void onPause() {
        stopWaitRefresh();
        super.onPause();
    }

    @Override
    public void onFragmentDestroy() {
        stopWaitRefresh();
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (resumed && id == NotificationCenter.dialogsNeedReload && account == currentAccount) {
            refresh();
        }
    }

    private boolean isWaitingRow(int position) {
        return position >= waitingStartRow && position < waitingEndRow;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(PuregramRules.str(R.string.PuregramRules));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        fragmentView = new FrameLayout(context);
        FrameLayout frameLayout = (FrameLayout) fragmentView;
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        listView = new RecyclerListView(context);
        listView.setFocusable(true);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setAdapter(adapter = new ListAdapter(context));
        frameLayout.addView(listView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position) -> {
            if (position == addRow) {
                showAddDialog();
            } else if (allowedStartRow != -1 && position >= allowedStartRow && position < allowedEndRow) {
                onAllowedClicked(allowed.get(position - allowedStartRow));
            } else if (isWaitingRow(position) && view.getTag() instanceof PuregramRules.Waiting) {
                onWaitingClicked((PuregramRules.Waiting) view.getTag());
            } else if (position == eraseRow) {
                onEraseClicked();
            }
        });
        return fragmentView;
    }

    /**
     * Paste a list of links or usernames and deal with them in one go. Each line
     * is resolved to a real chat before a rule is written, so the rule matches
     * the same chat the gate sees.
     */
    private void showAddDialog() {
        if (getParentActivity() == null) {
            return;
        }
        final LinearLayout layout = new LinearLayout(getParentActivity());
        layout.setOrientation(LinearLayout.VERTICAL);

        final EditText field = new EditText(getParentActivity());
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setBackgroundDrawable(null);
        field.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        field.setSingleLine(false);
        field.setMinLines(3);
        field.setMaxLines(8);
        field.setHint(PuregramRules.str(R.string.PuregramAddHint));
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
        layout.addView(field, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 8, 24, 0));

        final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramAddManually))
                .setMessage(PuregramRules.str(R.string.PuregramAddManuallyInfo))
                .setView(layout)
                .setPositiveButton(PuregramRules.str(R.string.PuregramAddAllowAll),
                        (d, w) -> confirmPastedAllow(field.getText().toString()))
                .setNeutralButton(PuregramRules.str(R.string.PuregramAddBlockAll),
                        (d, w) -> confirmPastedBlock(field.getText().toString()))
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss());
        showDialog(builder.create());
    }

    /** One password covers the exact pasted batch; otherwise each target waits. */
    private void confirmPastedAllow(String text) {
        final int count = PuregramRules.countTargets(text);
        if (count == 0) {
            showToast(PuregramRules.str(R.string.PuregramAddNothing));
            return;
        }
        final android.app.Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final long owner = org.telegram.messenger.UserConfig.getInstance(currentAccount).getClientUserId();
        if (!PuregramLock.isEnabled()) {
            applyPasted(text, PuregramRules.RULE_ALLOW, owner, false);
            return;
        }
        final boolean timer = PuregramLock.isTimerMode();
        if (!PuregramLock.hasPassword()) {
            // No password yet: with the countdown on it is the only way in, and
            // with the countdown off there is no way in at all until one is set.
            final AlertDialog.Builder blocked = new AlertDialog.Builder(activity)
                    .setTitle(PuregramRules.str(R.string.PuregramAddAllowAll))
                    .setMessage(PuregramRules.str(timer
                            ? R.string.PuregramAddAllowWaitOnly : R.string.PuregramTimerSetPassword))
                    .setNegativeButton(PuregramRules.str(R.string.PuregramClose),
                            (d, w) -> d.dismiss());
            if (timer) {
                blocked.setNeutralButton(PuregramRules.str(R.string.PuregramAddStartWait),
                        (d, w) -> applyPasted(text, PuregramRules.RULE_ALLOW, owner, false));
            }
            showDialog(blocked.create());
            return;
        }
        final AlertDialog.Builder confirm = new AlertDialog.Builder(activity)
                .setTitle(PuregramRules.str(R.string.PuregramAddAllowAll))
                .setMessage(PuregramRules.str(timer ? R.string.PuregramAddAllowChoice
                        : R.string.PuregramTimerPasswordOnly))
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel), (d, w) -> d.dismiss());
        if (timer) {
            confirm.setNeutralButton(PuregramRules.str(R.string.PuregramAddStartWait),
                    (d, w) -> applyPasted(text, PuregramRules.RULE_ALLOW, owner, false));
        }
        confirm.setPositiveButton(PuregramRules.str(R.string.PuregramAddWithPassword), (d, w) -> {
            d.dismiss();
            PuregramLock.promptPassword(activity, accepted -> {
                if (accepted || PuregramLock.isTimerMode()) {
                    applyPasted(text, PuregramRules.RULE_ALLOW, owner, accepted);
                } else {
                    // Timer mode is off: a wrong password allows nothing, and no
                    // countdown starts behind the user's back.
                    showToast(PuregramRules.str(R.string.PuregramTimerPasswordOnly));
                }
            });
        });
        showDialog(confirm.create());
    }

    /** Blocking a whole list is still irreversible, so it is still confirmed. */
    private void confirmPastedBlock(String text) {
        final int count = PuregramRules.countTargets(text);
        if (count == 0) {
            showToast(PuregramRules.str(R.string.PuregramAddNothing));
            return;
        }
        if (getParentActivity() == null) {
            return;
        }
        final long owner = org.telegram.messenger.UserConfig.getInstance(currentAccount).getClientUserId();
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramBlockConfirmTitle))
                .setMessage(LocaleController.formatString(R.string.PuregramAddBlockConfirm, count))
                .setPositiveButton(PuregramRules.str(R.string.PuregramBlockForever),
                        (d, w) -> applyPasted(text, PuregramRules.RULE_BLOCK, owner, false))
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    private void applyPasted(String text, String rule, long owner, boolean passwordAccepted) {
        if (PuregramRules.countTargets(text) == 0) {
            showToast(PuregramRules.str(R.string.PuregramAddNothing));
            return;
        }
        final boolean allowing = PuregramRules.RULE_ALLOW.equals(rule);
        showToast(PuregramRules.str(R.string.PuregramAddWorking));
        PuregramRules.getInstance().addByText(currentAccount, owner, text, rule, passwordAccepted,
                (applied, waiting, failed) -> {
                    refresh();
                    showToast(allowing ? LocaleController.formatString(R.string.PuregramAddAllowOutcome,
                            applied, waiting, failed) : LocaleController.formatString(
                            R.string.PuregramAddResult, applied, failed));
                });
    }

    private static String opensAtLabel(Context context, long opensAt) {
        // The phone's date format, time zone and 12/24-hour setting.
        final Date date = new Date(opensAt);
        return android.text.format.DateFormat.getMediumDateFormat(context).format(date) + "  "
                + android.text.format.DateFormat.getTimeFormat(context).format(date);
    }

    private void onWaitingClicked(PuregramRules.Waiting row) {
        final android.app.Activity activity = getParentActivity();
        final int account = currentAccount;
        final PuregramRules rules = PuregramRules.getInstance();
        if (activity == null || !rules.isCurrentWaiting(account, row)) {
            refresh();
            return;
        }
        showDialog(new AlertDialog.Builder(activity)
                .setTitle(row.name)
                .setMessage(opensAtLabel(activity, row.opensAt))
                .setItems(new CharSequence[]{
                        PuregramRules.str(R.string.PuregramWaitCancel),
                        PuregramRules.str(R.string.PuregramAllow),
                        PuregramRules.str(R.string.PuregramBlockForever),
                }, (dialog, which) -> {
                    dialog.dismiss();
                    if (!rules.isCurrentWaiting(account, row)) {
                        refresh();
                        return;
                    }
                    if (which == 0) {
                        if (rules.cancelWaiting(account, row)) {
                            showToast(PuregramRules.str(R.string.PuregramWaitCancelled));
                        }
                        refresh();
                    } else if (which == 1) {
                        if (!PuregramLock.hasPassword()) {
                            showToast(PuregramRules.str(R.string.PuregramWaitingSetPassword));
                            return;
                        }
                        PuregramLock.promptPassword(activity, accepted -> {
                            if (accepted && rules.allowWaitingAfterPassword(account, row)) {
                                showToast(PuregramRules.str(R.string.PuregramAllowed));
                            }
                            refresh();
                        });
                    } else if (which == 2) {
                        showDialog(new AlertDialog.Builder(activity)
                                .setTitle(PuregramRules.str(R.string.PuregramBlockConfirmTitle))
                                .setMessage(LocaleController.formatString(R.string.PuregramBlockConfirmBody, row.name))
                                .setPositiveButton(PuregramRules.str(R.string.PuregramBlockForever), (d, w) -> {
                                    if (rules.blockWaiting(account, row)) {
                                        showToast(PuregramRules.str(R.string.PuregramBlockedDone));
                                    }
                                    refresh();
                                })
                                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel), (d, w) -> d.dismiss())
                                .create());
                    }
                })
                .create());
    }

    /** An allowed chat can be tightened two ways — never loosened further. */
    private void onAllowedClicked(PuregramRules.Rule rule) {
        if (getParentActivity() == null) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(displayName(rule))
                .setItems(new CharSequence[]{
                        PuregramRules.str(R.string.PuregramWithdraw),
                        PuregramRules.str(R.string.PuregramBlockForever),
                }, (dialog, which) -> {
                    if (which == 0) {
                        PuregramRules.getInstance().withdraw(currentAccount, rule.chatId);
                        refresh();
                    } else {
                        PuregramRules.getInstance()
                                .confirmBlock(currentAccount, rule.chatId, this::refresh);
                    }
                })
                .create());
    }

    /**
     * The data-deletion path Google Play requires. It is scheduled, not instant:
     * erasing the rules also clears the permanent blocks, so an immediate button
     * would be a one-tap way around them.
     */
    private void onEraseClicked() {
        if (getParentActivity() == null) {
            return;
        }
        final String pending = PuregramRules.getInstance().erasureEffectiveAt(currentAccount);
        if (!TextUtils.isEmpty(pending)) {
            showDialog(new AlertDialog.Builder(getParentActivity())
                    .setTitle(PuregramRules.str(R.string.PuregramDeleteScheduled))
                    .setMessage(LocaleController.formatString(
                            R.string.PuregramDeleteScheduledBody, formatDate(pending)))
                    .setPositiveButton(PuregramRules.str(R.string.PuregramDeleteCancel),
                            (d, w) -> PuregramRules.getInstance()
                                    .cancelErasure(currentAccount, this::refresh))
                    .setNegativeButton(PuregramRules.str(R.string.PuregramClose),
                            (d, w) -> d.dismiss())
                    .create());
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity())
                .setTitle(PuregramRules.str(R.string.PuregramDeleteData))
                .setMessage(PuregramRules.str(R.string.PuregramDeleteBody))
                .setPositiveButton(PuregramRules.str(R.string.PuregramDeleteRequest),
                        (d, w) -> PuregramRules.getInstance().requestErasure(currentAccount, effective -> {
                            refresh();
                            showToast(PuregramRules.str(effective == null
                                    ? R.string.PuregramDeleteFailed
                                    : R.string.PuregramDeleteRequested));
                        }))
                .setNegativeButton(PuregramRules.str(R.string.PuregramCancel),
                        (d, w) -> d.dismiss())
                .create());
    }

    private void showToast(String message) {
        if (getParentActivity() != null) {
            android.widget.Toast.makeText(getParentActivity(), message,
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private static String displayName(PuregramRules.Rule rule) {
        return TextUtils.isEmpty(rule.title) ? rule.identity() : rule.title;
    }

    private static String kindLabel(String kind) {
        if (PuregramRules.KIND_CHANNEL.equals(kind)) {
            return PuregramRules.str(R.string.PuregramKindChannel);
        } else if (PuregramRules.KIND_BOT.equals(kind)) {
            return PuregramRules.str(R.string.PuregramKindBot);
        } else if (PuregramRules.KIND_GROUP.equals(kind)) {
            return PuregramRules.str(R.string.PuregramKindGroup);
        }
        return PuregramRules.str(R.string.PuregramKindUser);
    }

    /** "2026-11-04T…" → "2026-11-04"; the time of day is noise here. */
    private static String formatDate(String iso) {
        if (iso == null) {
            return "";
        }
        int t = iso.indexOf('T');
        return t > 0 ? iso.substring(0, t) : iso;
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {

        private final Context mContext;

        ListAdapter(Context context) {
            mContext = context;
        }

        @Override
        public int getItemCount() {
            return rowCount;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            final int position = holder.getAdapterPosition();
            if (allowedStartRow != -1 && position >= allowedStartRow && position < allowedEndRow) {
                return true;
            }
            return isWaitingRow(position) || position == eraseRow || position == addRow;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case 0:
                    view = new HeaderCell(mContext);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case 1:
                    view = new TextSettingsCell(mContext);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case 3:
                    view = new TextDetailSettingsCell(mContext);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                default:
                    view = new TextInfoPrivacyCell(mContext);
                    break;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public int getItemViewType(int position) {
            if (position == allowedHeaderRow || position == waitingHeaderRow) {
                return 0;
            }
            if (isWaitingRow(position)) {
                return 3;
            }
            if (position == eraseRow || position == addRow) {
                return 1;
            }
            if (allowedStartRow != -1 && position >= allowedStartRow && position < allowedEndRow) {
                return 1;
            }
            return 2;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            switch (holder.getItemViewType()) {
                case 0: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    cell.setText(PuregramRules.str(position == allowedHeaderRow
                            ? R.string.PuregramAllowedSection : R.string.PuregramWaitingSection));
                    break;
                }
                case 1: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == addRow) {
                        cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4));
                        cell.setText(PuregramRules.str(R.string.PuregramAddManually), false);
                        break;
                    }
                    if (position == eraseRow) {
                        cell.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
                        final String pending =
                                PuregramRules.getInstance().erasureEffectiveAt(currentAccount);
                        if (TextUtils.isEmpty(pending)) {
                            cell.setText(PuregramRules.str(R.string.PuregramDeleteData), false);
                        } else {
                            cell.setTextAndValue(
                                    PuregramRules.str(R.string.PuregramDeleteScheduled),
                                    formatDate(pending), false);
                        }
                        break;
                    }
                    cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                    final PuregramRules.Rule rule = allowed.get(position - allowedStartRow);
                    final boolean last = position == allowedEndRow - 1;
                    cell.setTextAndValue(displayName(rule), kindLabel(rule.kind), !last);
                    break;
                }
                case 3: {
                    final PuregramRules.Waiting row = waiting.get(position - waitingStartRow);
                    TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                    cell.setTag(row);
                    cell.setTextAndValue(row.name, opensAtLabel(mContext, row.opensAt), position != waitingEndRow - 1);
                    break;
                }
                default: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == statusRow) {
                        final String claim = PuregramRules.getInstance().claimPendingUntil();
                        cell.setText(PuregramRules.str(claim != null
                                ? R.string.PuregramClaimPending
                                : R.string.PuregramDefaultsInfo));
                    } else if (position == addInfoRow) {
                        cell.setText(PuregramRules.str(R.string.PuregramAddManuallyInfo));
                    } else if (position == allowedInfoRow) {
                        cell.setText(PuregramRules.str(allowed.isEmpty()
                                ? R.string.PuregramAllowedEmpty
                                : R.string.PuregramAllowedHint));
                    } else if (position == waitingInfoRow) {
                        cell.setText(PuregramRules.str(PuregramLock.isTimerMode()
                                ? R.string.PuregramWaitingEmpty : R.string.PuregramTimerPasswordOnly));
                    } else {
                        cell.setText(PuregramRules.str(R.string.PuregramDeleteInfo));
                    }
                    break;
                }
            }
        }
    }
}
