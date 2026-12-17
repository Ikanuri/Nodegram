package org.briarproject.bramble.account;

import org.briarproject.bramble.api.account.AccountManager;

import javax.inject.Singleton;

import dagger.Module;
import dagger.Provides;

/**
 * Lives in Briar's package because AndroidAccountManager is package-private.
 */
@Module
public class NodegramAccountModule {

	@Provides
	@Singleton
	AccountManager provideAccountManager(AndroidAccountManager accountManager) {
		return accountManager;
	}
}
