package com.faire.misk.event

import com.faire.core.event.EventBackfillPostEventsBlockingServer
import com.faire.core.event.EventConsumerRouter
import com.faire.core.event.PostEventsRequest
import com.faire.core.event.PostEventsResponse
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

/**
 * An API to sideload events. This avoids polluting the event stream during backfills to single services.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class EventBackfillAction @Inject constructor(
    private val eventConsumerRouter: EventConsumerRouter,
) : WebAction, EventBackfillPostEventsBlockingServer {
    @AnyServiceAccess
    @DoNotLogRequest
    @EnableInputValidation
    override fun PostEvents(request: PostEventsRequest): PostEventsResponse {
        return eventConsumerRouter.sendToConsumers(request)
    }
}
