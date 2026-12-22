package com.faire.core.event.e2e

import com.faire.core.event.EventConsumerRouter
import com.faire.core.event.PostEventsRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** An implementation of [InternalE2EEventsClient] that uses the local event router for monolith. */
@Singleton
internal class LocalInternalE2EEventsClient @Inject constructor(
    private val eventConsumerRouterProvider: Provider<EventConsumerRouter>,
) : InternalE2EEventsClient {
    override fun postEvents(request: PostEventsRequest) {
        eventConsumerRouterProvider.get().sendToConsumers(request)
    }
}
