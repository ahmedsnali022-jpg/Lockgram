package org.telegram.ui;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.PuregramLock;
import org.telegram.messenger.PuregramRules;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

/**
 * Puregram — the parental-control switches (one per joined chat).
 *
 * <p>Every group, channel and bot the account has joined is listed with a
 * single switch. On approves the chat exactly as the password would, with no
 * prompt: this screen is only reachable from Parental control, which already
 * asked for the password. Off only takes the approval back — the chat closes
 * and opens again with the password, or by switching it on here.
 *
 * <p>Permanently blocked chats are not listed, and their names stay hidden, the
 * same as on the rules screen. People are never gated, so they are not listed
 * either. Safe mode and Child mode are separate decisions and are not touched
 * from here.
 */
public class PuregramChatsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private RecyclerListView listView;
    private ListAdapter adapter;

    private ArrayList<PuregramRules.ChatEntry> chats = new ArrayList<>();
    private boolean resumed;

    private int infoRow;
    private int startRow;
    private int endRow;
    private int rowCount;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        updateRows();
        return true;
    }

    private void updateRows() {
        chats = PuregramRules.getInstance().lockableChats(currentAccount);
        rowCount = 0;
        infoRow = rowCount++;
        startRow = rowCount;
        rowCount += chats.size();
        endRow = rowCount;
    }

    private void refresh() {
        updateRows();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!resumed) {
            resumed = true;
            NotificationCenter.getInstance(currentAccount)
                    .addObserver(this, NotificationCenter.dialogsNeedReload);
        }
        refresh();
    }

    @Override
    public void onPause() {
        if (resumed) {
            resumed = false;
            NotificationCenter.getInstance(currentAccount)
                    .removeObserver(this, NotificationCenter.dialogsNeedReload);
        }
        super.onPause();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (resumed && id == NotificationCenter.dialogsNeedReload && account == currentAccount) {
            refresh();
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(PuregramRules.str(R.string.PuregramChatsRow));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        fragmentView = new FrameLayout(context);
        final FrameLayout frameLayout = (FrameLayout) fragmentView;
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        listView = new RecyclerListView(context);
        listView.setFocusable(true);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setAdapter(adapter = new ListAdapter(context));
        frameLayout.addView(listView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position) -> {
            if (position >= startRow && position < endRow
                    && view.getTag() instanceof PuregramRules.ChatEntry) {
                onChatClicked((PuregramRules.ChatEntry) view.getTag());
            }
        });
        listView.setOnItemLongClickListener((view, position) -> {
            if (position >= startRow && position < endRow
                    && view.getTag() instanceof PuregramRules.ChatEntry) {
                onChatHeld((PuregramRules.ChatEntry) view.getTag());
                return true;
            }
            return false;
        });
        return fragmentView;
    }

    /**
     * One tap, no password prompt. The approval is written by the same call the
     * password screen uses, so the gate and this switch can never disagree.
     */
    private void onChatClicked(PuregramRules.ChatEntry entry) {
        final boolean approve = !entry.approved;
        if (PuregramRules.getInstance().setChatApproved(currentAccount, entry.dialogId, approve)) {
            showToast(PuregramRules.str(approve
                    ? R.string.PuregramAllowed : R.string.PuregramChatsOff));
        } else {
            showToast(PuregramRules.str(R.string.PuregramCannotUnblock));
        }
        refresh();
    }

    /**
     * Held: the per-item lock. A chat that is not locked yet gets locked here; the
     * first lock asks for the item password, which is a secret of its own, separate
     * from the one that opens this screen. A chat that is locked is released only by
     * that password, and locks itself again the next time the app starts.
     */
    private void onChatHeld(PuregramRules.ChatEntry entry) {
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        if (PuregramLock.isItemLocked(entry.dialogId)) {
            PuregramLock.promptItemPassword(activity, ok -> {
                if (ok) {
                    PuregramLock.setItemLocked(entry.dialogId, false);
                    showToast(PuregramRules.str(R.string.PuregramItemUnlockedToast));
                    refresh();
                }
            });
            return;
        }
        if (!PuregramLock.hasItemPassword()) {
            PuregramLock.promptNewItemPassword(activity, password -> {
                PuregramLock.setItemLocked(entry.dialogId, true);
                showToast(PuregramRules.str(R.string.PuregramItemLockedToast));
                refresh();
            });
            return;
        }
        PuregramLock.setItemLocked(entry.dialogId, true);
        showToast(PuregramRules.str(R.string.PuregramItemLockedToast));
        refresh();
    }

    private void showToast(String message) {
        if (getParentActivity() != null) {
            Toast.makeText(getParentActivity(), message, Toast.LENGTH_SHORT).show();
        }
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
            return position >= startRow && position < endRow;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            if (viewType == 0) {
                view = new TextCheckCell(mContext);
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            } else {
                view = new TextInfoPrivacyCell(mContext);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public int getItemViewType(int position) {
            return position >= startRow && position < endRow ? 0 : 1;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (holder.getItemViewType() == 0) {
                final PuregramRules.ChatEntry entry = chats.get(position - startRow);
                final TextCheckCell cell = (TextCheckCell) holder.itemView;
                final String value = PuregramLock.isItemLocked(entry.dialogId)
                        ? kindLabel(entry.kind) + " \u00b7 " + PuregramRules.str(R.string.PuregramItemLockedTag)
                        : kindLabel(entry.kind);
                cell.setTextAndValueAndCheck(entry.title, value,
                        entry.approved, false, position + 1 < rowCount);
                cell.setTag(entry);
            } else {
                final TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(PuregramRules.str(chats.isEmpty()
                        ? R.string.PuregramChatsEmpty : R.string.PuregramChatsInfo)
                        + "\n\n" + PuregramRules.str(R.string.PuregramChatsHoldInfo));
                cell.setTag(null);
            }
        }
    }
}
