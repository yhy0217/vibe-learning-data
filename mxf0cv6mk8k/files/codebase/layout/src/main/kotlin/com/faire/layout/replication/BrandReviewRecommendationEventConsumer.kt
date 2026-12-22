package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewRecommendationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandReviewRecommendation
import com.faire.layout.persistence.DbBrandReviewRecommendationTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewRecommendationEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandReviewRecommendation, BrandReviewRecommendationEvent, Token<BRAND_ORDER>>() {

    override fun toEntityKey(event: BrandReviewRecommendationEvent): Token<BRAND_ORDER> = event.brandOrderToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_ORDER>>,
    ): Map<Token<BRAND_ORDER>, DbBrandReviewRecommendation> {
        return session.createYawnCriteria(DbBrandReviewRecommendationTable) { rec ->
            addIn(rec.brandOrderToken, entityKeys)
        }.list().associateBy { it.brandOrderToken }
    }
}
