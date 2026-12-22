package com.faire.core.event

import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.WriteSession
import kotlin.reflect.KClass
import kotlin.reflect.full.isSubclassOf

/**
 * An entity that is not the source of truth.
 * It is replicated from the source of truth via events.
 */
interface DbReplicatedEntity<E : VersionedEntityEvent> : DbEntity, ChildEntity {
    /**
     * Tracks the version (typically from the hibernate @Version column on a [PublishableEntity]) of the source entity,
     * so the [EventConsumer] can determine if the current [VersionedEntityEvent] can be skipped or must be consumed.
     *
     * * If `VersionedEntityEvent.version < this.sourceVersion`, the event will be ignored.
     * * If `VersionedEntityEvent.version > this.sourceVersion`, the event will be consumed (by calling sync()).
     *
     * In order to simplify backfills after changing the data in the event, we will also re-consume the event if
     * `VersionedEntityEvent.version == this.sourceVersion`.
     *
     * NOTE: This is independent of this entity's @Version column since we want to have safe updates in our
     * [EventConsumer] using hibernate's optimistic locking mechanism.
     */
    var sourceVersion: Long

    /**
     * Updates this entity with the data from [event].
     */
    fun sync(event: E)

    /** Called after sync, offers a chance to create or modify entities after the ID for the entity has been set. */
    fun syncChildEntities(
        session: WriteSession,
        event: E,
    ): Unit = Unit

    /**
     * Called when the entity replication framework needs to initialize a new database entity to store.
     *
     * Use this to specify values for any fields that are required to be set that are invariant or not otherwise set in
     * [sync] or [syncChildEntities].  For example, generating a random ID: `this.id = Id.generate()`.
     */
    fun initialize(session: WriteSession, event: E)
}

/**
 * Checks if [this] type is a replicated entity but not migrating. This check is useful to avoid operations on
 * [DbReplicatedEntity] where that entity is _not_ a source of truth.
 */
fun KClass<out DbEntity>.isReplicatedButNotMigrating(): Boolean {
    return isSubclassOf(DbReplicatedEntity::class) &&
        !isSubclassOf(DbMigratingReplicatedEntity::class)
}
