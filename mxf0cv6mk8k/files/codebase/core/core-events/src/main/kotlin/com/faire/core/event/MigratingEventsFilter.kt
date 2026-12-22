package com.faire.core.event

import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

@Singleton
internal class MigratingEventsFilter @Inject constructor(
    private val eventSourceProviders: Map<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>,
) : EventFilter {
    override fun shouldPublish(event: Event): Boolean {
        // If the event is not a migrating event, we know we can publish it unconditionally since it's fully managed by a
        // single service.
        // We publish the events if the source provider is missing and must ensure they are correctly bound using tests.
        return event !is MigratingEvent || (eventSourceProviders[event::class]?.isPublisherPrimary(event) ?: true)
    }
}
