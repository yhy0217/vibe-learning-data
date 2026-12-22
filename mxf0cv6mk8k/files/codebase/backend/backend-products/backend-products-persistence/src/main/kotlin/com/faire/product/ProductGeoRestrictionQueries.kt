// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.isNull

object ProductGeoRestrictionQueries {
    /**
     * Returns active geo-restrictions for given product tokens that match the retailer's location.
     */
    fun getActiveRestrictionsByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        retailerCountry: Country,
        retailerState: StateOrProvince?,
    ): List<ProductGeoRestrictionData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnProjectedCriteria(DbBackendProductGeoRestrictionTable) { restrictions ->
            addIn(restrictions.productToken, productTokens)
            addEq(restrictions.isActive, true)
            addEq(restrictions.country, retailerCountry)

            // Only fetch country-level blocks OR state-level blocks matching retailer's state
            if (retailerState != null) {
                addOr(
                    isNull(restrictions.stateOrProvince),
                    eq(restrictions.stateOrProvince, retailerState),
                )
            } else {
                addIsNull(restrictions.stateOrProvince)
            }

            project(
                ProductGeoRestrictionQueries_ProductGeoRestrictionDataProjection.create(
                    productToken = restrictions.productToken,
                    country = restrictions.country,
                    stateOrProvince = restrictions.stateOrProvince,
                    restrictionScope = restrictions.restrictionScope,
                ),
            )
        }.list()
    }

    /**
     * Returns every active geo-restriction on the given products, irrespective of any retailer's location.
     *
     * [getActiveRestrictionsByProductTokens] answers "is this product blocked for the retailer looking at
     * it", so it filters to one country. This answers "what restrictions does this product carry", which is
     * what a brand-facing caller needs — the External API exposes them on the product response.
     *
     * Inactive rows are excluded. `isActive` is a soft delete: the unique key on
     * `(product_token, country, state_or_province)` means a lifted restriction is deactivated in place
     * rather than deleted, so an unfiltered read would report restrictions the brand has already removed.
     */
    fun findActiveRestrictionsByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): List<ProductGeoRestrictionData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnProjectedCriteria(DbBackendProductGeoRestrictionTable) { restrictions ->
            addIn(restrictions.productToken, productTokens)
            addEq(restrictions.isActive, true)

            project(
                ProductGeoRestrictionQueries_ProductGeoRestrictionDataProjection.create(
                    productToken = restrictions.productToken,
                    country = restrictions.country,
                    stateOrProvince = restrictions.stateOrProvince,
                    restrictionScope = restrictions.restrictionScope,
                ),
            )
        }.list()
    }

    @YawnProjection
    data class ProductGeoRestrictionData(
        val productToken: Token<PRODUCT>,
        val country: Country,
        val stateOrProvince: StateOrProvince?,
        val restrictionScope: ProductGeoRestrictionScope,
    )
}
