package com.faire.core.event

import com.faire.api.ApiException
import com.faire.core.env.ServiceName
import com.faire.core.event.integration.EventProcessingServiceApi
import com.faire.core.http.executeCatching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.safeExecuteOrThrow
import com.faire.core.time.Clock
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.util.Optional

private val BACKEND_SERVICE_NAMES = setOf("backend", "backend-worker")

@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class EventBackfillDirectEventPublisher @Inject constructor(
    private val eventBackfillClientFactory: EventBackfillClientFactory,
    private val eventProcessingServiceApi: Optional<EventProcessingServiceApi>,
    private val eventPublishingEventWrapperComputer: EventPublishingEventWrapperComputer,
    private val eventConsumerRouter: EventConsumerRouter,
    private val gson: Gson,
    private val clock: Clock,
    private val eventFilterManager: EventFilterManager,
    private val serviceName: ServiceName,
) : DirectEventPublisher {
    override fun <E : Event> publish(targetServiceName: ServiceName, event: E) {
        publishBatch(targetServiceName, listOf(event), clock.currentDateTime())
    }

    override fun <E : Event> publishBatch(
        targetServiceName: ServiceName,
        events: List<E>,
        publishedAt: DateTime,
        excludedConsumerNames: Set<String>,
    ) {
        val filteredEvents = events.filter { eventFilterManager.shouldPublishEvent(it) }
        if (filteredEvents.isEmpty()) return

        val computedWrappers = eventPublishingEventWrapperComputer.computeWrappers(filteredEvents, publishedAt)
        val request = PostEventsRequest(
            eventStreamName = computedWrappers.streamName.streamName,
            events = computedWrappers.eventWrappers.map { gson.toJson(it) },
            excludedConsumerNames = excludedConsumerNames.toList(),
        )

        val response = when {
            targetServiceName.serviceName in BACKEND_SERVICE_NAMES && serviceName.serviceName in BACKEND_SERVICE_NAMES -> {
                // Backend targeting itself: deliver in-process instead of making a self-referential HTTP
                // call, mirroring what BackendEventProcessingServiceApi.postEvents does server-side.
                eventConsumerRouter.sendToConsumers(request)
            }
            targetServiceName.serviceName in BACKEND_SERVICE_NAMES -> {
                if (eventProcessingServiceApi.isEmpty) {
                    error(
                        "EventProcessingServiceApi is not bound. Install BackendEventProcessingApiCallerModule in your service",
                    )
                }
                eventProcessingServiceApi.get().postEvents(request).safeExecuteOrThrow {
                    ApiException.serviceUnavailable("Failed to post events: $request")
                }
            }
            else -> {
                val eventBackfillClient = eventBackfillClientFactory.createByName(targetServiceName)
                eventBackfillClient.PostEvents().executeCatching(request).getOrThrow()
            }
        }

        check(excludedConsumerNames.isEmpty() || response.excludedConsumerNamesApplied == true) {
            "${targetServiceName.serviceName} did not apply excludedConsumerNames $excludedConsumerNames and may " +
                "have delivered to them. Deploy it with excludedConsumerNames support before retrying."
        }
    }
}
