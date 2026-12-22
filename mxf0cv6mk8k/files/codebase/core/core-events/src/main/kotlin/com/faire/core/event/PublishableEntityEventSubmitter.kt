package com.faire.core.event

import com.faire.core.env.ServiceName
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PublishableEntityEventSubmitter @Inject internal constructor(
    private val clock: Clock,
    @ForBackfillOnly private val directEventPublisher: DirectEventPublisher,
    private val eventPublisher: EventPublisher,
) {
    /**
     * Publishes a batch of events to the event stream. If the service name is null or blank, it publishes
     * to the default event stream. Otherwise, it publishes to a specific service via RPC.
     *
     * @param serviceName The name of the service to publish events to. If null or blank, publishes to the default stream.
     * @param events The list of events to publish.
     * @param excludedConsumerNames Consumers on the target service to skip. Must be empty when publishing to all
     *   services.
     */
    fun <E : Event> publishEventsToService(
        serviceName: String?,
        events: List<E>,
        excludedConsumerNames: Set<String> = setOf(),
    ) {
        if (serviceName.isNullOrBlank()) {
            require(excludedConsumerNames.isEmpty()) {
                "excludedConsumerNames cannot be used when publishing to all services"
            }
        }
        if (events.isEmpty()) return

        val now = clock.currentDateTime()

        if (serviceName.isNullOrBlank()) {
            eventPublisher.publishBatch(events, now)
        } else {
            directEventPublisher.publishBatch(
                targetServiceName = ServiceName(serviceName),
                events = events,
                publishedAt = now,
                excludedConsumerNames = excludedConsumerNames,
            )
        }
    }
}
