package com.faire.catalogs.persistence.product_listing_quality.events

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityRecommendation
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val GET_ENTITIES_CHUNK_SIZE = 100

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class CatalogsProductListingQualityRecommendationEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCatalogProductListingQualityRecommendation,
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
    ): Map<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>, DbCatalogProductListingQualityRecommendation> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk ->
                ProductListingQualityRecommendationQueries.findAllExistingByToken(
                    session,
                    chunk,
                )
            }
            .associateBy { it.token }
    }
}
