package com.faire.product.fulfillment

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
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
internal class BackendProductOptionFulfillmentPreferencesEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbBackendProductOptionFulfillmentPreferences,
        ProductOptionFulfillmentPreferencesEvent,
        Token<PRODUCT_OPTION>,
        >() {
    override fun toEntityKey(event: ProductOptionFulfillmentPreferencesEvent): Token<PRODUCT_OPTION> =
        event.productOptionToken

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbBackendProductOptionFulfillmentPreferences> {
        return entityKeys
            .chunked(size = 100)
            .flatMap { chunk ->
                BackendProductOptionFulfillmentPreferencesQueries.findByProductOptionTokens(session, chunk)
            }
            .associateBy { it.productOptionToken }
    }
}
