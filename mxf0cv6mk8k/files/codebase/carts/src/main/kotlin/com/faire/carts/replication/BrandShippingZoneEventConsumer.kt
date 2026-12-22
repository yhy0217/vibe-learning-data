package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.DbBrandShippingZone
import com.faire.carts.persistence.DbBrandShippingZoneTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.BrandShippingZoneEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingZoneEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBrandShippingZone,
        BrandShippingZoneEvent,
        Token<BRAND_SHIPPING_ZONE>,
        >() {
    override fun toEntityKey(event: BrandShippingZoneEvent): Token<BRAND_SHIPPING_ZONE> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_SHIPPING_ZONE>>,
    ): Map<Token<BRAND_SHIPPING_ZONE>, DbBrandShippingZone> {
        return entityKeys
            .chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBrandShippingZoneTable) { shippingZones ->
                    addIn(shippingZones.token, chunk)
                }
                    .list()
            }
            .associateBy { it.token }
    }
}
