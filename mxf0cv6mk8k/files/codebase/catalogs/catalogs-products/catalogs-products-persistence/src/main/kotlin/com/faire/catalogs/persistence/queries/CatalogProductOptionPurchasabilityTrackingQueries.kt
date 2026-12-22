package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTrackingTable
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions
import org.joda.time.DateTime

object CatalogProductOptionPurchasabilityTrackingQueries {

    fun findByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbCatalogProductOptionPurchasabilityTracking? {
        return session.createYawnCriteria(DbCatalogProductOptionPurchasabilityTrackingTable) { tracking ->
            addEq(tracking.productOptionToken, productOptionToken)
        }.uniqueResult()
    }

    /**
     * Returns the count of recently OOS product options of published products for a brand. When [excludeDormant] is
     * set, options whose product is dormant-eligible are left out; [findMostRecentlyOosByBrandToken] must be called
     * with the same value so the count and the highlighted option agree.
     */
    fun countRecentlyOosByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        since: DateTime,
        excludeDormant: Boolean,
    ): Long {
        return session.createYawnCriteria(DbCatalogProductOptionPurchasabilityTrackingTable) { tracking ->
            val dbProductOptions = join(tracking.productOption)
            val dbProducts = join(dbProductOptions.product)
            val inventoryUnits = join(dbProductOptions.productOptionCombinedAvailableUnits)
            addEq(dbProductOptions.brandToken, brandToken)
            addEq(dbProducts.states.lifecycleState, LifecycleState.PUBLISHED)
            addIn(dbProductOptions.states.lifecycleState, LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES)
            addEq(dbProductOptions.states.state, Product.State.SALES_PAUSED)
            addEq(dbProductOptions.brandAvailability, Product.BrandAvailability.OUT_OF_STOCK)
            addOr(
                YawnRestrictions.eq(dbProductOptions.orderability.orderabilityType, ProductOption.OrderabilityType.IMMEDIATE),
                YawnRestrictions.and(
                    YawnRestrictions.eq(dbProductOptions.orderability.orderabilityType, ProductOption.OrderabilityType.PREORDER),
                    YawnRestrictions.le(inventoryUnits._availableUnits, Quantity.Zero),
                ),
            )
            addGe(tracking.lastBecameUnpurchasableAt, since)
            if (excludeDormant) {
                addNotExists(dormantEligibleProductSubQuery(dbProductOptions.productToken))
            }
        }.rowCount()
    }

    /**
     * Returns the most recently OOS product option for a brand, or null if none exist. [excludeDormant] as in
     * [countRecentlyOosByBrandToken].
     */
    fun findMostRecentlyOosByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
        since: DateTime,
        excludeDormant: Boolean,
    ): RecentlyOosProductOption? {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionPurchasabilityTrackingTable) { tracking ->
            val dbProductOptions = join(tracking.productOption)
            val dbProducts = join(dbProductOptions.product)
            val inventoryUnits = join(dbProductOptions.productOptionCombinedAvailableUnits)
            addEq(dbProductOptions.brandToken, brandToken)
            addEq(dbProducts.states.lifecycleState, LifecycleState.PUBLISHED)
            addIn(dbProductOptions.states.lifecycleState, LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES)
            addEq(dbProductOptions.states.state, Product.State.SALES_PAUSED)
            addEq(dbProductOptions.brandAvailability, Product.BrandAvailability.OUT_OF_STOCK)
            addOr(
                YawnRestrictions.eq(dbProductOptions.orderability.orderabilityType, ProductOption.OrderabilityType.IMMEDIATE),
                YawnRestrictions.and(
                    YawnRestrictions.eq(dbProductOptions.orderability.orderabilityType, ProductOption.OrderabilityType.PREORDER),
                    YawnRestrictions.le(inventoryUnits._availableUnits, Quantity.Zero),
                ),
            )
            addGe(tracking.lastBecameUnpurchasableAt, since)
            if (excludeDormant) {
                addNotExists(dormantEligibleProductSubQuery(dbProductOptions.productToken))
            }
            orderDesc(tracking.lastBecameUnpurchasableAt)

            project(
                CatalogProductOptionPurchasabilityTrackingQueries_RecentlyOosProductOptionProjection.create(
                    productToken = dbProducts.token,
                    productName = dbProducts.name,
                    productOptionName = dbProductOptions.name,
                    productOptionToken = dbProductOptions.token,
                    lastBecameUnpurchasableAt = tracking.lastBecameUnpurchasableAt,
                ),
            )
        }.first()
    }

    @YawnProjection
    data class RecentlyOosProductOption(
        val productToken: Token<PRODUCT>,
        val productOptionName: String,
        val productName: String,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val lastBecameUnpurchasableAt: DateTime?,
    )
}
