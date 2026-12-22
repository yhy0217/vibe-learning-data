package com.faire.carts.restrictions

import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.BrandRelationshipQueries
import com.faire.carts.persistence.brandConfigForbidsSocialMediaOnlyRetailers
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandRelationship.Reason.BRAND_ATTESTED_EXISTING_CUSTOMER
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.proto.data.BrandRelationship.Reason.INVOICE
import com.faire.proto.data.BrandRelationship.Reason.PRE_EXISTING
import com.faire.proto.data.BrandRelationship.Reason.TRADE_SHOW
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PlatformRestrictionDataLoader @Inject constructor(
    private val transactor: Transactor,
) : PlatformRestrictionChecker.DataLoader {

    override fun loadBrandsToCheck(
        retailerToken: Token<RETAILER>,
        brandTokens: List<Token<BRAND>>,
    ): List<BrandRestrictionsBrand> {
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.findByTokens(session, brandTokens)
                .associateBy { it.token }
                .values
                .asSequence()
                .filter { it.active }
                .filter { dbBrand ->
                    !BrandRelationshipQueries.hasConfirmedRelationships(
                        session,
                        retailerToken = retailerToken,
                        brandToken = dbBrand.token,
                        reasons = listOf(PRE_EXISTING, TRADE_SHOW, INVOICE, ELEVATE, BRAND_ATTESTED_EXISTING_CUSTOMER),
                    )
                }
                .map { dbBrand ->
                    BrandRestrictionsBrand(
                        token = dbBrand.token,
                        forbidsOnlineOnlyRetailers = dbBrand.forbidsOnlineOnlyRetailers,
                        forbidsSocialMediaOnlyRetailers = dbBrand.brandConfigForbidsSocialMediaOnlyRetailers(),
                        forbidsBusinessUseBuyers = dbBrand.forbidsBusinessUseBuyers,
                        restrictedGeoConstraints = listOf(),
                        forbiddenStates = listOf(),
                        nonLocalizedName = dbBrand.name,
                    )
                }
                .toList()
        }
    }
}
