package com.faire.core.event

import com.faire.persistence.ServiceMigrationConfiguration
import com.faire.persistence.WriteSession

/**
 * A Custom Event Replication consumer that is built to coordinate with Generic Event Replication.
 *
 * It respects the performCerReplication flag on each event, which tells it whether to perform replication.
 *
 * Side effects processing, if any, is to be defined in [performSideEffects].
 * This processing is to be performed for all events, regardless of whether they were replicated
 * by Custom Event Replication.
 *
 * Side effects can assume that the row has been updated to at least the version of the event
 * (it is possible that some new updates have landed since then).
 * They cannot assume that they will be performed in the same transaction as the original row update.
 *
 * After the Generic Event Replication migration is complete:
 *  switch to extending [BatchReplicatedEntityEventConsumer] and move [performSideEffects] into
 *  [onCreatedOrUpdatedEntityBatch].
 * At that point it will be possible to do optimizations that assume that side effects are performed
 * in the same transaction as the original row update.
 */
abstract class GerCerBatchReplicatedEntityEventConsumer<T, E, K> :
    BatchReplicatedEntityEventConsumer<T, E, K>()
    where E : GerCerVersionedEntityEvent,
          E : Event,
          T : DbReplicatedEntity<E> {

    protected abstract val migrationConfiguration: ServiceMigrationConfiguration<*>

    protected fun shouldPerformCerReplication(event: E): Boolean =
        event.performCerReplication ?: migrationConfiguration.cerGerFallsbackToReplicate()

    final override fun consumeCollapsed(events: List<E>) {
        if (events.isEmpty()) return

        val cerReplicationEvents = events.filter(::shouldPerformCerReplication)
        if (cerReplicationEvents.isNotEmpty()) {
            super.consumeCollapsed(cerReplicationEvents)
        }

        transactor.callPrimary { session ->
            performSideEffects(session, events)
        }
    }

    // Side effects that should be performed for all events, regardless of which mechanism was used to replicate the data.
    abstract fun performSideEffects(
        session: WriteSession,
        events: Collection<E>,
    )

    // This version of consumer will only call these for events that performCerReplication is true.
    // The behavior might get confusing during the rollout.
    // Let's forbid these overrides for now, unless we find a use case - in which case we'll need to think
    // through how these need to be handled during the switchover.
    final override fun warmup(events: List<E>) = Unit
    final override fun beforeUpdate(winners: List<E>) = Unit
    final override fun afterCommit(winners: List<E>) = Unit
    final override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<T>,
        events: Collection<E>,
    ) = Unit
}
