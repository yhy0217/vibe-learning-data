package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbLayoutProductListingQualityRecommendation
import com.faire.layout.persistence.ListingQualityRecommendationQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 100

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ListingQualityRecommendationEventConsumer @Inject constructor(
    private val productImageVersionBumper: ProductImageVersionBumper,
) :
    BatchReplicatedEntityEventConsumer<
        DbLayoutProductListingQualityRecommendation,
        ProductListingQualityRecommendationEvent,
        Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
        >() {

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbLayoutProductListingQualityRecommendation?,
        event: ProductListingQualityRecommendationEvent,
    ): DbLayoutProductListingQualityRecommendation? {
        val dbProductToBump = productImageVersionBumper.findProductWithPendingImageChange(
            session = session,
            productToken = event.productToken,
            image = event.heroImageRecommendation?.replacedImage,
        )

        val dbRecommendation = super.createOrUpdateExistingIfRelevant(session, dbExistingEntity, event)
        if (dbRecommendation != null && dbProductToBump != null) {
            productImageVersionBumper.bumpVersion(session, dbProductToBump)
        }

        return dbRecommendation
    }

    override fun toEntityKey(
        event: ProductListingQualityRecommendationEvent,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>>,
    ): Map<Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>, DbLayoutProductListingQualityRecommendation> {
        return entityKeys.chunked(IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk -> ListingQualityRecommendationQueries.getAllByEntityKeys(session, chunk) }
            .associateBy { it.token }
    }
}
