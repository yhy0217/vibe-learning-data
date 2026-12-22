package com.faire.catalogs.persistence.pricing_parity.price_violation.queries

import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingReviewProduct
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingReviewProductTable
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_REVIEW_PRODUCT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@TagProductArea(ProductArea.PRICING_PARITY)
object CatalogPricingReviewProductQueries :
    EntityWithTokenQueries<DbCatalogPricingReviewProduct, PRICING_REVIEW_PRODUCT>(
        DbCatalogPricingReviewProduct::class.java,
    ) {

    fun findByPricingViolationAuditToken(
        session: ReadSession,
        pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>,
        maxResults: Int,
    ): List<DbCatalogPricingReviewProduct> {
        return session.createYawnCriteria(DbCatalogPricingReviewProductTable) { reviewProducts ->
            addEq(reviewProducts.pricingViolationAuditToken, pricingViolationAuditToken)
            orderDesc(reviewProducts.token)
        }.maxResults(maxResults).list()
    }
}
