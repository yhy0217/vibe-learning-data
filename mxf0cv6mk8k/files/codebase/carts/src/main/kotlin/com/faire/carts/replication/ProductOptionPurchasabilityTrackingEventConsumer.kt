package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductOptionPurchasabilityTracking
import com.faire.carts.persistence.DbProductOptionPurchasabilityTrackingTable
import com.faire.catalogs.products.ProductOptionPurchasabilityTrackingEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionPurchasabilityTrackingEventConsumer @Inject internal constructor() :
    BatchReplicatedEntityEventConsumer<
        DbProductOptionPurchasabilityTracking,
        ProductOptionPurchasabilityTrackingEvent,
        Token<PRODUCT_OPTION>,
        >() {

    override fun toEntityKey(event: ProductOptionPurchasabilityTrackingEvent): Token<PRODUCT_OPTION> =
        event.productOptionToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbProductOptionPurchasabilityTracking> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductOptionPurchasabilityTrackingTable) { tracking ->
                    addIn(tracking.productOptionToken, chunk)
                }
                    .list()
            }
            .associateBy { it.productOptionToken }
    }
}
