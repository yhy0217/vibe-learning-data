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
     * @param excludedConsumerNames Consumers on the target service to skip; must be empty when [serviceName] is null or blank.
     */
    fun <E : Event> publishEventsToService(
        serviceName: String?,
        events: List<E>,
        excludedConsumerNames: Set<String> = setOf(),
    ) {
        require(!serviceName.isNullOrBlank() || excludedConsumerNames.isEmpty()) {
            "excludedConsumerNames is only supported when targeting a specific service"
        }

        if (events.isEmpty()) return

        val now = clock.currentDateTime()

        if (serviceName.isNullOrBlank()) {
            eventPublisher.publishBatch(events, now)
        } else {
            // Publish to a single service to avoid polluting the stream for all services.
            directEventPublisher.publishBatch(ServiceName(serviceName), events, now, excludedConsumerNames)
        }
    }
}
