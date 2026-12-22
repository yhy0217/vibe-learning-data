package com.faire.catalogs.post_transaction_work

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.settings.Settings
import com.google.inject.Provider
import com.squareup.wire.Message
import jakarta.inject.Singleton

/**
 * Registers [definition]'s queue with the worker: binds its config as a singleton built from the injected handler and
 * [Settings], and its [PostTransactionWorkPublisher]. Equal per [definition], so installing it repeatedly is a no-op.
 */
data class PostTransactionWorkQueueModule<T : Message<T, *>>(
    private val definition: PostTransactionWorkQueueDefinition<T>,
) : KAbstractModule() {
    override fun configure() {
        val handler = getProvider(definition.handlerKey)
        val settings = getProvider<Settings>()
        bind(definition.configKey)
            .toProvider(Provider { definition.toConfig(handler.get(), settings.get()) })
            .inScope<Singleton>()
        newSetBinder<PostTransactionWorkQueueConfig<*>>().addBinding().to(definition.configKey)

        val store = getProvider<PostTransactionWorkStore>()
        val clock = getProvider<Clock>()
        val config = getProvider(definition.configKey)
        val payloadValidation = getProvider<PostTransactionWorkPayloadValidation>()
        bind(definition.publisherKey)
            .toProvider(
                Provider {
                    createPostTransactionWorkPublisher(store.get(), clock.get(), config.get(), payloadValidation.get())
                },
            )
            .inScope<Singleton>()
    }
}
