package org.nodegram.offline;

import android.util.Base64;
import android.util.Log;

import org.briarproject.bramble.api.connection.ConnectionManager;
import org.briarproject.bramble.api.contact.Contact;
import org.briarproject.bramble.api.contact.ContactId;
import org.briarproject.bramble.api.contact.event.ContactAddedEvent;
import org.briarproject.bramble.api.event.Event;
import org.briarproject.bramble.api.event.EventListener;
import org.briarproject.bramble.api.keyagreement.KeyAgreementResult;
import org.briarproject.bramble.api.keyagreement.KeyAgreementTask;
import org.briarproject.bramble.api.keyagreement.Payload;
import org.briarproject.bramble.api.keyagreement.event.KeyAgreementAbortedEvent;
import org.briarproject.bramble.api.keyagreement.event.KeyAgreementFailedEvent;
import org.briarproject.bramble.api.keyagreement.event.KeyAgreementFinishedEvent;
import org.briarproject.bramble.api.keyagreement.event.KeyAgreementListeningEvent;
import org.briarproject.bramble.api.keyagreement.event.KeyAgreementStartedEvent;
import org.briarproject.bramble.api.keyagreement.event.KeyAgreementWaitingEvent;
import org.briarproject.bramble.api.plugin.BluetoothConstants;
import org.briarproject.bramble.api.plugin.LanTcpConstants;
import org.briarproject.bramble.api.plugin.Plugin;
import org.briarproject.bramble.api.plugin.TransportId;
import org.briarproject.bramble.api.plugin.event.ConnectionClosedEvent;
import org.briarproject.bramble.api.plugin.event.ConnectionOpenedEvent;
import org.briarproject.bramble.api.plugin.event.ContactConnectedEvent;
import org.briarproject.bramble.api.plugin.event.ContactDisconnectedEvent;
import org.briarproject.bramble.api.plugin.event.TransportStateEvent;
import org.briarproject.bramble.api.properties.TransportProperties;
import org.briarproject.bramble.api.plugin.duplex.DuplexTransportConnection;
import org.briarproject.briar.api.conversation.ConversationMessageHeader;
import org.briarproject.briar.api.messaging.PrivateMessage;
import org.briarproject.briar.api.messaging.PrivateMessageHeader;
import org.briarproject.briar.api.messaging.event.PrivateMessageReceivedEvent;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Two-phone test helper: add a nearby contact through Briar's key agreement
 * (the code is exchanged as text instead of a QR code), then send and read
 * private messages. Developer test only.
 */
public final class OfflineChat implements EventListener {

	public interface Listener {
		/** Called from any thread with a log line. */
		void onLog(String line);

		/** Called from any thread with the local code to show/copy. */
		void onLocalCode(String code);

		/** Called from any thread when contacts or messages changed. */
		void onDataChanged();
	}

	private static final String TAG = "NodegramOffline";
	private static final Charset ISO = Charset.forName("ISO-8859-1");

	private final OfflineComponent c;
	private volatile Listener listener;
	private volatile ContactHook hook;

	/** Called when messages of a contact changed (prototype bridge to Telegram UI). */
	public interface ContactHook {
		void onContactMessages(ContactId c);
	}

	public void setContactHook(ContactHook h) {
		hook = h;
	}

	/** Turns on LAN and Bluetooth so the phone can reach contacts. */
	public void enableTransports() {
		c.pluginManager().setPluginEnabled(LanTcpConstants.ID, true);
		c.pluginManager().setPluginEnabled(BluetoothConstants.ID, true);
	}

	public java.util.List<org.briarproject.briar.api.conversation.ConversationMessageHeader>
	headers(ContactId id) throws Exception {
		java.util.List<ConversationMessageHeader> l = new ArrayList<>(
				c.conversationManager().getMessageHeaders(id));
		l.sort((a, b) -> Long.compare(a.getTimestamp(), b.getTimestamp()));
		return l;
	}

	public String textOf(ConversationMessageHeader h) throws Exception {
		return c.messagingManager().getMessageText(h.getId());
	}

	public java.util.List<Contact> contacts() throws Exception {
		return new ArrayList<>(c.contactManager().getContacts());
	}
	private volatile KeyAgreementTask task;
	private volatile boolean gotRemote;

	OfflineChat(OfflineComponent component) {
		c = component;
		c.eventBus().addListener(this);
	}

	public void setListener(Listener l) {
		listener = l;
	}

