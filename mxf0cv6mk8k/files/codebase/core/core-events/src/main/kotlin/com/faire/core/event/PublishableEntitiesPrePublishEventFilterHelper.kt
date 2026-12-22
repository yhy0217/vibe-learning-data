package com.faire.core.event

import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.jvm.java

@Singleton
internal class PublishableEntitiesPrePublishEventFilterHelper @Inject constructor(
    private val filtersProvider: Provider<Set<PrePublishEventFilter>>,
) {
    fun allowPublish(entity: PrePublishEventFilterSubject): Boolean {
        return filtersProvider.get()
            .sortedBy { filter ->
                filter::class.java.getAnnotation(PrePublishEventFilterPriority::class.java)?.priority ?:
                    PrePublishEventFilterPriority.Priority.NORMAL
            }
            .all { it.allowPublish(entity) }
    }
}
