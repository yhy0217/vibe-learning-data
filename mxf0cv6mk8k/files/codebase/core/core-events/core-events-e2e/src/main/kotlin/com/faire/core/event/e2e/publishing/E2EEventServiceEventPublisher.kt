package com.faire.core.event.e2e.publishing

import com.faire.core.event.EventWrapper
import com.faire.core.event.StreamName

/**
 * Provides functionality for E2E to directly publish events without Kafka to different services.
 */
internal interface E2EEventServiceEventPublisher {
    fun publishEvents(streamName: StreamName, eventWrappers: List<EventWrapper<*>>)
}
