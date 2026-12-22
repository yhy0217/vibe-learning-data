package com.faire.core.event

import com.faire.persistence.WriteSession
import jakarta.inject.Inject

/**
 * A version of entity batch event consumer (see original [BatchReplicatedEntityEventConsumer]) with its own entity
 * manager in charge of syncing the replicated entity as well as have side effects
 *
 * eg: Doing an action postInsert or postUpdate
 */
abstract class BatchReplicatedEntityEventConsumerWithEntityManager<T, E, K> :
    BatchReplicatedEntityEventConsumer<T, E, K>(),
    ReplicatedEntityEventConsumerContracts<T, E>
    where E : VersionedEntityEvent,
          E : Event,
          T : DbReplicatedEntity<E> {

    @Inject
    private lateinit var replicatedEntityManager: ReplicatedEntityManager<T, E>

    override fun onCreatedOrUpdatedEntityBatch(session: WriteSession, dbEntities: Collection<T>, events: Collection<E>) {
        replicatedEntityManager.onPostRelevantBatchUpdateOrCreate(session, dbEntities)
    }

    override fun doCreateOrUpdateEntity(session: WriteSession, dbExistingEntity: T?, event: E): T {
        val dbEntity = dbExistingEntity ?: createEntity(session, event)
        val isNew = dbExistingEntity == null

        // Set sourceVersion before syncing to track the event version
        dbEntity.sourceVersion = event.version
        if (dbEntity is DbMigratingReplicatedEntity<*>) {
            dbEntity.wasReplicated = true
        }

        replicatedEntityManager.handleSync(session, dbEntity, event, isNew)

        return dbEntity
    }
}
