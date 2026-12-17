package org.nodegram.offline;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;

import org.briarproject.bramble.api.contact.Contact;
import org.briarproject.bramble.api.contact.ContactId;
import org.briarproject.briar.api.conversation.ConversationMessageHeader;
import org.briarproject.briar.api.messaging.PrivateMessageHeader;
import org.telegram.messenger.OfflineBridge;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Prototype: links a Telegram user (by id) to one Briar contact and moves
 * text messages between the offline engine and the Telegram chat UI.
 * Developer use: type /nodegram-link in a chat to link it to the first Briar
 * contact, /nodegram-unlink to remove the link.
 */
final class TelegramBridgeImpl implements OfflineBridge.Impl {

	private static final String TAG = "NodegramOffline";
	private static final int ID_BASE = 1_500_000_000;

	private final Application app;
	private final SharedPreferences links;
	private final ExecutorService worker = Executors.newSingleThreadExecutor();
	private volatile OfflineBridge.Listener listener;
	private boolean hooked;

	TelegramBridgeImpl(Application app) {
		this.app = app;
		links = app.getSharedPreferences("nodegram_links", Application.MODE_PRIVATE);
		// Start the engine as soon as the app starts, so contacts can reach us.
		worker.execute(this::startEngine);
	}

	private synchronized boolean startEngine() {
		try {
			OfflineEngine e = OfflineEngine.get(app);
			if (!e.ensureStarted()) return false;
			if (!hooked) {
				hooked = true;
				e.chat().setContactHook(this::onContactMessages);
			}
			return true;
		} catch (Throwable t) {
			Log.e(TAG, "bridge: engine start failed", t);
			return false;
		}
	}

	@Override
	public boolean isLinked(long userId) {
		return links.contains("t" + userId);
	}

	@Override
	public void setListener(OfflineBridge.Listener l) {
		listener = l;
	}

	@Override
	public void link(long userId) {
		worker.execute(() -> {
			try {
				if (!startEngine()) {
					OfflineBridge.toast("Nodegram: mesin offline belum siap");
					return;
				}
				OfflineChat chat = OfflineEngine.get(app).chat();
				List<Contact> contacts = chat.contacts();
				if (contacts.isEmpty()) {
					OfflineBridge.toast("Nodegram: belum ada kontak offline. "
							+ "Tambah dulu lewat layar uji Briar.");
					return;
				}
				Contact pick = null;
				for (Contact c : contacts) {
					if (!usedByOther(c.getId().getInt(), userId)) {
						pick = c;
						break;
					}
				}
				if (pick == null) pick = contacts.get(0);
				links.edit().putInt("t" + userId, pick.getId().getInt()).apply();
				OfflineBridge.toast("Nodegram: chat ini ditautkan ke kontak offline "
						+ pick.getAuthor().getName());
				pushAll(userId, pick.getId());
			} catch (Throwable t) {
				Log.e(TAG, "link failed", t);
				OfflineBridge.toast("Nodegram: gagal menautkan: " + t);
			}
		});
	}

	private boolean usedByOther(int contactInt, long userId) {
		for (java.util.Map.Entry<String, ?> e : links.getAll().entrySet()) {
			if (e.getKey().equals("t" + userId)) continue;
			if (e.getValue() instanceof Integer && (Integer) e.getValue() == contactInt) {
				return true;
			}
		}
		return false;
	}

	@Override
	public void unlink(long userId) {
		links.edit().remove("t" + userId).apply();
		OfflineBridge.toast("Nodegram: tautan dihapus");
	}

	@Override
	public void requestHistory(long userId) {
		worker.execute(() -> {
			try {
				if (!startEngine()) return;
				int c = links.getInt("t" + userId, -1);
				if (c >= 0) pushAll(userId, new ContactId(c));
			} catch (Throwable t) {
				Log.e(TAG, "history failed", t);
			}
		});
	}

	@Override
	public void send(long userId, String text) {
		worker.execute(() -> {
			try {
				if (!startEngine()) {
					OfflineBridge.toast("Nodegram: mesin offline belum siap");
					return;
				}
				int c = links.getInt("t" + userId, -1);
				if (c < 0) return;
				OfflineChat chat = OfflineEngine.get(app).chat();
				chat.send(new ContactId(c), text);
				chat.connectIfNeeded(new ContactId(c));
			} catch (Throwable t) {
				Log.e(TAG, "send failed", t);
				OfflineBridge.toast("Nodegram: gagal mengirim: " + t);
			}
		});
	}

	private void onContactMessages(ContactId c) {
		worker.execute(() -> {
			try {
				for (java.util.Map.Entry<String, ?> e : links.getAll().entrySet()) {
					if (e.getValue() instanceof Integer
							&& (Integer) e.getValue() == c.getInt()) {
						long userId = Long.parseLong(e.getKey().substring(1));
						pushAll(userId, c);
					}
				}
			} catch (Throwable t) {
				Log.e(TAG, "push failed", t);
			}
		});
	}

	private void pushAll(long userId, ContactId c) throws Exception {
		OfflineBridge.Listener l = listener;
		if (l == null) return;
		OfflineChat chat = OfflineEngine.get(app).chat();
		List<OfflineBridge.Msg> out = new ArrayList<>();
		for (ConversationMessageHeader h : chat.headers(c)) {
			if (!(h instanceof PrivateMessageHeader)) continue;
			String text = chat.textOf(h);
			if (text == null) continue;
			OfflineBridge.Msg m = new OfflineBridge.Msg();
			byte[] b = h.getId().getBytes();
			int hash = ((b[0] & 0xff) << 16) | ((b[1] & 0xff) << 8) | (b[2] & 0xff);
			m.id = ID_BASE + (hash & 0x3FFFFFF);
			m.timeSec = h.getTimestamp() / 1000;
			m.out = h.isLocal();
			m.text = text;
			m.sent = h.isSent();
			m.seen = h.isSeen();
			out.add(m);
		}
		for (OfflineBridge.Msg m : out) l.onMessage(userId, m);
	}
}
