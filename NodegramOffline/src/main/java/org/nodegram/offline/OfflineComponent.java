package org.nodegram.offline;

import org.briarproject.bramble.BrambleAndroidEagerSingletons;
import org.briarproject.bramble.BrambleAndroidModule;
import org.briarproject.bramble.BrambleCoreEagerSingletons;
import org.briarproject.bramble.BrambleCoreModule;
import org.briarproject.bramble.account.NodegramAccountModule;
import org.briarproject.bramble.api.account.AccountManager;
import org.briarproject.bramble.api.contact.ContactManager;
import org.briarproject.bramble.api.identity.IdentityManager;
import org.briarproject.bramble.api.lifecycle.LifecycleManager;
import org.briarproject.bramble.mailbox.ModularMailboxModule;
import org.briarproject.bramble.system.ClockModule;
import org.briarproject.briar.BriarCoreEagerSingletons;
import org.briarproject.briar.BriarCoreModule;
import org.briarproject.briar.api.messaging.MessagingManager;

import org.briarproject.bramble.api.connection.ConnectionManager;
import org.briarproject.bramble.api.contact.ContactExchangeManager;
import org.briarproject.bramble.api.event.EventBus;
import org.briarproject.bramble.api.keyagreement.KeyAgreementTask;
import org.briarproject.bramble.api.keyagreement.PayloadEncoder;
import org.briarproject.bramble.api.keyagreement.PayloadParser;
import org.briarproject.bramble.api.lifecycle.IoExecutor;
import org.briarproject.bramble.api.plugin.PluginManager;
import org.briarproject.briar.api.conversation.ConversationManager;
import org.briarproject.briar.api.messaging.PrivateMessageFactory;

import org.briarproject.bramble.api.connection.ConnectionRegistry;
import org.briarproject.bramble.api.properties.TransportPropertyManager;

import java.util.concurrent.Executor;

import javax.inject.Provider;
import javax.inject.Singleton;

import dagger.Component;

@Singleton
@Component(modules = {
		BrambleCoreModule.class,
		BriarCoreModule.class,
		BrambleAndroidModule.class,
		NodegramAccountModule.class,
		ClockModule.class,
		ModularMailboxModule.class,
		OfflineModule.class
})
interface OfflineComponent extends BrambleCoreEagerSingletons,
		BrambleAndroidEagerSingletons, BriarCoreEagerSingletons {

	AccountManager accountManager();

	LifecycleManager lifecycleManager();

	IdentityManager identityManager();

	ContactManager contactManager();

	MessagingManager messagingManager();

	Provider<KeyAgreementTask> keyAgreementTaskProvider();

	PayloadEncoder payloadEncoder();

	PayloadParser payloadParser();

	ContactExchangeManager contactExchangeManager();

	ConnectionManager connectionManager();

	EventBus eventBus();

	PluginManager pluginManager();

	PrivateMessageFactory privateMessageFactory();

	ConversationManager conversationManager();

	ConnectionRegistry connectionRegistry();

	TransportPropertyManager transportPropertyManager();

	@IoExecutor
	Executor ioExecutor();
}
