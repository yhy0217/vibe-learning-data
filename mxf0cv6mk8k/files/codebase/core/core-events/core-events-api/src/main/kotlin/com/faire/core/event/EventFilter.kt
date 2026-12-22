package com.faire.core.event

/**
 * Interface for event filters that determine whether an event should be published or filtered out.
 * Subclasses of EventFilter should implement the [shouldPublish] method to define the filtering criteria for events.
 *
 * To apply a new filter to the you need to bind it to a Set<EventFilter> in a guice module.
 * Example:
 * ```
 * class MyEventFilter: EventFilter {
 *   fun shouldPublish(event: Event): Boolean = false
 * }
 *
 * object MyModule: KAbstractModule() {
 *   override fun configure() {
 *     bindSet<EventFilter> {
 *       to<MyEventFilter>()
 *     }
 *   }
 * }
 * ```
 */
interface EventFilter {
    /**
     * Returns true if the event should be published, false if it should be filtered out.
     */
    fun shouldPublish(event: Event): Boolean
}
