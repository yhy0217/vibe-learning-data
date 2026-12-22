package com.faire.core.event.e2e

import com.faire.core.event.StreamName
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Provider
import datadog.trace.api.Trace
import jakarta.inject.Inject
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.annotation.concurrent.GuardedBy

private val logger = Logger.getLogger(ProductArea.E2E)

/**
 * Collects E2E event consumption futures and allows waiting for them to complete as part of a request completing.
 */
class E2EEventConsumptionFutureCollector @Inject internal constructor(
    private val e2EEventBusProvider: Provider<E2EEventBus>,
) {
    private val lock = Any()

    @GuardedBy("lock")
    @Volatile
    private var completed: Boolean = false

    @GuardedBy("lock")
    private val futuresByStreamName = mutableMapOf<StreamName, MutableList<CompletableFuture<*>>>()

    internal fun addEventPublishFutures(streamName: StreamName, futures: Collection<CompletableFuture<*>>) {
        check(!completed) { "addEventPublishFuture() called after joinAll() has already been called" }

        synchronized(lock) {
            check(!completed) { "addEventPublishFuture() called after joinAll() has already been called" }

            this.futuresByStreamName.merge(streamName, futures.toMutableList()) { left, right ->
                left += right
                left
            }
        }
    }

    @Trace
    fun joinAll(timeout: Duration) {
        check(!completed) { "joinAll() called after joinAll() has already been called" }

        // Before we wait for all the futures to complete, we need to publish all the events to the streams.
        // Some events may be waiting for their "delay" to publish, this will empty those.
        //
        // We do this between setting `completed = true` as we want to ensure that we can schedule any events that
        // are waiting.
        e2EEventBusProvider.get().publishBufferedEventsForStreams()

        synchronized(lock) {
            check(!completed) { "joinAll() called after joinAll() has already been called" }
            completed = true
        }

        val futures = futuresByStreamName.values.flatten()

        CompletableFuture.allOf(*futures.toTypedArray())
            .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS)
            .exceptionally { th ->
                val pendingByName = futuresByStreamName.mapValues { (_, futures) -> futures.count { !it.isDone } }
                    .filterValues { it > 0 }

                val pendingCount = pendingByName.values.sum()

                logger.warn(
                    throwable = th,
                    message = "Timed out before all consumers finished processing. pendingCount=$pendingCount",
                    metadata = mapOf("faire.streams" to pendingByName),
                )

                null
            }
            .get()
    }
}
