package com.faire.product.restrictions

import com.faire.address.Country
import com.faire.carts.persistence.ProductGeoRestrictionQueries
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductRestrictionsRetailer
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsProductGeoRestrictionRulesDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val cartRetailerLoader: CartRetailerLoader,
) : ProductGeoRestrictionRules.DataLoader {
    override fun getRetailer(retailerToken: Token<RETAILER>): ProductRestrictionsRetailer {
        return cartRetailerLoader.loadCartRetailer(retailerToken).toProductRestrictionsRetailer()
    }

    override fun getProductGeoRestrictions(
        productTokens: Set<Token<PRODUCT>>,
        country: Country,
        stateOrProvince: StateOrProvince?,
    ): List<ProductGeoRestrictionRules.ProductGeoRestrictionData> {
        val restrictions = transactor.callReplicaReadOnly { session ->
            ProductGeoRestrictionQueries.getActiveRestrictionsForRegionByProductTokens(
                session = session,
                productTokens = productTokens,
                country = country,
                stateOrProvince = stateOrProvince,
            )
        }

        return restrictions.map { restriction ->
            ProductGeoRestrictionRules.ProductGeoRestrictionData(
                productToken = restriction.productToken,
                country = restriction.country,
                stateOrProvince = restriction.stateOrProvince,
                restrictionScope = restriction.restrictionScope,
            )
        }
    }
}
