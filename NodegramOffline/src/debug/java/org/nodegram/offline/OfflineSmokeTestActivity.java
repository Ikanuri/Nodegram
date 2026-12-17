package org.nodegram.offline;

import android.Manifest;
import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Developer-only screen (debug builds): runs the Briar smoke test. */
public class OfflineSmokeTestActivity extends Activity {

	private TextView output;
	private Button run;

	@Override
	protected void onCreate(Bundle b) {
		super.onCreate(b);
		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(32, 64, 32, 32);
		run = new Button(this);
		run.setText("Jalankan uji Briar");
		Button perms = new Button(this);
		perms.setText("Minta izin Bluetooth");
		output = new TextView(this);
		output.setTextIsSelectable(true);
		output.setText("Belum dijalankan.");
		ScrollView scroll = new ScrollView(this);
		scroll.addView(output);
		root.addView(run);
		root.addView(perms);
		root.addView(scroll);
		setContentView(root);
		run.setOnClickListener(v -> runTest());
		perms.setOnClickListener(v -> requestBluetoothPermissions());
	}

	private void requestBluetoothPermissions() {
		if (Build.VERSION.SDK_INT >= 31) {
			requestPermissions(new String[] {
					Manifest.permission.BLUETOOTH_CONNECT,
					Manifest.permission.BLUETOOTH_SCAN,
					Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
		} else {
			requestPermissions(new String[] {
					Manifest.permission.ACCESS_FINE_LOCATION}, 1);
		}
	}

	private void runTest() {
		run.setEnabled(false);
		output.setText("Berjalan...");
		new Thread(() -> {
			String report = OfflineEngine.get(getApplication()).runSmokeTest();
			runOnUiThread(() -> {
				output.setText(report);
				run.setEnabled(true);
			});
		}, "offline-smoke").start();
	}
}
