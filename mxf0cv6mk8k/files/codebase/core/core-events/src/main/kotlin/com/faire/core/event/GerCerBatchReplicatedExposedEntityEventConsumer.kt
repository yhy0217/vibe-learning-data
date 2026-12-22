package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.ReadSession

/**
 * GER migration consumer for token-keyed [DbExposedEntity] replicas.
 * See comments in [GerCerBatchReplicatedEntityEventConsumer] for more details.
 */
abstract class GerCerBatchReplicatedExposedEntityEventConsumer<T, E, TT : TokenType> :
    GerCerBatchReplicatedEntityEventConsumer<T, E, Token<TT>>()
    where E : GerCerVersionedEntityEvent,
          E : ExposedEntityEvent<TT>,
          T : DbReplicatedEntity<E>,
          T : DbExposedEntity<TT> {

    final override fun toEntityKey(event: E): Token<TT> =
        ExposedReplicatedEntityBatchLookup.toEntityKey(event)

    final override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<TT>>,
    ): Map<Token<TT>, T> =
        ExposedReplicatedEntityBatchLookup.getEntities(
            session = session,
            entityKeys = entityKeys,
            entityType = entityType,
            isCompatibleWithPessimisticWriteLock = ::isCompatibleWithPessimisticWriteLock,
        )

    protected open fun isCompatibleWithPessimisticWriteLock(session: ReadSession): Boolean = true
}
