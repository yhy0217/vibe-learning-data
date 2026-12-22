package com.faire.layout.replication

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbLayoutProductVariationMap
import com.faire.layout.persistence.ProductVariationMapQueries
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@Singleton
internal class ProductVariationMapEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbLayoutProductVariationMap, ProductVariationMapEvent, Token<PRODUCT>>() {
    override fun toEntityKey(event: ProductVariationMapEvent): Token<PRODUCT> = event.productToken

    override fun groupBatches(
        events: Map<Token<PRODUCT>, ProductVariationMapEvent>,
    ): Iterable<Map<Token<PRODUCT>, ProductVariationMapEvent>> = groupOneEntityPerTransaction(events)

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbLayoutProductVariationMap> {
        return entityKeys
            .chunked(ProductVariationMapQueries.maxNumberOfElementsPerInClause())
            .flatMap { chunk ->
                ProductVariationMapQueries.findByProductTokens(session, chunk)
            }
            .associateBy { it.productToken }
    }
}
