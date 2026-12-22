package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions.isNull
import com.faire.yawn.query.YawnRestrictions.notIn
import com.faire.yawn.query.YawnRestrictions.or
import org.joda.time.DateTime

internal object RetailerProductVisitQueries : EntityQueries<DbRetailerProductVisit>(DbRetailerProductVisit::class.java) {
    @YawnProjection
    data class ProductVisitedAt(
        val productToken: Token<PRODUCT>,
        val visitedAt: DateTime,
    )

    fun recentlyViewedProductTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        lookBackStartAt: DateTime,
        excludedProductTokens: Set<Token<PRODUCT>> = setOf(),
        excludedTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>> = setOf(),
        maxResults: Long,
    ): List<ProductVisitedAt> {
        return session.createYawnProjectedCriteria(DbRetailerProductVisitTable) { visit ->
            // Filter by retailer
            addEq(visit.retailerToken, retailerToken)

            // Filter by date
            addGe(visit.lastPerformedAt, lookBackStartAt)

            // Join to product and filter by lifecycle state and state
            val products = join(visit.product)
            addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
            addEq(products.state, Product.State.FOR_SALE)

            // Filter by brand active
            val brands = join(products.brand)
            addEq(brands.active, true)

            // Exclude specific products if provided
            if (excludedProductTokens.isNotEmpty()) {
                addNotIn(visit.productToken, excludedProductTokens)
            }

            // Exclude products with specific taxonomy types if provided
            if (excludedTaxonomyTypeTokens.isNotEmpty()) {
                addOr(
                    or(
                        notIn(products.taxonomyTypeToken, excludedTaxonomyTypeTokens),
                        isNull(products.taxonomyTypeToken),
                    ),
                )
            }

            // Order by most recent first
            orderDesc(visit.lastPerformedAt)

            // Project to ProductVisitedAt
            project(
                RetailerProductVisitQueries_ProductVisitedAtProjection.create(
                    productToken = visit.productToken,
                    visitedAt = visit.lastPerformedAt,
                ),
            )
        }.maxResults(maxResults.toInt()).list()
    }
}
