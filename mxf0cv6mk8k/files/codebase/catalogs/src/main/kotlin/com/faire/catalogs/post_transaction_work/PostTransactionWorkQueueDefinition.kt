package com.faire.catalogs.post_transaction_work

import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import com.google.inject.Key
import com.squareup.wire.Message
import com.squareup.wire.ProtoAdapter
import kotlin.reflect.full.findAnnotation
import kotlin.time.Duration

/**
 * One post-transaction work queue, defined once by delegating an object to [create] and installed with
 * [PostTransactionWorkQueueModule] in production or `TestPostTransactionWorkQueueModule` in tests. Annotate the object
 * with `@TagProductArea` to name the queue's owner. Bindings are keyed by payload type, so each payload proto backs at
 * most one queue.
 */
interface PostTransactionWorkQueueDefinition<T : Message<T, *>> {
    val queueName: String
    val shardSpace: PostTransactionWorkShardSpace
    val handlerKey: Key<out PostTransactionWorkHandler<T>>
    val configKey: Key<PostTransactionWorkQueueConfig<T>>
    val publisherKey: Key<PostTransactionWorkPublisher<T>>

    /** Builds the queue's config around [handler], re-reading its dynamic config from [settings] every poll cycle. */
    fun toConfig(
        handler: PostTransactionWorkHandler<T>,
        settings: Settings,
        owningProductArea: ProductArea = this.owningProductArea,
    ): PostTransactionWorkQueueConfig<T>

    companion object {
        /**
         * Defines a queue whose lease count and handler concurrency are read from [claimLeasesSetting] and
         * [handlerConcurrencySetting] on every poll cycle. Leave [handlerConcurrencySetting] unset to run handlers
         * serially.
         */
        inline fun <reified T : Message<T, *>, reified H : PostTransactionWorkHandler<T>> create(
            queueName: String,
            claimLeasesSetting: TypedFeatureSetting<Int, Unit>,
            handlerConcurrencySetting: TypedFeatureSetting<Int, Unit>? = null,
            shardSpace: PostTransactionWorkShardSpace = PostTransactionWorkShardSpace(),
            claimBatchSize: Int = PostTransactionWorkQueueConfig.DEFAULT_CLAIM_BATCH_SIZE,
            subjectIsUnitOfWork: Boolean = false,
            claimTimeout: Duration = PostTransactionWorkQueueConfig.DEFAULT_CLAIM_TIMEOUT,
            maxAttempts: Int = PostTransactionWorkQueueConfig.DEFAULT_MAX_ATTEMPTS,
            maxReclaimCycles: Int = PostTransactionWorkQueueConfig.DEFAULT_MAX_RECLAIM_CYCLES,
            initialBackoff: Duration = PostTransactionWorkQueueConfig.DEFAULT_INITIAL_BACKOFF,
            maxBackoff: Duration = PostTransactionWorkQueueConfig.DEFAULT_MAX_BACKOFF,
            pollInterval: Duration = PostTransactionWorkQueueConfig.DEFAULT_POLL_INTERVAL,
            priority: PostTransactionWorkPriority = PostTransactionWorkPriority.DEFAULT,
        ): PostTransactionWorkQueueDefinition<T> = create<T, H>(
            queueName = queueName,
            shardSpace = shardSpace,
            claimBatchSize = claimBatchSize,
            subjectIsUnitOfWork = subjectIsUnitOfWork,
            claimTimeout = claimTimeout,
            maxAttempts = maxAttempts,
            maxReclaimCycles = maxReclaimCycles,
            initialBackoff = initialBackoff,
            maxBackoff = maxBackoff,
            pollInterval = pollInterval,
            priority = priority,
            dynamicConfig = { settings ->
                PostTransactionWorkDynamicConfig(
                    claimLeases = settings.get(claimLeasesSetting),
                    maxHandlerConcurrency = handlerConcurrencySetting?.let { settings.get(it) } ?: 1,
                )
            },
        )

        /** Defines a queue whose dynamic config needs more than one setting per value; prefer the setting overload. */
        inline fun <reified T : Message<T, *>, reified H : PostTransactionWorkHandler<T>> create(
            queueName: String,
            shardSpace: PostTransactionWorkShardSpace = PostTransactionWorkShardSpace(),
            claimBatchSize: Int = PostTransactionWorkQueueConfig.DEFAULT_CLAIM_BATCH_SIZE,
            subjectIsUnitOfWork: Boolean = false,
            claimTimeout: Duration = PostTransactionWorkQueueConfig.DEFAULT_CLAIM_TIMEOUT,
            maxAttempts: Int = PostTransactionWorkQueueConfig.DEFAULT_MAX_ATTEMPTS,
            maxReclaimCycles: Int = PostTransactionWorkQueueConfig.DEFAULT_MAX_RECLAIM_CYCLES,
            initialBackoff: Duration = PostTransactionWorkQueueConfig.DEFAULT_INITIAL_BACKOFF,
            maxBackoff: Duration = PostTransactionWorkQueueConfig.DEFAULT_MAX_BACKOFF,
            pollInterval: Duration = PostTransactionWorkQueueConfig.DEFAULT_POLL_INTERVAL,
            priority: PostTransactionWorkPriority = PostTransactionWorkPriority.DEFAULT,
            noinline dynamicConfig: (Settings) -> PostTransactionWorkDynamicConfig,
        ): PostTransactionWorkQueueDefinition<T> = DefaultPostTransactionWorkQueueDefinition(
            queueName = queueName,
            shardSpace = shardSpace,
            payloadAdapter = ProtoAdapter.get(T::class.java),
            handlerKey = Key.get(typeLiteral<H>()),
            configKey = Key.get(typeLiteral<PostTransactionWorkQueueConfig<T>>()),
            publisherKey = Key.get(typeLiteral<PostTransactionWorkPublisher<T>>()),
            dynamicConfig = dynamicConfig,
            claimBatchSize = claimBatchSize,
            subjectIsUnitOfWork = subjectIsUnitOfWork,
            claimTimeout = claimTimeout,
            maxAttempts = maxAttempts,
            maxReclaimCycles = maxReclaimCycles,
            initialBackoff = initialBackoff,
            maxBackoff = maxBackoff,
            pollInterval = pollInterval,
            priority = priority,
        )
    }
}

