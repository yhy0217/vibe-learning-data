package com.faire.core.event

/**
 * Provides some common contracts for replicated entity event implementations.
 */
interface ReplicatedEntityEventConsumerContracts<T, E> : EventConsumer<E>
    where E : VersionedEntityEvent,
          E : Event,
          T : DbReplicatedEntity<E>
