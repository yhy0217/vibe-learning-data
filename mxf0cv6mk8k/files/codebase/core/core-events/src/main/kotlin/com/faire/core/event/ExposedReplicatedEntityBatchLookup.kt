package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.applyIf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.ReadSession
import com.google.inject.TypeLiteral
import org.hibernate.LockMode

private const val IN_CLAUSE_CHUNK_SIZE = 250

internal object ExposedReplicatedEntityBatchLookup {
    fun <E, TT : TokenType> toEntityKey(event: E): Token<TT>
        where E : ExposedEntityEvent<TT> = event.token

    fun <T, TT : TokenType> getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<TT>>,
        entityType: TypeLiteral<T>,
        isCompatibleWithPessimisticWriteLock: (ReadSession) -> Boolean,
    ): Map<Token<TT>, T>
        where T : DbExposedEntity<TT> {
        val isCompatible = isCompatibleWithPessimisticWriteLock(session)
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createCriteria(entityType.rawType as Class<DbEntity>)
                    .applyIf(isCompatible) {
                        setLockMode(LockMode.PESSIMISTIC_WRITE)
                    }
                    .addIn("token", chunk)
                    .list() as List<T>
            }
            .associateBy { it.token }
    }
}
