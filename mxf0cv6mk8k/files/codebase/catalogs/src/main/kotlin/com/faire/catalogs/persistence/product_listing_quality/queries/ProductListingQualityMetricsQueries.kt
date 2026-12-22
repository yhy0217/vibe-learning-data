package com.faire.catalogs.persistence.product_listing_quality.queries

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityMetrics
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogProductListingQualityMetricsTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductListingQualityMetricsQueries {
    /**
     * Returns the listing-quality metrics for [productToken], or null if none have been computed for it.
     */
    fun getOrNullByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbCatalogProductListingQualityMetrics? {
        return findAllByProductTokens(session, listOf(productToken))[productToken]
    }

    /**
     * Returns the listing-quality metrics for each of [productTokens], keyed by product token.
     *
     * A product with no metrics row is absent from the returned map. At most one metrics row is expected
     * per product; a product with more than one raises rather than silently keeping an arbitrary row.
     */
    fun findAllByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, DbCatalogProductListingQualityMetrics> {
        if (productTokens.isEmpty()) return mapOf()

        return session.createYawnCriteria(DbCatalogProductListingQualityMetricsTable) { table ->
            addIn(table.productToken, productTokens)
        }
            .list()
            .groupBy { it.productToken }
            .mapValues { (_, rows) -> rows.single() }
    }
}
