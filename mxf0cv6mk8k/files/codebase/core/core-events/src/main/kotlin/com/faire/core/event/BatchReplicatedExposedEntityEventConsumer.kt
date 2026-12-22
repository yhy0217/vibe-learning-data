package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Batch version of [ExposedReplicatedEntityEventConsumer] that improves performance on full-table replications.
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
open class BatchReplicatedExposedEntityEventConsumer<T, E, TT : TokenType> @Inject constructor() :
    BatchReplicatedEntityEventConsumer<T, E, Token<TT>>(),
    ReplicatedEntityEventConsumerContracts<T, E>
    where E : VersionedEntityEvent,
          E : ExposedEntityEvent<TT>,
          T : DbReplicatedEntity<E>,
          T : DbExposedEntity<TT> {
    override fun toEntityKey(event: E): Token<TT> =
        ExposedReplicatedEntityBatchLookup.toEntityKey(event)

    override fun getEntities(session: ReadSession, entityKeys: Collection<Token<TT>>): Map<Token<TT>, T> =
        ExposedReplicatedEntityBatchLookup.getEntities(
            session = session,
            entityKeys = entityKeys,
            entityType = entityType,
            isCompatibleWithPessimisticWriteLock = ::isCompatibleWithPessimisticWriteLock,
        )

    open fun isCompatibleWithPessimisticWriteLock(session: ReadSession): Boolean = true
}
