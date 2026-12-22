package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmvTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections

object CatalogProductOptionGmvQueries {
    fun findByTokens(
        session: ReadSession,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogProductOptionGmv> {
        if (optionTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbCatalogProductOptionGmvTable) { optionGmv ->
            addIn(optionGmv.productOptionToken, optionTokens)
        }.list()
    }

    fun getGmvByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbCatalogProductOptionGmv? {
        return session.createYawnCriteria(DbCatalogProductOptionGmvTable) { optionGmv ->
            addEq(optionGmv.productOptionToken, productOptionToken)
        }.uniqueResult()
    }

    /**
     * Sums `product_option_gmv.gmv_30d` across the brand-inventory-tracked options of each product token.
     *
     * Used by [com.faire.catalogs.products.endpoint.GetBrandProductsApiHelper] to populate `ProductSignals.recentSalesL30d`. The
     * inner join walks `product_option_gmv` (keyed by `productOptionToken`) → `product_option`
     * (which carries `productToken` and lifecycle state). Only options whose lifecycle is in
     * [BRAND_INVENTORY_LIFECYCLE_STATES] (PUBLISHED, UNPUBLISHED) contribute — same allow-list used by
     * every other inventory-aggregation query in this neighborhood — so DRAFT-demoted zombie GMV rows
     * do not leak into a live product's total.
     *
     * `YawnProjections.sum` only returns `Long`, so the `Double` column is summed through a raw
     * `sqlValue` expression instead.
     *
     * Returns USD dollars (the upstream Snowflake `canonical.product_options.total_value_usd_lookback`
     * is pre-converted to USD). Callers are responsible for currency wrapping.
     *
     * Returns an empty map if [productTokens] is empty (no SQL emitted).
     */
    fun sumGmv30dByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Double> {
        if (productTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            val gmv = join(options.productOptionGmv)
            addIn(options.productToken, productTokens)
            addIn(options.states.lifecycleState, LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES)
            project(
                CatalogProductOptionGmvQueries_ProductGmvSumProjection.create(
                    productToken = YawnProjections.groupBy(options.productToken),
                    gmv30d = sqlValue<Double> { "SUM(${gmv.last30DGmv.sql})" },
                ),
            )
        }.list().associate { it.productToken to it.gmv30d }
    }

    @YawnProjection
    internal data class ProductGmvSum(
        val productToken: Token<PRODUCT>,
        val gmv30d: Double,
    )
}
