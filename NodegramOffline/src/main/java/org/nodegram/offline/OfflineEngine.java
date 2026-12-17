package org.nodegram.offline;

import android.app.Application;
import android.content.SharedPreferences;
import android.util.Log;

import org.briarproject.bramble.BrambleAndroidEagerSingletons;
import org.briarproject.bramble.BrambleCoreEagerSingletons;
import org.briarproject.bramble.api.account.AccountManager;
import org.briarproject.bramble.api.crypto.SecretKey;
import org.briarproject.bramble.api.identity.LocalAuthor;
import org.briarproject.bramble.api.lifecycle.LifecycleManager;
import org.briarproject.bramble.api.lifecycle.LifecycleManager.StartResult;
import org.briarproject.briar.BriarCoreEagerSingletons;

import java.security.SecureRandom;

import static org.briarproject.bramble.api.lifecycle.LifecycleManager.LifecycleState.RUNNING;

/**
 * Entry point of the offline layer. Builds Briar's object graph inside the
 * host app's process and starts or stops its services. The rest of the app
 * should only talk to Briar through this class.
 */
public final class OfflineEngine {

	private static final String TAG = "NodegramOffline";

	private static OfflineEngine instance;

	private final Application app;
	private final OfflineComponent component;
	private OfflineChat chat;

	public static synchronized OfflineEngine get(Application app) {
		if (instance == null) instance = new OfflineEngine(app);
		return instance;
	}

	private OfflineEngine(Application app) {
		this.app = app;
		component = DaggerOfflineComponent.builder()
				.offlineModule(new OfflineModule(app)).build();
		BrambleCoreEagerSingletons.Helper.injectEagerSingletons(component);
		BrambleAndroidEagerSingletons.Helper.injectEagerSingletons(component);
		BriarCoreEagerSingletons.Helper.injectEagerSingletons(component);
	}

	/**
	 * Smoke test for the integration: create (or open) an account, open the
	 * encrypted database, start Briar's services and read basic state back.
	 * The database password is generated and kept in plain preferences, which
	 * is fine for this test only and must not ship (see PRD F2.8).
	 * Blocks; call from a background thread.
	 */
	public String runSmokeTest() {
		StringBuilder r = new StringBuilder();
		long t0 = System.currentTimeMillis();
		try {
			step(r, t0, "Graf Dagger terbentuk");
			SharedPreferences prefs = app.getSharedPreferences(
					"nodegram_offline_smoke", Application.MODE_PRIVATE);
			AccountManager accounts = component.accountManager();
			if (!accounts.accountExists()) {
				String pw = randomPassword();
				prefs.edit().putString("pw", pw).apply();
				boolean ok = accounts.createAccount("Nodegram Uji", pw);
				step(r, t0, "Buat akun: " + (ok ? "BERHASIL" : "GAGAL"));
				if (!ok) return finish(r, false);
			} else {
				String pw = prefs.getString("pw", null);
				if (pw == null) {
					step(r, t0, "Akun ada tetapi kata sandi uji hilang");
					return finish(r, false);
				}
				accounts.signIn(pw);
				step(r, t0, "Masuk ke akun yang ada: BERHASIL");
			}
			SecretKey key = accounts.getDatabaseKey();
			step(r, t0, "Kunci basis data tersedia: " + (key != null));
			LifecycleManager lm = component.lifecycleManager();
			StartResult result = lm.startServices(key);
			step(r, t0, "startServices: " + result);
			if (result != StartResult.SUCCESS
					&& result != StartResult.ALREADY_RUNNING) {
				return finish(r, false);
			}
			lm.waitForStartup();
			step(r, t0, "Status lifecycle: " + lm.getLifecycleState());
			LocalAuthor author = component.identityManager().getLocalAuthor();
			step(r, t0, "Identitas lokal: " + author.getName() + " ("
					+ author.getId() + ")");
			step(r, t0, "Jumlah kontak: "
					+ component.contactManager().getContacts().size());
			String link = component.contactManager().getHandshakeLink();
			step(r, t0, "Tautan tambah-kontak dibuat (panjang "
					+ link.length() + ")");
			return finish(r, lm.getLifecycleState() == RUNNING);
		} catch (Throwable e) {
			Log.e(TAG, "Smoke test failed", e);
			r.append("\nPENGECUALIAN: ").append(e).append('\n');
			return finish(r, false);
		}
	}

	private boolean started;

	/**
	 * Starts the offline services once (prototype: reuses the smoke test, which
	 * creates or opens the test account). Blocks; call from a background thread.
	 */
	public synchronized boolean ensureStarted() {
		if (started) return true;
		String r = runSmokeTest();
		started = r.contains("HASIL: LULUS");
		if (started) {
			chat().enableTransports();
		}
		return started;
	}

	/** Chat helper for the two-phone test. Call after the smoke test passed. */
	public synchronized OfflineChat chat() {
		if (chat == null) chat = new OfflineChat(component);
		return chat;
	}

	public void stop() {
		component.lifecycleManager().stopServices();
	}

	private static String randomPassword() {
		byte[] b = new byte[24];
		new SecureRandom().nextBytes(b);
		StringBuilder s = new StringBuilder();
		for (byte x : b) s.append(String.format("%02x", x));
		return s.toString();
	}

	private static void step(StringBuilder r, long t0, String msg) {
		String line = "[" + (System.currentTimeMillis() - t0) + " ms] " + msg;
		Log.i(TAG, line);
		r.append(line).append('\n');
	}

	private static String finish(StringBuilder r, boolean ok) {
		String line = ok ? "HASIL: LULUS" : "HASIL: GAGAL";
		Log.i(TAG, line);
		return r.append(line).append('\n').toString();
	}
}
