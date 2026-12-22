package com.faire.core.event

/**
 * As [MigratingEvent]s can be published by multiple services throughout a service extraction, this interface provides
 * a way to check if the publisher service is Primary Source for the given event.
 *
 * The Primary Source refers to the single service that's allowed to publish the event.
 */
interface MultiSourceEventSourceProvider {
    /**
     * Answers if the current service is the Primary Source for the given event.
     */
    fun isPublisherPrimary(event: MigratingEvent): Boolean
}
