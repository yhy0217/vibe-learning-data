// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product_listing_quality.DbProductListingQualityIssue
import com.faire.product_listing_quality.DbProductListingQualityIssueTable
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.time.DateTime

/** Queries for product listing quality issues */
object ProductListingQualityIssueQueries :
    EntityQueries<DbProductListingQualityIssue>(DbProductListingQualityIssue::class.java) {
    fun findIssuesResolvedSince(session: ReadSession, earliestResolvedAt: DateTime): List<DbProductListingQualityIssue> {
        return session.createYawnCriteria(DbProductListingQualityIssueTable) { issues ->
            addGt(issues.lastResolvedAt, earliestResolvedAt)
            addEq(issues.active, false)
        }.list()
    }

    fun countByTypeForBrand(session: ReadSession, brandToken: Token<BRAND>): Map<ProductListingQualityIssueType, Long> {
        return session.createYawnProjectedCriteria(DbProductListingQualityIssueTable) { issues ->
            val metrics = join(issues.productListingQualityMetrics)
            val products = join(metrics.product)
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            addEq(products.states.state, FOR_SALE)
            addEq(issues.active, true)
            project(
                ProductListingQualityIssueQueries_IssuesCountsByTypeProjection.create(
                    type = YawnProjections.groupBy(issues.productListingQualityIssueType),
                    count = YawnProjections.countDistinct(issues.id),
                ),
            )
        }
            .list()
            .associate { it.type to it.count }
    }

    /**
     * Data class to store grouped issue counts
     */
    @YawnProjection
    data class IssuesCountsByType(
        val type: ProductListingQualityIssueType,
        val count: Long,
    )
}