	/** Enables both transports, then starts waiting for the other phone. */
	public void startListening() {
		gotRemote = false;
		c.pluginManager().setPluginEnabled(LanTcpConstants.ID, true);
		c.pluginManager().setPluginEnabled(BluetoothConstants.ID, true);
		log("Wi-Fi LAN: " + state(LanTcpConstants.ID)
				+ ", Bluetooth: " + state(BluetoothConstants.ID));
		final KeyAgreementTask old = task;
		final KeyAgreementTask t = c.keyAgreementTaskProvider().get();
		task = t;
		c.ioExecutor().execute(() -> {
			if (old != null) old.stopListening();
			t.listen();
		});
	}

	public void stopListening() {
		final KeyAgreementTask t = task;
		task = null;
		if (t != null) c.ioExecutor().execute(t::stopListening);
	}

	/** Connects to the other phone using the code it displayed. */
	public void connectToRemote(String code) {
		final KeyAgreementTask t = task;
		if (t == null) {
			log("Tekan 'Mulai tambah kontak' dulu.");
			return;
		}
		try {
			byte[] raw = Base64.decode(code.trim(), Base64.DEFAULT);
			Payload p = c.payloadParser().parse(new String(raw, ISO));
			gotRemote = true;
			log("Kode lawan valid, mencoba terhubung...");
			t.connectAndRunProtocol(p);
		} catch (Exception e) {
			log("Kode lawan tidak valid: " + e);
		}
	}

	public List<String> listContacts() throws Exception {
		List<String> out = new ArrayList<>();
		for (Contact ct : c.contactManager().getContacts()) {
			out.add(ct.getId().getInt() + ": " + ct.getAuthor().getName());
		}
		return out;
	}

	public ContactId firstContact() throws Exception {
		for (Contact ct : c.contactManager().getContacts()) return ct.getId();
		return null;
	}

	public void send(ContactId id, String text) throws Exception {
		org.briarproject.bramble.api.sync.GroupId g =
				c.messagingManager().getConversationId(id);
		PrivateMessage m = c.privateMessageFactory().createPrivateMessage(g,
				System.currentTimeMillis(), text, new ArrayList<>());
		c.messagingManager().addLocalMessage(m);
		log("Pesan dimasukkan ke antrean kirim: " + text);
		changed();
		ContactHook h = hook;
		if (h != null) h.onContactMessages(id);
	}

	/** Returns the conversation as printable lines. */
	public List<String> conversation(ContactId id) throws Exception {
		List<String> out = new ArrayList<>();
		Collection<ConversationMessageHeader> hs =
				c.conversationManager().getMessageHeaders(id);
		List<ConversationMessageHeader> sorted = new ArrayList<>(hs);
		sorted.sort((a, b) -> Long.compare(a.getTimestamp(), b.getTimestamp()));
		for (ConversationMessageHeader h : sorted) {
			if (!(h instanceof PrivateMessageHeader)) continue;
			String text = c.messagingManager().getMessageText(h.getId());
			String who = h.isLocal() ? "Saya" : "Lawan";
			String st = h.isLocal()
					? (h.isSeen() ? " [diterima lawan]"
					: h.isSent() ? " [terkirim]" : " [menunggu]")
					: "";
			out.add(who + ": " + text + st);
		}
		return out;
	}

