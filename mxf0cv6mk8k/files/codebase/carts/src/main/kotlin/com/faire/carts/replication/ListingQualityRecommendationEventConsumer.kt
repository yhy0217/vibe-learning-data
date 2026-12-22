package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbProductListingQualityRecommendation
import com.faire.carts.persistence.ListingQualityRecommendationQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ListingQualityRecommendationEventConsumer @Inject constructor() : BatchReplicatedEntityEventConsumer<
    DbProductListingQualityRecommendation,
    ProductListingQualityRecommendationEvent,
    Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    >() {

    override fun toEntityKey(
        event: ProductListingQualityRecommendationEvent,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>>,
    ): Map<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>, DbProductListingQualityRecommendation> {
        return entityKeys.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                ListingQualityRecommendationQueries.getAllByEntityKeys(session, chunk)
            }
            .associateBy { it.token }
    }
}
