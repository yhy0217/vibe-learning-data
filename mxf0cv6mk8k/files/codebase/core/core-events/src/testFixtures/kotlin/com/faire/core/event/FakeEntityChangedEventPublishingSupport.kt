package com.faire.core.event

import com.faire.common.test.ResettableFake
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbEntity
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.persister.entity.EntityPersister
import org.joda.time.DateTime

/**
 * Satisfies the [EntityChangedEventPublishingSupport] binding required by
 * [com.faire.persistence.MigratingEntityReplicationListener] for tests that install generic event
 * replication without the publishable events stack.
 */
object FakeEntityChangedEventPublishingSupportModule : KAbstractModule() {
    override fun configure() {
        bind<EntityChangedEventPublishingSupport>().to<FakeEntityChangedEventPublishingSupport>()
    }
}

@Singleton
class FakeEntityChangedEventPublishingSupport @Inject constructor() :
    EntityChangedEventPublishingSupport,
    ResettableFake {

    val builtEntities = mutableListOf<DbEntity>()
    val builtFlags = mutableListOf<Boolean?>()
    val publishedEvents = mutableListOf<PreparedEntityChangedEvent>()

    override fun build(
        session: WriteSession,
        entity: DbEntity,
        persister: EntityPersister,
        state: Array<*>,
        transactor: Transactor,
        performCerReplication: Boolean?,
    ): PreparedEntityChangedEvent {
        builtEntities += entity
        builtFlags += performCerReplication
        return PreparedEntityChangedEvent(
            job = EntityChangedEventJob(
                entityDescriptors = setOf(),
                entityTableName = "",
                entityChangedAt = DateTime(0L),
            ),
            entityClass = entity::class,
            primaryKey = session.getSerializablePrimaryKey(entity),
        )
    }

    override fun publish(
        session: WriteSession,
        prepared: PreparedEntityChangedEvent,
        transactor: Transactor,
    ) {
        publishedEvents += prepared
    }

    override fun reset() {
        builtEntities.clear()
        builtFlags.clear()
        publishedEvents.clear()
    }
}
