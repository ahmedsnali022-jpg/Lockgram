/*
 * MyGram: send a copy of a message that came from a chat which restricts forwarding.
 *
 * Telegram refuses a real forward from a protected chat on its servers, so the only
 * thing that works is a brand new message carrying the same content: the file is
 * downloaded here if it is not on the phone yet, then uploaded again. The copy has no
 * author, so nothing shows the original channel or the person who posted it.
 *
 * What it handles: text with its formatting, and one photo, video, GIF, document, voice
 * note or music file at a time, with its caption. What it does not: an album goes out as
 * separate messages rather than a grouped album, a voice note or round video arrives as
 * a plain file, and polls, locations, contacts and stickers are not copied. Anything
 * over the upload limit is refused with a message instead of failing quietly.
 */

package org.telegram.messenger;

import android.widget.Toast;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;

public final class MygramCopy implements NotificationCenter.NotificationCenterDelegate {

    private static final ArrayList<Pending> pending = new ArrayList<>();
    private static MygramCopy instance;

    private static final class Pending {
        final int account;
        final MessageObject message;
        final long toDialogId;

        Pending(int account, MessageObject message, long toDialogId) {
            this.account = account;
            this.message = message;
            this.toDialogId = toDialogId;
        }
    }

    private MygramCopy() {
    }

    /** Copy each of these messages into toDialogId as new messages with no author. */
    public static void send(int account, ArrayList<MessageObject> messages, long toDialogId) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        for (int a = 0; a < messages.size(); a++) {
            final MessageObject message = messages.get(a);
            if (message == null || message.messageOwner == null) {
                continue;
            }
            copyOne(account, message, toDialogId);
        }
    }

    private static void copyOne(int account, MessageObject message, long toDialogId) {
        final TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        final TLRPC.Document document = media != null ? media.document : null;
        final TLRPC.Photo photo = media != null ? media.photo : null;

        if (document == null && photo == null) {
            final String text = message.messageOwner.message;
            if (text == null || text.length() == 0) {
                return;
            }
            final SendMessagesHelper.SendMessageParams params =
                    SendMessagesHelper.SendMessageParams.of(text, toDialogId);
            params.entities = message.messageOwner.entities;
            SendMessagesHelper.getInstance(account).sendMessage(params);
            return;
        }

        if (document != null && document.size > FileLoader.DEFAULT_MAX_FILE_SIZE) {
            toast(R.string.MygramCopyTooBig);
            return;
        }

        final Object location = document != null ? (Object) document : (Object) photo;
        final File file = FileLoader.getInstance(account).getPathToAttach((TLObject) location, true);
        if (file != null && file.exists() && file.length() > 0) {
            sendFile(account, message, toDialogId, document, photo, file);
            return;
        }

        // Not on the phone yet: start the download and send the copy as soon as the file
        // lands. Every loaded file is checked, so a name that does not match still heals.
        synchronized (pending) {
            pending.add(new Pending(account, message, toDialogId));
            if (instance == null) {
                instance = new MygramCopy();
            }
        }
        NotificationCenter.getInstance(account).addObserver(instance, NotificationCenter.fileLoaded);
        if (document != null) {
            FileLoader.getInstance(account).loadFile(document, message, FileLoader.PRIORITY_NORMAL, 1);
        } else {
            final TLRPC.PhotoSize size = biggestSize(photo);
            if (size != null) {
                FileLoader.getInstance(account).loadFile(
                        ImageLocation.getForPhoto(size, (TLRPC.TL_photo) photo), message, "jpg",
                        FileLoader.PRIORITY_NORMAL, 1);
            }
        }
    }

    private static TLRPC.PhotoSize biggestSize(TLRPC.Photo photo) {
        if (photo == null || photo.sizes == null) {
            return null;
        }
        TLRPC.PhotoSize best = null;
        for (int a = 0; a < photo.sizes.size(); a++) {
            final TLRPC.PhotoSize size = photo.sizes.get(a);
            if (size == null || size instanceof TLRPC.TL_photoStrippedSize
                    || size instanceof TLRPC.TL_photoCachedSize) {
                continue;
            }
            if (best == null || (long) size.w * size.h > (long) best.w * best.h) {
                best = size;
            }
        }
        return best;
    }

    private static void sendFile(int account, MessageObject message, long toDialogId,
                                 TLRPC.Document document, TLRPC.Photo photo, File file) {
        final String caption = message.messageOwner.message;
        final ArrayList<TLRPC.MessageEntity> entities = message.messageOwner.entities;
        final String path = file.getAbsolutePath();
        final SendMessagesHelper.SendMessageParams params;
        if (document != null) {
            params = SendMessagesHelper.SendMessageParams.of((TLRPC.TL_document) document, null, path, toDialogId,
                    null, null, caption, entities, null, null, true, 0, 0, 0, null, null, false);
        } else {
            params = SendMessagesHelper.SendMessageParams.of((TLRPC.TL_photo) photo, path, toDialogId,
                    null, null, caption, entities, null, null, true, 0, 0, 0, null, false);
        }
        SendMessagesHelper.getInstance(account).sendMessage(params);
    }

    private static void toast(int stringRes) {
        AndroidUtilities.runOnUIThread(() -> {
            try {
                Toast.makeText(ApplicationLoader.applicationContext,
                        LocaleController.getString(stringRes), Toast.LENGTH_SHORT).show();
            } catch (Throwable ignore) {
            }
        });
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id != NotificationCenter.fileLoaded) {
            return;
        }
        final ArrayList<Pending> ready = new ArrayList<>();
        synchronized (pending) {
            for (int a = pending.size() - 1; a >= 0; a--) {
                final Pending item = pending.get(a);
                final TLRPC.MessageMedia media = MessageObject.getMedia(item.message.messageOwner);
                final Object location = media != null
                        ? (media.document != null ? (Object) media.document : (Object) media.photo)
                        : null;
                if (location == null) {
                    pending.remove(a);
                    continue;
                }
                final File file = FileLoader.getInstance(item.account)
                        .getPathToAttach((TLObject) location, true);
                if (file != null && file.exists() && file.length() > 0) {
                    pending.remove(a);
                    ready.add(item);
                }
            }
            if (pending.isEmpty() && instance != null) {
                NotificationCenter.getInstance(account).removeObserver(instance, NotificationCenter.fileLoaded);
                instance = null;
            }
        }
        for (int a = 0; a < ready.size(); a++) {
            final Pending item = ready.get(a);
            final TLRPC.MessageMedia media = MessageObject.getMedia(item.message.messageOwner);
            final TLRPC.Document document = media != null ? media.document : null;
            final TLRPC.Photo photo = media != null ? media.photo : null;
            final Object location = document != null ? (Object) document : (Object) photo;
            final File file = FileLoader.getInstance(item.account)
                    .getPathToAttach((TLObject) location, true);
            sendFile(item.account, item.message, item.toDialogId, document, photo, file);
        }
    }
}
