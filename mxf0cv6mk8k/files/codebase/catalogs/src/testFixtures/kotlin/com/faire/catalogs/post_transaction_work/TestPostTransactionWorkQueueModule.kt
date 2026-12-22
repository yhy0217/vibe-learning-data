package com.faire.catalogs.post_transaction_work

import com.faire.common.test.ResettableFake
import com.faire.core.inject.typeLiteral
import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.Settings
import com.google.inject.Key
import com.google.inject.Module
import com.google.inject.Provider
import com.squareup.wire.Message
import jakarta.inject.Singleton

/** Test bindings for a [PostTransactionWorkQueueDefinition], for injectors without the post-transaction work runtime. */
object TestPostTransactionWorkQueueModule {
    /** Binds the queue's publisher to a [FakePostTransactionWorkPublisher], also injectable under its own key. */
    inline fun <reified T : Message<T, *>> recording(definition: PostTransactionWorkQueueDefinition<T>): Module =
        RecordingPostTransactionWorkQueueModule(
            definition = definition,
            fakeKey = Key.get(typeLiteral<FakePostTransactionWorkPublisher<T>>()),
        )

    /**
     * Binds the queue's [PostTransactionWorkPublisher] to a [FakeCommitDispatchingPostTransactionWorkPublisher] that runs
     * the queue's real, injected handler once the publishing transaction commits.
     */
    fun <T : Message<T, *>> dispatchingOnCommit(definition: PostTransactionWorkQueueDefinition<T>): Module =
        DispatchingOnCommitPostTransactionWorkQueueModule(definition)
}

private data class DispatchingOnCommitPostTransactionWorkQueueModule<T : Message<T, *>>(
    private val definition: PostTransactionWorkQueueDefinition<T>,
) : KAbstractModule() {
    override fun configure() {
        val handler = getProvider(definition.handlerKey)
        val settings = getProvider<Settings>()
        bind(definition.publisherKey)
            .toProvider(
                Provider {
                    FakeCommitDispatchingPostTransactionWorkPublisher(definition.toConfig(handler.get(), settings.get()))
                },
            )
            .inScope<Singleton>()
    }
}

@PublishedApi
internal data class RecordingPostTransactionWorkQueueModule<T : Message<T, *>>(
    private val definition: PostTransactionWorkQueueDefinition<T>,
    private val fakeKey: Key<FakePostTransactionWorkPublisher<T>>,
) : KAbstractModule() {
    override fun configure() {
        bind(fakeKey).toInstance(
            FakePostTransactionWorkPublisher(
                queueName = definition.queueName,
                claimBuckets = definition.shardSpace.claimBuckets,
            ),
        )
        bind(definition.publisherKey).to(fakeKey)
        bindSet<ResettableFake> { bind().to(fakeKey) }
    }
}
