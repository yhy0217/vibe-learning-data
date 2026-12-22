package com.faire.core.event

annotation class PrePublishEventFilterPriority(val priority: Priority) {
    enum class Priority {
        HIGH,
        NORMAL,
        LOW,
    }
}

/**
 * Decides whether the entity-change listener should publish an event for a changed entity.
 *
 * The filter receives [PrePublishEventFilterSubject] so filters that only inspect ownership or migration state do not
 * have to depend on the heavier [PublishableEntity] conversion API.
 */
fun interface PrePublishEventFilter {
    /** Events are emitted only when every registered filter returns `true`. */
    fun allowPublish(entity: PrePublishEventFilterSubject): Boolean
}

/**
 * Applies [allowPublish] only when this subject is [T].
 *
 * Pre-publish filters are registered in one heterogeneous set, so each filter must ignore entity families it does not
 * own. Use this helper from [PrePublishEventFilter.allowPublish] to make that convention explicit:
 * unrelated subjects return true, while matching subjects use [allowPublish].
 */
inline fun <reified T : Any> PrePublishEventFilterSubject.allowPublishWhenSubjectIs(
    allowPublish: (T) -> Boolean,
): Boolean = this !is T || allowPublish(this)
