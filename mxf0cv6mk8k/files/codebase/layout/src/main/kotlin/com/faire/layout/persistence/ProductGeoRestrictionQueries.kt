package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.isNull

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal object ProductGeoRestrictionQueries {
    fun getActiveRestrictionsByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
        retailerCountry: Country,
        retailerState: StateOrProvince?,
    ): List<ProductGeoRestrictionData> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnProjectedCriteria(DbProductGeoRestrictionTable) { restrictions ->
            addIn(restrictions.productToken, productTokens)
            addEq(restrictions.isActive, true)
            addEq(restrictions.country, retailerCountry)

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

    @YawnProjection
    data class ProductGeoRestrictionData(
        val productToken: Token<PRODUCT>,
        val country: Country,
        val stateOrProvince: StateOrProvince?,
        val restrictionScope: ProductGeoRestrictionScope,
    )
}
