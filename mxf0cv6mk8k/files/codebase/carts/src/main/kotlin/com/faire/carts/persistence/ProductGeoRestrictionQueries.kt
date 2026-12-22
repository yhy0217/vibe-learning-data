package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions

internal object ProductGeoRestrictionQueries {
    /**
     * Returns active geo-restrictions for product tokens that match the retailer country and state/province.
     */
    fun getActiveRestrictionsForRegionByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        country: Country,
        stateOrProvince: StateOrProvince?,
    ): List<ProductGeoRestrictionData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnProjectedCriteria(DbProductGeoRestrictionTable) { restrictions ->
            addIn(restrictions.productToken, productTokens)
            addEq(restrictions.isActive, true)
            addEq(restrictions.country, country)
            // Include restrictions that are either country-level (stateOrProvince is null)
            // or match the specific state/province
            if (stateOrProvince != null) {
                addOr(
                    YawnRestrictions.isNull(restrictions.stateOrProvince),
                    YawnRestrictions.eq(restrictions.stateOrProvince, stateOrProvince),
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

    @YawnProjection
    internal data class ProductGeoRestrictionData(
        val productToken: Token<PRODUCT>,
        val country: Country,
        val stateOrProvince: StateOrProvince?,
        val restrictionScope: ProductGeoRestrictionScope,
    )
}
