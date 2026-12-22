package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandShippingPreference
import com.faire.layout.persistence.DbBrandShippingPreferenceTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.BrandShippingPreferenceEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingPreferenceEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbBrandShippingPreference,
    BrandShippingPreferenceEvent,
    Token<BRAND>,
    >() {
    override fun toEntityKey(event: BrandShippingPreferenceEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandShippingPreference> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandShippingPreferenceTable) { row ->
                    addIn(row.brandToken, chunk)
                }.list()
            }
            .associateBy { it.brandToken }
    }
}
