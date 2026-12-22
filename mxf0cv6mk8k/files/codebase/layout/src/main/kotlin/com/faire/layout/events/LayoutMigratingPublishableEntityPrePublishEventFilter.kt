package com.faire.layout.events

import com.faire.core.event.PrePublishEventFilter
import com.faire.core.event.PrePublishEventFilterSubject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

/**
 * Provides a filter for migrating entities to avoid publishing events if the entity is known to not be the source
 * of truth.
 */
@VisibleForTesting
@Singleton
internal class LayoutMigratingPublishableEntityPrePublishEventFilter @Inject constructor() :
    PrePublishEventFilter {
    override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean {
        return false // we don't have any events to publish from layout for now
    }
}
