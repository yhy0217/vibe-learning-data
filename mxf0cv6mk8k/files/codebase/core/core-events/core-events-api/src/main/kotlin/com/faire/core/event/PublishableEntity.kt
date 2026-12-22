package com.faire.core.event

import com.faire.core.cache.WireAdapter

/**
 * Full contract for entities that publish events through the entity-change listener.
 *
 * This interface carries [WireAdapter] because event conversion can require localized or cached proto serialization.
 * That dependency makes this contract heavier than [PrePublishEventFilterSubject] — code that only needs to decide
 * whether to publish (pre-publish filters, ownership checks) should depend on the marker instead.
 *
 * @see PrePublishEventFilterSubject the lightweight marker for code that only filters
 */
interface PublishableEntity<out E : Event> : PrePublishEventFilterSubject {
    val version: Long
    fun getEvent(wireAdapter: WireAdapter): E
}
