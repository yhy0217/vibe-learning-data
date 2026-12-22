package com.faire.core.event

import com.faire.core.env.AwsRegion
import com.faire.core.env.Env
import com.faire.core.env.ServiceName
import com.faire.core.logging.LoggingMdc
import com.faire.core.time.Clock
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class EventPublishingEventWrapperComputer @Inject constructor(
    private val serviceName: ServiceName,
    private val clock: Clock,
    private val eventStreams: MutableMap<Class<out Event>, StreamName>,
    private val awsRegionProvider: Provider<AwsRegion>,
    private val migratingEventHelper: MigratingEventHelper,
    private val env: Env,
) {

    /**
     * Computes the [EventWrapper] for the given list of [events]. This will also augment any required fields for events.
     */
    fun <E : Event> computeWrappers(
        events: List<E>,
        publishedAt: DateTime,
    ): EventWrappers<E> {
        require(events.isNotEmpty()) { "Events list cannot be empty" }

        val eventClass = events.first().javaClass
        val streamName = checkNotNull(eventStreams[eventClass]) {
            "Event type ${eventClass.simpleName} not configured. " +
                "Did you forget to install a `EventPublisherModule.create<${eventClass.simpleName}>()`?"
        }
        val rootOperationId = LoggingMdc.rootOperationId()
        val rootOperationType = LoggingMdc.rootOperationType()

        val eventsWithEmittingService = events.asSequence().map { migratingEventHelper.copyWithEmittingService(it) }
        val eventWrappers = eventsWithEmittingService.map { event ->
            EventWrapper(
                event = event,
                published_at = publishedAt,
                dispatched_at = clock.currentDateTime(),
                root_operation_id = rootOperationId,
                root_operation_type = rootOperationType,
                publisher = serviceName.serviceName,
                publisher_region = awsRegionProvider.get().region,
                publisher_environment = env.name,
            )
        }

        return EventWrappers(streamName, eventWrappers.toList())
    }

    data class EventWrappers<E : Event>(
        val streamName: StreamName,
        val eventWrappers: List<EventWrapper<E>>,
    )
}
