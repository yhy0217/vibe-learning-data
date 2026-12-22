package com.faire.core.event

import org.joda.time.DateTime

interface EventPublisher {
    fun <E : Event> publish(event: E)

    fun <E : Event> publishAsync(event: E)

    fun <E : Event> publishBatch(
        events: List<E>,
        /**
         * Allows callers to specify [EventWrapper.published_at] to account for when the action that triggered a publish
         * happened instead of when the call to [publishBatch] happens.
         *
         * For example a publish call due to a [PublishableEntity] update may consider [publishedAt] to be when the entity
         * changed, instead of when the call to [publishBatch] happens since that runs in a job and can be delayed.
         */
        publishedAt: DateTime,
    )

    fun <E : Event> publishBatchAsync(
        events: List<E>,
        publishedAt: DateTime,
    )
}
