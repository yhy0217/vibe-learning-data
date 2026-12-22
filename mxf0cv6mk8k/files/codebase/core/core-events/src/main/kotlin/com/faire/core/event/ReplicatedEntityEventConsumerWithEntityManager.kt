package com.faire.core.event

import com.faire.persistence.WriteSession
import jakarta.inject.Inject

/**
 * A version of entity event consumer (see original [ReplicatedEntityEventConsumer]) with its own entity manager in
 * charge of syncing the replicated entity as well as have side effects
 *
 * eg: Doing an action postInsert or postUpdate
 */
abstract class ReplicatedEntityEventConsumerWithEntityManager<T, E> :
    ReplicatedEntityEventConsumer<T, E>(),
    ReplicatedEntityEventConsumerContracts<T, E>
    where E : VersionedEntityEvent,
          E : Event,
          T : DbReplicatedEntity<E> {

    @Inject
    private lateinit var replicatedEntityManager: ReplicatedEntityManager<T, E>

    final override fun syncDbEntities(session: WriteSession, dbEntity: T, event: E, isUpdate: Boolean) {
        replicatedEntityManager.handleSync(
            session = session,
            entity = dbEntity,
            event = event,
            isNew = !isUpdate,
        )
    }
}
