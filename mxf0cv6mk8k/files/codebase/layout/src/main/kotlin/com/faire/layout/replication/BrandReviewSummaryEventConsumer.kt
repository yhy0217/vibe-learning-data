package com.faire.layout.replication

import com.faire.brand.reviews.BrandReviewSummaryEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandReviewSummary
import com.faire.layout.persistence.DbBrandReviewSummaryTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandReviewSummaryEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbBrandReviewSummary, BrandReviewSummaryEvent, Token<BRAND>>() {
    override fun toEntityKey(event: BrandReviewSummaryEvent): Token<BRAND> {
        return event.brandToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, DbBrandReviewSummary> {
        return session.createYawnCriteria(DbBrandReviewSummaryTable) { brandReviewSummary ->
            addIn(brandReviewSummary.brandToken, entityKeys)
        }.list().associateBy { it.brandToken }
    }
}
