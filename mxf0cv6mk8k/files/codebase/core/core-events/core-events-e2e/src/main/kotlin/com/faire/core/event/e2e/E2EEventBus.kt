package com.faire.core.event.e2e

import com.faire.core.event.EventBus

internal interface E2EEventBus : EventBus {
    /**
     * Publishes all enqueued events immediately.
     */
    fun publishBufferedEventsForStreams()
}
