// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.restrictions

import com.faire.address.AddressUtils
import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.cache.getRetailer
import com.faire.persistence.Transactor
import com.faire.product.ProductGeoRestrictionQueries
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductRestrictionsRetailer
import com.faire.proto.data.Retailer.BusinessCategory.ONLINE_ONLY
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BackendProductGeoRestrictionRulesDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val wireCache: WireCache,
) : ProductGeoRestrictionRules.DataLoader {
    override fun getRetailer(retailerToken: Token<RETAILER>): ProductRestrictionsRetailer {
        val retailer = wireCache.getRetailer(retailerToken)
        val bestAddress = AddressUtils.bestLocation(retailer)
        return ProductRestrictionsRetailer(
            token = retailer.token?.toToken(),
            bestAddressState = LegacyStateOrProvince.from(bestAddress?.state),
            bestAddressCountry = Country.from(bestAddress?.country),
            country = Country.from(retailer.country),
            onlineOnly = retailer.businessCategory == ONLINE_ONLY,
            socialSeller = retailer.socialSeller == true,
            lastOrderAt = retailer.lastOrderAt?.toDateTime(),
        )
    }

    override fun getProductGeoRestrictions(
        productTokens: Set<Token<PRODUCT>>,
        country: Country,
        stateOrProvince: StateOrProvince?,
    ): List<ProductGeoRestrictionRules.ProductGeoRestrictionData> {
        val restrictions = transactor.callReplicaReadOnly { session ->
            ProductGeoRestrictionQueries.getActiveRestrictionsByProductTokens(
                session = session,
                productTokens = productTokens,
                retailerCountry = country,
                retailerState = stateOrProvince,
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
