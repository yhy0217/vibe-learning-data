// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class BackendProductLeadTimeEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductLeadTime,
        ProductLeadTimeEvent,
        Token<PRODUCT>,
        >() {

    override fun toEntityKey(event: ProductLeadTimeEvent): Token<PRODUCT> = event.productToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbBackendProductLeadTime> {
        if (entityKeys.isEmpty()) {
            return mapOf()
        }

        return entityKeys
            .chunked(CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbBackendProductLeadTimeTable) { leadTime ->
                    addIn(leadTime.productToken, chunk)
                }.list()
            }
            .associateBy { it.productToken }
    }
}
