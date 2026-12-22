package com.faire.core.event

import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * An implementation of [ReplicatedEntityEventConsumer] for events of [DbExposedEntity].
 *
 * Offers a default implementation of [getEntityOrNull] that looks up the entity by token.
 */
@Singleton
@SuppressWarnings("IngressMissingProductArea") // This is a core class, never exposed directly.
open class ExposedReplicatedEntityEventConsumer<T, E> @Inject constructor() :
    ReplicatedEntityEventConsumer<T, E>(),
    ReplicatedEntityEventConsumerContracts<T, E>
    where E : VersionedEntityEvent,
          E : Event,
          E : ExposedEntityEvent<*>,
          T : DbReplicatedEntity<E>,
          T : DbExposedEntity<*> {

    override fun getEntityOrNull(session: ReadSession, event: E): T? {
        return session.createCriteria(entityType.rawType as Class<DbEntity>)
            .addEq("token", event.token)
            .uniqueResult() as T?
    }
}
