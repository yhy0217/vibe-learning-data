package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.layout.persistence.DbElevateSignupDiscountTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireDirectDiscount
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFaireDirectBenefitsFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
) : FaireDirectBenefitsFetcher.DataLoader {

    override fun getElevateSignupDiscounts(
        brandTokens: Set<Token<BRAND>>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND>, FaireDirectDiscount> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbElevateSignupDiscountTable) { row ->
                addEq(row.cid.retailerToken, retailerToken)
                addIn(row.cid.brandToken, brandTokens)
            }.list()
        }.associate { row ->
            row.cid.brandToken to FaireDirectDiscount(
                brandToken = row.cid.brandToken.id,
                retailerToken = row.cid.retailerToken.id,
                freeShippingUntilDate = row.freeShippingUntil?.millis,
                creditExpiresAtDate = row.expiresAt?.millis,
                creditClaimedAtDate = row.claimedAt?.millis,
            )
        }
    }

    override fun isFaireDirectRetailer(retailerToken: Token<RETAILER>): Boolean {
        return false
    }

    override fun filterBrandsWithFaireDirectRelationship(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return setOf()
    }

    override fun getElevateSignupDiscountBrands(retailerToken: Token<RETAILER>): Set<Token<BRAND>> {
        return setOf()
    }
}
