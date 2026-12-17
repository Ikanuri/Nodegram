package org.nodegram.offline;

import android.app.Application;

import org.telegram.messenger.OfflineBridge;

/** Found by reflection from Telegram's ApplicationLoader (see OfflineBridge). */
public final class TelegramBridgeInstaller {

	private TelegramBridgeInstaller() {
	}

	public static void install(Application app) {
		OfflineBridge.setImpl(new TelegramBridgeImpl(app));
	}
}
