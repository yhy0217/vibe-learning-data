package com.faire.catalogs.false_oos.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmvTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductPrepackSettingsTable
import com.faire.catalogs.persistence.queries.dormantEligibleProductSubQuery
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions

/** Read-only queries that feed [com.faire.catalogs.false_oos.service.RealFalseOosDetectionDataLoader]. */
internal object CatalogProductOosCandidateQueries {

    /**
     * Defensive safety bound on the candidate fetch. Real brands sit well below this; the cap exists
     * only so a runaway plan can never load an unbounded result set. Functional ordering by GMV
     * happens in [com.faire.catalogs.false_oos.service.RealFalseOosDetectionDataLoader] after GMV hydration.
     */
    const val OOS_CANDIDATE_FETCH_SAFETY_LIMIT: Int = 5_000

    /**
     * Returns OOS options for the brand: `OUT_OF_STOCK` brand availability + `SALES_PAUSED` state +
     * `IMMEDIATE` or zero-PREORDER orderability, filtered to brand-managed lifecycle states.
     * Mirrors the existing `findMostRecentlyOosByBrandToken` shape, including its [excludeDormant] filter. Capped
     * at [OOS_CANDIDATE_FETCH_SAFETY_LIMIT] as a defensive bound only.
     */
    fun findOosCandidates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        excludeDormant: Boolean,
    ): List<OosCandidate> {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { option ->
            val product = join(option.product)
            val inventoryUnits = join(option.productOptionCombinedAvailableUnits)
            addEq(option.brandToken, brandToken)
            addIn(option.states.lifecycleState, Product.LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES)
            addEq(option.states.state, Product.State.SALES_PAUSED)
            addEq(option.brandAvailability, Product.BrandAvailability.OUT_OF_STOCK)
            addOr(
                YawnRestrictions.eq(
                    option.orderability.orderabilityType,
                    ProductOption.OrderabilityType.IMMEDIATE,
                ),
                YawnRestrictions.and(
                    YawnRestrictions.eq(
                        option.orderability.orderabilityType,
                        ProductOption.OrderabilityType.PREORDER,
                    ),
                    YawnRestrictions.le(inventoryUnits._availableUnits, Quantity.Zero),
                ),
            )
            if (excludeDormant) {
                addNotExists(dormantEligibleProductSubQuery(option.productToken))
            }
            project(
                CatalogProductOosCandidateQueries_OosCandidateProjection.create(
                    productToken = product.token,
                    productOptionToken = option.token,
                    productName = product.name,
                    productOptionName = option.name,
                    unitMultiplier = product.orderability.unitMultiplier,
                    minOrderQuantity = product.orderability.minOrderQuantity,
                ),
            )
        }.maxResults(OOS_CANDIDATE_FETCH_SAFETY_LIMIT).list()
    }

    /**
     * Hydrates the materialised 180-day GMV per product option. Rows are absent for options with no
     * recent GMV (only options with non-zero GMV are written to `product_option_gmv`), so the caller
     * should default missing entries to `0.0`.
     */
    fun findLast180DGmvByOption(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, Double> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return session.createYawnProjectedCriteria(DbCatalogProductOptionGmvTable) { gmv ->
            addIn(gmv.productOptionToken, productOptionTokens)
            project(
                CatalogProductOosCandidateQueries_OptionGmvProjection.create(
                    productOptionToken = gmv.productOptionToken,
                    last180DGmv = gmv.last180DGmv,
                ),
            )
        }.list().associate { it.productOptionToken to it.last180DGmv }
    }

    /**
     * Returns the subset of [productTokens] that have any `product_prepack_settings` row, signalling
     * the product sells (at least in part) as a case pack / prepack. Used to exclude these from
     * false-OOS candidates until real case-size handling is added.
     */
    fun findProductTokensWithPrepacks(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        if (productTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbCatalogProductPrepackSettingsTable) { settings ->
            addIn(settings.productToken, productTokens)
            project(settings.productToken)
        }.set()
    }

    @YawnProjection
    internal data class OosCandidate(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productName: String,
        val productOptionName: String,
        val unitMultiplier: Long,
        val minOrderQuantity: Quantity,
    ) {
        /**
         * Minimum purchasable quantity for the option, mirroring
         * `DbCatalogProductOrderabilityData.minimumInStockLevel` (max of `unitMultiplier` and
         * `minOrderQuantity`). Floored at `1L` because both fields default to `0`
         * ([com.faire.catalogs.products.ProductOrderabilityConstants.DEFAULT_UNIT_MULTIPLIER] and
         * `Quantity.Zero`) for most products; without the floor, `available >= caseSize` would be
         * `available >= 0`, which is vacuously true and would flag every option as false-OOS.
         *
         * Used as [com.faire.catalogs.false_oos.service.FalseOosDetectionService.OosProduct.caseSize] so a
         * Shopify quantity below the brand's MOQ / unit-multiplier doesn't spuriously surface the
         * option as false-OOS.
         */
        val minimumInStockLevel: Long
            get() = maxOf(1L, unitMultiplier, minOrderQuantity.quantity)
    }

    @YawnProjection
    internal data class OptionGmv(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val last180DGmv: Double,
    )
}
