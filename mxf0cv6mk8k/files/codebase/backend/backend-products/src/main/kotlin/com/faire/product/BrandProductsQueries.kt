// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import org.hibernate.sql.JoinType.LEFT_OUTER_JOIN
import org.joda.time.DateTime

internal object BrandProductsQueries {
    fun getLatestPurchasableProducts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        excludeProductTokens: List<Token<PRODUCT>>,
        preorderFilter: PreorderFilter,
        shippingWindow: ShippingWindow?,
        maxResults: Int,
        firstPurchasableAfter: DateTime,
    ): List<DbBackendProduct> {
        return productRecommendationBaseCriteria(
            session = session,
            brandToken = brandToken,
            excludeProductTokens = excludeProductTokens,
            shippingWindow = shippingWindow,
            preorderFilter = preorderFilter,
        )
            .applyFilter { products ->
                addGe(products.firstPurchasableAt, firstPurchasableAfter)
                orderDesc(products.firstPurchasableAt)
            }
            .maxResults(maxResults)
            .list()
    }

    fun findBestSellers(
        session: ReadSession,
        brandToken: Token<BRAND>,
        excludeProductTokens: List<Token<PRODUCT>>,
        preorderFilter: PreorderFilter,
        shippingWindow: ShippingWindow?,
        maxResults: Int,
    ): List<DbBackendProduct> {
        return productRecommendationBaseCriteria(
            session = session,
            brandToken = brandToken,
            excludeProductTokens = excludeProductTokens,
            shippingWindow = shippingWindow,
            preorderFilter = preorderFilter,
        )
            .applyFilter { products ->
                orderAsc(products.newScore)
            }
            .maxResults(maxResults)
            .list()
    }

    private fun productRecommendationBaseCriteria(
        session: ReadSession,
        brandToken: Token<BRAND>,
        excludeProductTokens: List<Token<PRODUCT>>,
        shippingWindow: ShippingWindow?,
        preorderFilter: PreorderFilter,
    ): EntityYawnQueryBuilder<DbBackendProduct, DbBackendProductTableDef<DbBackendProduct>> {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            val customizations = join(products.customizations, LEFT_OUTER_JOIN)
            addEq(products.brandToken, brandToken)
            isPublishedAndForSale(products)
            addNotIn(products.token, excludeProductTokens)
            addEq(products.orderability.perStyleMinOrderQuantity, Quantity.Zero)
            addIsNull(customizations.id)
            if (shippingWindow != null) {
                addEq(products.orderability.expectedShipDate, shippingWindow.start)
                addEq(products.orderability.expectedShipWindowDays, shippingWindow.durationDays)
            }
            if (preorderFilter == PreorderFilter.ONLY) {
                addEq(products.orderability.isPreorderable, true)
            }
            if (preorderFilter == PreorderFilter.EXCEPT) {
                addEq(products.orderability.isPreorderable, false)
            }
        }
    }
}