	public String state(TransportId t) {
		Plugin p = c.pluginManager().getPlugin(t);
		return p == null ? "tidak ada" : String.valueOf(p.getState());
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof KeyAgreementListeningEvent) {
			Payload p = ((KeyAgreementListeningEvent) e).getLocalPayload();
			byte[] bytes = c.payloadEncoder().encode(p);
			String code = Base64.encodeToString(bytes, Base64.NO_WRAP);
			Listener l = listener;
			if (l != null) l.onLocalCode(code);
			log("Kode saya siap (" + bytes.length + " byte). Salin ke ponsel lain.");
		} else if (e instanceof KeyAgreementWaitingEvent) {
			log("Menunggu lawan...");
		} else if (e instanceof KeyAgreementStartedEvent) {
			log("Perjanjian kunci dimulai");
		} else if (e instanceof KeyAgreementFinishedEvent) {
			log("Perjanjian kunci SELESAI, bertukar kontak...");
			exchange(((KeyAgreementFinishedEvent) e).getResult());
		} else if (e instanceof KeyAgreementAbortedEvent) {
			log("Perjanjian kunci DIBATALKAN");
		} else if (e instanceof KeyAgreementFailedEvent) {
			log("Perjanjian kunci GAGAL");
		} else if (e instanceof TransportStateEvent) {
			TransportStateEvent t = (TransportStateEvent) e;
			log("Transport " + t.getTransportId() + " -> " + t.getState());
		} else if (e instanceof ContactConnectedEvent) {
			log("TERSAMBUNG ke kontak "
					+ ((ContactConnectedEvent) e).getContactId().getInt());
		} else if (e instanceof ContactDisconnectedEvent) {
			log("Sambungan ke kontak terputus");
		} else if (e instanceof ConnectionOpenedEvent) {
			ConnectionOpenedEvent o = (ConnectionOpenedEvent) e;
			log("Koneksi dibuka: " + o.getTransportId()
					+ (o.isIncoming() ? " (masuk)" : " (keluar)"));
		} else if (e instanceof ConnectionClosedEvent) {
			log("Koneksi ditutup: "
					+ ((ConnectionClosedEvent) e).getTransportId());
		} else if (e instanceof ContactAddedEvent) {
			log("Kontak ditambahkan");
			changed();
		} else if (e instanceof PrivateMessageReceivedEvent) {
			log("PESAN MASUK dari kontak");
			changed();
			ContactHook h = hook;
			if (h != null) {
				h.onContactMessages(((PrivateMessageReceivedEvent) e).getContactId());
			}
		}
	}

	/** Diagnostics: transports, link to each contact, known addresses. */
	public String diagnose() throws Exception {
		StringBuilder sb = new StringBuilder();
		sb.append("Wi-Fi LAN: ").append(state(LanTcpConstants.ID))
				.append(", Bluetooth: ")
				.append(state(BluetoothConstants.ID)).append('\n');
		for (Contact ct : c.contactManager().getContacts()) {
			sb.append("Kontak ").append(ct.getId().getInt())
					.append(" tersambung sekarang: ")
					.append(c.connectionRegistry()
							.isConnected(ct.getId())).append('\n');
			TransportProperties p = c.transportPropertyManager()
					.getRemoteProperties(ct.getId(), BluetoothConstants.ID);
			sb.append("  alamat Bluetooth lawan diketahui: ")
					.append(p.containsKey(BluetoothConstants.PROP_ADDRESS)
							&& !p.get(BluetoothConstants.PROP_ADDRESS)
							.isEmpty())
					.append(", uuid: ")
					.append(p.containsKey(BluetoothConstants.PROP_UUID))
					.append('\n');
		}
		TransportProperties mine = c.transportPropertyManager()
				.getLocalProperties(BluetoothConstants.ID);
		sb.append("Alamat Bluetooth saya diketahui: ")
				.append(mine.containsKey(BluetoothConstants.PROP_ADDRESS)
						&& !mine.get(BluetoothConstants.PROP_ADDRESS)
						.isEmpty()).append('\n');
		return sb.toString();
	}

	/** Tries to reach a contact now, unless it is connected already. */
	public void connectIfNeeded(ContactId id) {
		if (c.connectionRegistry().isConnected(id)) return;
		connectNow();
	}

	/** Forces an immediate attempt to reach contacts. */
	public void connectNow() {
		log("Menyambung ulang: transport dimatikan lalu dinyalakan...");
		c.pluginManager().setPluginEnabled(BluetoothConstants.ID, false);
		c.pluginManager().setPluginEnabled(BluetoothConstants.ID, true);
	}

	private void exchange(KeyAgreementResult r) {
		final TransportId t = r.getTransportId();
		final DuplexTransportConnection conn = r.getConnection();
		c.ioExecutor().execute(() -> {
			try {
				Contact ct = c.contactExchangeManager().exchangeContacts(conn,
						r.getMasterKey(), r.wasAlice(), true);
				ConnectionManager cm = c.connectionManager();
				cm.manageOutgoingConnection(ct.getId(), t, conn);
				log("KONTAK BERHASIL: " + ct.getAuthor().getName()
						+ " lewat " + t);
				changed();
			} catch (Exception ex) {
				log("Tukar kontak gagal: " + ex);
				try {
					conn.getReader().dispose(true, true);
					conn.getWriter().dispose(true);
				} catch (Exception ignored) {
				}
			}
		});
	}

	private void changed() {
		Listener l = listener;
		if (l != null) l.onDataChanged();
	}

	private void log(String s) {
		Log.i(TAG, s);
		Listener l = listener;
		if (l != null) l.onLog(s);
	}
}
