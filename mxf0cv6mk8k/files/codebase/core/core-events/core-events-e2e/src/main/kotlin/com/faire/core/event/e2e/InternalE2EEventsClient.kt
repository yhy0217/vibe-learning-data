package com.faire.core.event.e2e

import com.faire.core.event.PostEventsRequest

/** An interface to post E2E events. */
interface InternalE2EEventsClient {
    fun postEvents(request: PostEventsRequest)
}
