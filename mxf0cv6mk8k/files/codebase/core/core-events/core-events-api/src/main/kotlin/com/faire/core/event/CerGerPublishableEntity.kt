package com.faire.core.event

import com.faire.core.cache.WireAdapter

/**
 * Sibling of [PublishableEntity] for entities that coordinate Custom Event Replication (CER) with
 * Generic Event Replication (GER).
 *
 * Intentionally does **not** extend [PublishableEntity] so [PublishableEntityChangeEventListener]
 * continues to ignore implementors.
 */
interface CerGerPublishableEntity<out E : GerCerVersionedEntityEvent> : PrePublishEventFilterSubject {
    val version: Long
    fun getEvent(wireAdapter: WireAdapter): E
}
