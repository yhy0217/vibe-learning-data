package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PROTECTED_ZIP_CODE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ProtectedZipCodeEvent
import com.faire.layout.persistence.DbProtectedZipCode
import com.faire.layout.persistence.DbProtectedZipCodeTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class ProtectedZipCodeEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbProtectedZipCode,
    ProtectedZipCodeEvent,
    Token<PROTECTED_ZIP_CODE>,
    >() {
    override fun toEntityKey(event: ProtectedZipCodeEvent): Token<PROTECTED_ZIP_CODE> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PROTECTED_ZIP_CODE>>,
    ): Map<Token<PROTECTED_ZIP_CODE>, DbProtectedZipCode> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProtectedZipCodeTable) { row ->
                    addIn(row.token, chunk)
                }.list()
            }
            .associateBy { it.token }
    }

    override fun shouldConsume(event: ProtectedZipCodeEvent): Boolean {
        // we only care about protected zip codes that are not associated with a retailer
        return event.retailerToken == null
    }
}
