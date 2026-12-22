package com.faire.catalogs.post_transaction_work.backfill

import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.client.spi.BackfillBackend
import app.cash.backfila.client.spi.BackfillRegistration
import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueConfig
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStoreModule
import com.faire.core.misk.inject.KAbstractModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass
import app.cash.backfila.client.spi.BackfillOperator as SpiBackfillOperator

/**
 * Registers the single custom [PostTransactionWorkReEnqueueBackfillOperator] with Backfila.
 *
 * This is the durable-work analogue of `HibernateBackfilaBackend`: an entity-free [BackfillBackend] for a table that is
 * not a Hibernate entity. It contributes to the same `Set<BackfillBackend>` the Backfila startup configurator and
 * operator factory consume, so no other wiring changes are needed. The registered queue configs define which queues a
 * run may heal.
 */
@Singleton
internal class PostTransactionWorkReEnqueueBackfillBackend @Inject constructor(
    private val reEnqueuer: PostTransactionWorkReEnqueuer,
    queueConfigs: Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>,
) : BackfillBackend {
    private val registeredQueueNames: Set<String> = queueConfigs.mapTo(mutableSetOf()) { it.queueName }

    override fun create(backfillName: String): SpiBackfillOperator? {
        if (backfillName != PostTransactionWorkReEnqueueBackfillOperator.BACKFILL_NAME) {
            return null
        }
        return PostTransactionWorkReEnqueueBackfillOperator(
            reEnqueuer = reEnqueuer,
            parametersOperator = BackfilaParametersOperator(ReEnqueueDeadLettersParameters::class),
            registeredQueueNames = registeredQueueNames,
        )
    }

    override fun backfills(): Set<BackfillRegistration> {
        return setOf(
            BackfillRegistration(
                name = PostTransactionWorkReEnqueueBackfillOperator.BACKFILL_NAME,
                description = "Re-enqueue dead-lettered jobs in registered catalogs durable-work queues back to pending.",
                // The Cash SPI types parametersClass as the invariant KClass<Any>; mirror HibernateBackfilaBackend and
                // widen our concrete parameters class to match. backfilaParametersFromClass reads the real class via
                // reflection, so the registered queueName parameter is still discovered.
                parametersClass = ReEnqueueDeadLettersParameters::class as KClass<Any>,
                deleteBy = null,
            ),
        )
    }
}

/**
 * Installs the dead-letter re-enqueue [BackfillBackend] and the store it writes through. It needs no worker runtime;
 * the queues it may heal come from the registered [PostTransactionWorkQueueConfig]s.
 */
object PostTransactionWorkReEnqueueBackfillModule : KAbstractModule() {
    override fun configure() {
        install(PostTransactionWorkStoreModule)
        bindSet<BackfillBackend> {
            to<PostTransactionWorkReEnqueueBackfillBackend>()
        }
    }
}
