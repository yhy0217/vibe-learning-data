package com.faire.core.event

import com.faire.core.env.ServiceName
import org.joda.time.DateTime

/**
 * Defines the interface to publish events directly to a single target service instead of publishing events to a
 * topic/stream that is consumed by multiple services as in [EventPublisher].
 *
 * This interface was created to be used for backfilling events to a single service and should not be used for
 * publishing events in normal code paths.
 */
interface DirectEventPublisher {
    fun <E : Event> publish(targetServiceName: ServiceName, event: E)

    /**
     * @param excludedConsumerNames consumers on the target service that don't receive [events], each named by its
     *   fully qualified or simple class name. Throws if the target doesn't confirm it skipped them. A target running
     *   older code ignores the names and has already delivered [events] to every consumer by the time this throws, so
     *   the target must support excludedConsumerNames before this is called with any.
     */
    fun <E : Event> publishBatch(
        targetServiceName: ServiceName,
        events: List<E>,
        publishedAt: DateTime,
        excludedConsumerNames: Set<String> = setOf(),
    )
}
