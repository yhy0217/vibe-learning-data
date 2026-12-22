package com.faire.core.event

import com.faire.multi_services.MigratingEntity

/**
 * This interface represents a replicated entity that is in the process of migrating its source of truth from
 * one service to another.
 * Any methods or fields that are needed to manage the source of truth transition are declared here.
 * Unfortunately, this cannot be an abstract class because kotlin only allows implementing one abstract class, and
 * DbTimestamptedEntity is already an abstract class which many entities inherit from.
 */
interface DbMigratingReplicatedEntity<E : VersionedEntityEvent> : DbReplicatedEntity<E>, MigratingEntity {
    /**
     * True if this entity was written from an EventConsumer. If this class also implements PublishableEntity, no event
     * will be published from the current transaction.
     * Must implement this with a @Transient field
     */
    var wasReplicated: Boolean
}
