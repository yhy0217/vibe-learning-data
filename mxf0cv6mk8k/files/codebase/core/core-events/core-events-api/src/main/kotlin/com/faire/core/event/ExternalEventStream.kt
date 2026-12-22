package com.faire.core.event

/**
 * Indicates that the stream is populated by an external source (ie not RealEventPublisher), so the entries
 * in the stream will not be wrapped by an EventWrapper. The stream event dispatcher needs to know this so it
 * doesn't expect the wrapper when deserializing the event.
 */
@Retention(AnnotationRetention.RUNTIME)
annotation class ExternalEventStream

fun isExternalEventStream(eventClass: Class<out Event>): Boolean {
    return eventClass.getAnnotation(ExternalEventStream::class.java) != null
}
