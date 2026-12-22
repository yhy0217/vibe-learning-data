package com.faire.catalogs.events

import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePosition
import com.faire.catalogs.persistence.arrangement.queries.ProductRelativePositionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.products.ProductRelativePositionEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CUSTOM_ARRANGEMENT)
internal class ProductRelativePositionEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogProductRelativePosition,
        ProductRelativePositionEvent,
        Token<PRODUCT>,
        >() {
    override fun toEntityKey(event: ProductRelativePositionEvent): Token<PRODUCT> = event.productToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbCatalogProductRelativePosition> {
        return ProductRelativePositionQueries.findByProductTokens(session, entityKeys).associateBy { it.productToken }
    }
}
