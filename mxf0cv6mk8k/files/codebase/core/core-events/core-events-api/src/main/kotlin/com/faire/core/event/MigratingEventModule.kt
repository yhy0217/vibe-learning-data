package com.faire.core.event

import com.faire.core.misk.inject.KAbstractModule
import kotlin.reflect.KClass

/**
 * Defines a base module for binding [MigratingEvent]s to their respective [MultiSourceEventSourceProvider]s.
 */
abstract class MigratingEventModule : KAbstractModule() {
    /**
     * Binds [events] to a [sourceProvider].
     */
    fun bind(
        sourceProvider: KClass<out MultiSourceEventSourceProvider>,
        events: Collection<KClass<out MigratingEvent>>,
    ) {
        newMapBinder<KClass<out MigratingEvent>, MultiSourceEventSourceProvider>().apply {
            for (event in events) {
                addBinding(event).to(sourceProvider.java)
            }
        }
    }
}
