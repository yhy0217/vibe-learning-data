package com.faire.core.event

/**
 * An external event that contains information about the publisher of the event.
 */
interface PublisherAwareExternalEvent : Event {
    fun publisher(): String? = null
    fun publisherRegion(): String? = null
}
