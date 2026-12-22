package com.faire.core.event

import javax.persistence.Version

/** Event for an entity that uses [Version] for optimistic locking. */
interface VersionedEntityEvent : Event {
    val version: Long
}
