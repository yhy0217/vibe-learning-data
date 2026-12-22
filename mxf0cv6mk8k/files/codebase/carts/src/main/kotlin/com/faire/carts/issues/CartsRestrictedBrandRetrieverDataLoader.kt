package com.faire.carts.issues

import com.faire.carts.BrandsForPlatformRestrictions
import com.faire.carts.RestrictedBrandRetriever
import com.faire.carts.RetailerForPlatformRestrictions
import com.faire.carts.persistence.BrandRelationshipQueries
import com.faire.carts.persistence.DbRetailer
import com.faire.carts.persistence.brandConfigForbidsSocialMediaOnlyRetailers
import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.persistence.getByToken
import com.faire.proto.data.BrandRelationship
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A data loader class for the [RestrictedBrandRetriever].
 */
@Singleton
internal class CartsRestrictedBrandRetrieverDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val cartBrandLoader: CartBrandLoader,
) : RestrictedBrandRetriever.DataLoader {
    override fun loadRetailerForPlatformRestrictions(retailerToken: Token<RETAILER>): RetailerForPlatformRestrictions {
        return transactor.callReplicaReadOnly { session ->
            val dbRetailer = session.getByToken<DbRetailer, RETAILER>(retailerToken)!!

            RetailerForPlatformRestrictions(
                token = dbRetailer.token,
                isOnlineOnly = dbRetailer.onlineOnly,
                isSocialSeller = dbRetailer.socialSeller,
                isReseller = dbRetailer.isReseller != false,
            )
        }
    }

    override fun loadBrandsForPlatformRestrictions(
        brandTokens: Collection<Token<BRAND>>,
    ): List<BrandsForPlatformRestrictions> {
        val brands = cartBrandLoader.loadCartBrands(brandTokens, allowStale = false)
        return brands.map { (_, brand) ->
            BrandsForPlatformRestrictions(
                token = brand.token,
                forbidsOnlineOnlyRetailers = brand.forbidsOnlineOnlyRetailers,
                brandConfigForbidsSocialMediaOnlyRetailers = brand.brandConfigForbidsSocialMediaOnlyRetailers(),
                forbidsBusinessUseBuyers = brand.forbidsBusinessUseBuyers,
            )
        }
    }

    override fun getFirstConfirmedRelationshipReason(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
    ): BrandRelationship.Reason? {
        return transactor.callReplicaReadOnly { session ->
            BrandRelationshipQueries.getFirstConfirmedRelationshipReason(
                session = session,
                brandToken = brandToken,
                retailerToken = retailerToken,
                reasons = listOf(
                    BrandRelationship.Reason.PRE_EXISTING,
                    BrandRelationship.Reason.TRADE_SHOW,
                    BrandRelationship.Reason.INVOICE,
                    BrandRelationship.Reason.ELEVATE,
                    BrandRelationship.Reason.BRAND_ATTESTED_EXISTING_CUSTOMER,
                ),
            )
        }
    }
}
