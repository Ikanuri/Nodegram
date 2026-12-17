package org.nodegram.offline;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.briarproject.bramble.api.contact.ContactId;

import java.util.List;

/**
 * Developer-only screen (debug builds): Briar smoke test and the two-phone
 * test (add contact with a pasted code, send and read messages).
 */
public class OfflineSmokeTestActivity extends Activity
		implements OfflineChat.Listener {

	private TextView output, myCode, chatView;
	private ScrollView logScroll;
	private EditText remoteCode, message;
	private Button run;
	private final StringBuilder log = new StringBuilder();
	private volatile boolean started;

	@Override
	protected void onCreate(Bundle b) {
		super.onCreate(b);
		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(24, 48, 24, 160);

		run = btn(root, "1. Jalankan uji Briar (wajib dulu)");
		Button perms = btn(root, "2. Minta izin Bluetooth/lokasi");
		Button listen = btn(root,
				"3. Mulai tambah kontak (tampilkan kode saya)");
		myCode = new TextView(this);
		myCode.setTextIsSelectable(true);
		myCode.setText("Kode saya: (belum ada)");
		root.addView(myCode);
		Button copy = btn(root, "Salin kode saya");
		remoteCode = new EditText(this);
		remoteCode.setHint("Tempel kode dari ponsel lain di sini");
		root.addView(remoteCode);
		Button connect = btn(root, "4. Hubungkan (HANYA di satu ponsel)");

		message = new EditText(this);
		message.setHint("Tulis pesan");
		root.addView(message);
		Button send = btn(root, "5. Kirim pesan ke kontak pertama");
		Button refresh = btn(root, "Segarkan percakapan");
		Button diag = btn(root, "Diagnosa sambungan");
		Button now = btn(root, "Sambung ke kontak sekarang");
		chatView = new TextView(this);
		chatView.setText("Percakapan: (kosong)");
		root.addView(chatView);

		output = new TextView(this);
		output.setTextIsSelectable(true);
		output.setText("Belum dijalankan.");
		ScrollView scroll = new ScrollView(this);
		logScroll = scroll;
		scroll.addView(output);
		root.addView(scroll, new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
		setContentView(root);

		run.setOnClickListener(v -> runTest());
		perms.setOnClickListener(v -> requestPermissionsNow());
		listen.setOnClickListener(v -> startListening());
		copy.setOnClickListener(v -> {
			ClipboardManager cm = (ClipboardManager)
					getSystemService(Context.CLIPBOARD_SERVICE);
			cm.setPrimaryClip(ClipData.newPlainText("kode",
					myCode.getText().toString().replace("Kode saya: ", "")));
			onLog("Kode disalin ke papan klip");
		});
		connect.setOnClickListener(v -> {
			final String code = remoteCode.getText().toString();
			bg(() -> OfflineEngine.get(getApplication()).chat()
					.connectToRemote(code));
		});
		send.setOnClickListener(v -> {
			final String text = message.getText().toString();
			bg(() -> {
				OfflineChat c = OfflineEngine.get(getApplication()).chat();
				ContactId id = c.firstContact();
				if (id == null) {
					onLog("Belum ada kontak.");
				} else {
					c.send(id, text);
				}
			});
		});
		refresh.setOnClickListener(v -> onDataChanged());
		diag.setOnClickListener(v -> bg(() -> onLog("--- DIAGNOSA ---\n"
				+ OfflineEngine.get(getApplication()).chat().diagnose())));
		now.setOnClickListener(v -> bg(() ->
				OfflineEngine.get(getApplication()).chat().connectNow()));
	}

	private Button btn(LinearLayout root, String t) {
		Button x = new Button(this);
		x.setText(t);
		x.setAllCaps(false);
		root.addView(x);
		return x;
	}

	private void bg(ThrowingRunnable r) {
		new Thread(() -> {
			try {
				if (!started) {
					onLog("Jalankan langkah 1 dulu.");
					return;
				}
				r.run();
			} catch (Throwable e) {
				onLog("Galat: " + e);
			}
		}, "offline-ui").start();
	}

	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	private void startListening() {
		// Bluetooth discoverable is needed so the other phone can find us.
		if (BluetoothAdapter.getDefaultAdapter() != null) {
			Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
			i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300);
			try {
				startActivityForResult(i, 2);
			} catch (Exception e) {
				onLog("Tidak bisa minta discoverable: " + e);
			}
		}
		bg(() -> {
			OfflineChat c = OfflineEngine.get(getApplication()).chat();
			c.setListener(this);
			c.startListening();
		});
	}

	private void requestPermissionsNow() {
		if (Build.VERSION.SDK_INT >= 31) {
			requestPermissions(new String[] {
					Manifest.permission.BLUETOOTH_CONNECT,
					Manifest.permission.BLUETOOTH_SCAN,
					Manifest.permission.BLUETOOTH_ADVERTISE,
					Manifest.permission.ACCESS_FINE_LOCATION}, 1);
		} else {
			requestPermissions(new String[] {
					Manifest.permission.ACCESS_FINE_LOCATION}, 1);
		}
	}

	private void runTest() {
		run.setEnabled(false);
		output.setText("Berjalan...");
		new Thread(() -> {
			OfflineEngine e = OfflineEngine.get(getApplication());
			String report = e.runSmokeTest();
			started = report.contains("HASIL: LULUS");
			if (started) e.chat().setListener(this);
			runOnUiThread(() -> {
				output.setText(report);
				run.setEnabled(true);
			});
		}, "offline-smoke").start();
	}

	@Override
	public void onLog(String line) {
		synchronized (log) {
			log.append(line).append('\n');
		}
		final String all;
		synchronized (log) {
			all = log.toString();
		}
		runOnUiThread(() -> {
			output.setText(all);
			logScroll.post(() -> logScroll.fullScroll(
					android.view.View.FOCUS_DOWN));
		});
	}

	@Override
	public void onLocalCode(String code) {
		runOnUiThread(() -> myCode.setText("Kode saya: " + code));
	}

	@Override
	public void onDataChanged() {
		bg(() -> {
			OfflineChat c = OfflineEngine.get(getApplication()).chat();
			List<String> contacts = c.listContacts();
			ContactId id = c.firstContact();
			StringBuilder sb = new StringBuilder("Kontak: " + contacts + "\n");
			if (id != null) {
				for (String l : c.conversation(id)) sb.append(l).append('\n');
			}
			final String s = sb.toString();
			runOnUiThread(() -> chatView.setText(s));
		});
	}
}
