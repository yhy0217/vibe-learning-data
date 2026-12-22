package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.RetailerExclusivityZoneEvent
import com.faire.layout.persistence.DbRetailerExclusivityZone
import com.faire.layout.persistence.DbRetailerExclusivityZoneTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class RetailerExclusivityZoneEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbRetailerExclusivityZone,
    RetailerExclusivityZoneEvent,
    Token<RETAILER>,
    >() {
    override fun toEntityKey(event: RetailerExclusivityZoneEvent): Token<RETAILER> {
        return event.retailerToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<RETAILER>>,
    ): Map<Token<RETAILER>, DbRetailerExclusivityZone> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerExclusivityZoneTable) { row ->
                    addIn(row.retailerToken, chunk)
                }.list()
            }
            .associateBy { it.retailerToken }
    }
}
