package com.faire.core.event.e2e

import com.faire.core.env.ConfigVars
import com.faire.core.event.EventWrapper
import com.faire.core.event.StreamName
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_BUFFER_DELAY_MILLIS
import com.faire.core.event.e2e.E2EEventBusConfigKey.E2E_EVENT_BUS_BUFFER_MINIMUM_BATCH_SIZE
import com.faire.core.time.Clock
import com.faire.types.Buffer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Provides a simple thread-safe event buffer for collecting events.
 */
@Singleton
internal class E2EEventBuffer @Inject constructor(
    private val clock: Clock,
    private val configVars: ConfigVars,
) {
    private val eventBuffers = ConcurrentHashMap<StreamName, Buffer<List<EventWrapper<*>>>>()

    private val publishDelay: Duration
        get() = Duration.millis(configVars.getLong(E2E_EVENT_BUS_BUFFER_DELAY_MILLIS))

    private val publishMinimumBatchSize: Int
        get() = configVars.getInt(E2E_EVENT_BUS_BUFFER_MINIMUM_BATCH_SIZE)

    /**
     * Empty all buffered events for a [streamName].
     * @return events to publish, or empty if none available.
     */
    fun maybeDrain(streamName: StreamName): List<EventWrapper<*>> {
        return eventBuffers[streamName]?.maybeDrain() ?: listOf()
    }

    /**
     * Empty all buffer content.
     */
    fun drainAll(): Map<StreamName, List<EventWrapper<*>>> {
        return eventBuffers.mapValues { (_, buffer) -> buffer.drain() }
    }

    /**
     * Enqueue events for _eventual_ publishing.
     */
    fun bufferAndMaybeDrain(streamName: StreamName, eventWrappers: List<EventWrapper<*>>): List<EventWrapper<*>> {
        return eventBuffers.computeIfAbsent(streamName) {
            Buffer.listBuffer(
                clock = clock,
                minimumBatchSizeToFlush = publishMinimumBatchSize,
                maximumIntervalBetweenFlushes = publishDelay.millis,
            )
        }
            .addAndMaybeDrain(eventWrappers)
    }
}