/** The `@TagProductArea` on the definition object; fails when the object is not annotated. */
private val PostTransactionWorkQueueDefinition<*>.owningProductArea: ProductArea
    get() = requireNotNull(this::class.findAnnotation<TagProductArea>()?.area) {
        "Queue '$queueName' has no owner: annotate ${javaClass.name} with @TagProductArea"
    }

@PublishedApi
internal class DefaultPostTransactionWorkQueueDefinition<T : Message<T, *>>(
    override val queueName: String,
    override val shardSpace: PostTransactionWorkShardSpace,
    private val payloadAdapter: ProtoAdapter<T>,
    override val handlerKey: Key<out PostTransactionWorkHandler<T>>,
    override val configKey: Key<PostTransactionWorkQueueConfig<T>>,
    override val publisherKey: Key<PostTransactionWorkPublisher<T>>,
    private val dynamicConfig: (Settings) -> PostTransactionWorkDynamicConfig,
    private val claimBatchSize: Int,
    private val subjectIsUnitOfWork: Boolean,
    private val claimTimeout: Duration,
    private val maxAttempts: Int,
    private val maxReclaimCycles: Int,
    private val initialBackoff: Duration,
    private val maxBackoff: Duration,
    private val pollInterval: Duration,
    private val priority: PostTransactionWorkPriority,
) : PostTransactionWorkQueueDefinition<T> {
    override fun toConfig(
        handler: PostTransactionWorkHandler<T>,
        settings: Settings,
        owningProductArea: ProductArea,
    ): PostTransactionWorkQueueConfig<T> {
        return PostTransactionWorkQueueConfig(
            queueName = queueName,
            payloadAdapter = payloadAdapter,
            handler = handler,
            owningProductArea = owningProductArea,
            dynamicConfigProvider = { dynamicConfig(settings) },
            claimTimeout = claimTimeout,
            maxAttempts = maxAttempts,
            maxReclaimCycles = maxReclaimCycles,
            initialBackoff = initialBackoff,
            maxBackoff = maxBackoff,
            shardSpace = shardSpace,
            claimBatchSize = claimBatchSize,
            pollInterval = pollInterval,
            subjectIsUnitOfWork = subjectIsUnitOfWork,
            priority = priority,
        )
    }
}
