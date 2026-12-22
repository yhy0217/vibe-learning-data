package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_REVIEW
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandReview
import com.faire.layout.persistence.DbBrandReviewTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandReview, BrandReviewEvent, Token<BRAND_REVIEW>>() {
    override fun toEntityKey(event: BrandReviewEvent): Token<BRAND_REVIEW> {
        return event.token
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND_REVIEW>>,
    ): Map<Token<BRAND_REVIEW>, DbBrandReview> {
        return session.createYawnCriteria(DbBrandReviewTable) { review ->
            addIn(review.token, entityKeys)
        }.list().associateBy { it.token }
    }
}
