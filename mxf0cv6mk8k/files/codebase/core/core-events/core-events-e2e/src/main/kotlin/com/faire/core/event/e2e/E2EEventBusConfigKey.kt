package com.faire.core.event.e2e

import com.faire.core.env.ConfigKey
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Configuration values for E2E tests.
 */
@TagProductArea(ProductArea.E2E)
enum class E2EEventBusConfigKey(private val defaultValue: String) : ConfigKey {
    E2E_EVENT_BUS_SERVICE_URLS(""),

    /**
     * How long to delay publishing events to enable batching of events.
     */
    E2E_EVENT_BUS_BUFFER_DELAY_MILLIS("100"),

    /**
     * How many events to buffer before we force a batch to be sent.
     */
    E2E_EVENT_BUS_BUFFER_MINIMUM_BATCH_SIZE("5"),

    /**
     * The number of threads to use for posting events directly to services.
     */
    E2E_EVENT_BUS_THREAD_POOL_SIZE("128"),

    /**
     * Max number of events waiting to be sent synchronously in E2EEventBus.
     */
    E2E_EVENT_BUS_QUEUE_SIZE("10000"),

    /**
     * Timeout for service -> backend monolith HTTP calls.
     */
    E2E_EVENT_BUS_BACKEND_TIMEOUT_MILLIS("5000"),

    /**
     * Timeout for an event (or batch) to get consumed on all services.
     * Note that we don't cancel the requests even when the timeout is exceeded.
     */
    E2E_EVENT_BUS_PUBLISH_TIMEOUT_MILLIS("15000"),

    /**
     * True if aync event waiting is enabled.
     */
    E2E_ENABLE_ASYNC_EVENT_WAITING("true"),
    ;

    override fun getDefaultValue(): String? = defaultValue
}
