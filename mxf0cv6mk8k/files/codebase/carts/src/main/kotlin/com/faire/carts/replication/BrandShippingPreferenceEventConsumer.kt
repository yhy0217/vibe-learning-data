package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandShippingPreference
import com.faire.carts.persistence.DbBrandShippingPreferenceTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.BrandShippingPreferenceEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingPreferenceEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBrandShippingPreference,
        BrandShippingPreferenceEvent,
        Token<BRAND>,
        >() {

    override fun toEntityKey(event: BrandShippingPreferenceEvent): Token<BRAND> = event.brandToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandShippingPreference> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandShippingPreferenceTable) { brandShippingPreference ->
                    addIn(brandShippingPreference.brandToken, chunk)
                }
                    .list()
            }
            .associateBy { it.brandToken }
    }
}
