package org.telegram.messenger;

import android.app.Application;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;

/**
 * Bridge between the Telegram UI and the optional offline engine (Nodegram).
 * This class knows nothing about Briar: the engine installs an {@link Impl}
 * through reflection at startup, if its module is part of the build.
 * PROTOTYPE: offline messages are shown in the normal chat by posting
 * synthetic messages to the UI; nothing is written to Telegram's database
 * and nothing is sent to Telegram servers.
 */
public final class OfflineBridge {

    /** Offline message as the engine sees it. */
    public static final class Msg {
        public int id;          // stable, unique per message, in a reserved range
        public long timeSec;
        public boolean out;
        public String text;
        public boolean seen;    // out only: the other side confirmed receipt
        public boolean sent;    // out only: handed to the other side
    }

    public interface Listener {
        void onMessage(long telegramUserId, Msg m);
    }

    public interface Impl {
        boolean isLinked(long telegramUserId);

        /** All methods below return at once; slow work runs on the engine's own threads. */

        /** Links this Telegram user to the first Briar contact; reports through {@link #toast}. */
        void link(long telegramUserId);

        void unlink(long telegramUserId);

        /** Delivers the history later through the listener. */
        void requestHistory(long telegramUserId);

        /** Sends text through the offline engine in the background. */
        void send(long telegramUserId, String text);

        void setListener(Listener l);
    }

    private static volatile Impl impl;

    private OfflineBridge() {
    }

    /** Called from {@link ApplicationLoader}; does nothing if the engine is absent. */
    public static void tryInstall(Application app) {
        try {
            Class<?> c = Class.forName("org.nodegram.offline.TelegramBridgeInstaller");
            c.getMethod("install", Application.class).invoke(null, app);
        } catch (ClassNotFoundException ignore) {
            // engine not part of this build
        } catch (Throwable e) {
            FileLog.e("Nodegram: offline bridge failed to install", e);
        }
    }

    public static void setImpl(Impl i) {
        impl = i;
        if (i != null) {
            i.setListener((userId, m) -> AndroidUtilities.runOnUIThread(() -> deliver(userId, m)));
        }
    }

    public static boolean isLinked(long dialogId) {
        Impl i = impl;
        return i != null && dialogId > 0 && i.isLinked(dialogId);
    }

    /**
     * Called before a text message is sent to Telegram. Returns true if the
     * message was handled here (a command, or sent offline) and must not go on.
     */
    public static boolean interceptSend(int account, long dialogId, String text) {
        Impl i = impl;
        if (i == null || text == null || dialogId <= 0) return false;
        String t = text.trim();
        if (t.equals("/nodegram-link")) {
            i.link(dialogId);
            return true;
        }
        if (t.equals("/nodegram-unlink")) {
            i.unlink(dialogId);
            return true;
        }
        if (!i.isLinked(dialogId)) return false;
        boolean online = ConnectionsManager.getInstance(account).getConnectionState()
                == ConnectionsManager.ConnectionStateConnected;
        if (online) return false;
        i.send(dialogId, text);
        // The sent message comes back through the listener.
        return true;
    }

    /** Puts offline history of this dialog into an open chat (idempotent). */
    public static void postHistory(int account, long dialogId) {
        Impl i = impl;
        if (i == null || dialogId <= 0 || !i.isLinked(dialogId)) return;
        i.requestHistory(dialogId);
    }

    private static void deliver(long userId, Msg m) {
        deliver(UserConfig.selectedAccount, userId, m);
    }

    private static void deliver(int account, long userId, Msg m) {
        TLRPC.TL_message msg = new TLRPC.TL_message();
        long self = UserConfig.getInstance(account).getClientUserId();
        msg.id = m.id;
        msg.local_id = m.id;
        msg.dialog_id = userId;
        msg.date = (int) m.timeSec;
        msg.message = m.text;
        msg.out = m.out;
        msg.unread = false;
        msg.peer_id = new TLRPC.TL_peerUser();
        msg.peer_id.user_id = userId;
        msg.from_id = new TLRPC.TL_peerUser();
        msg.from_id.user_id = m.out ? self : userId;
        if (m.out) {
            msg.flags |= 2; // out
        }
        msg.flags |= 256; // from_id
        msg.send_state = MessageObject.MESSAGE_SEND_STATE_SENT;
        // Mark as offline so the user can tell the two paths apart.
        msg.message = "\uD83D\uDCE1 " + m.text;
        MessageObject mo = new MessageObject(account, msg, false, false);
        ArrayList<MessageObject> arr = new ArrayList<>();
        arr.add(mo);
        NotificationCenter.getInstance(account).postNotificationName(
                NotificationCenter.didReceiveNewMessages, userId, arr, false, 0);
    }

    public static void toast(String s) {
        AndroidUtilities.runOnUIThread(() -> android.widget.Toast
                .makeText(ApplicationLoader.applicationContext, s, android.widget.Toast.LENGTH_LONG).show());
    }
}
