package com.faire.core.event

import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Module
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.EVENTS)

/**
 * Provides a handler for events that does nothing. This is used to satisfy test requirements. If you are using this
 * be _very_ careful as it can hide real defects in your code of dead event APIs.
 *
 * @see NoopConsumerModule
 */
@TagProductArea(ProductArea.EVENTS)
@Singleton
class NoopEventConsumer<E : Event> @Inject internal constructor() : SingleEventConsumer<E> {
    override fun consume(event: E) {
        logger.info("NoopEventConsumer: consuming event", mapOf("event" to event))
    }

    companion object {
        /**
         * @see com.faire.core.event.NoopEventConsumer
         */
        inline fun <reified E : Event> NoopConsumerModule(): Module {
            return SingleEventConsumerModule.create<NoopEventConsumer<E>>()
        }
    }
}
