// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.fulfillment

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BackendProductOptionFulfillmentStrategyEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductOptionFulfillmentStrategy,
        ProductOptionFulfillmentStrategyEvent,
        Token<PRODUCT_OPTION>,
        >() {
    override fun toEntityKey(event: ProductOptionFulfillmentStrategyEvent): Token<PRODUCT_OPTION> = event.productOptionToken

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbBackendProductOptionFulfillmentStrategy> {
        return entityKeys
            .chunked(size = 100)
            .flatMap { chunk ->
                BackendProductOptionFulfillmentStrategyQueries.findByProductOptionTokens(session, chunk)
            }
            .associateBy { it.productOptionToken }
    }
}
