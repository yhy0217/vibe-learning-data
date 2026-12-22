package com.faire.carts

import com.faire.carts.persistence.DbElevateSignupDiscountTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandRelationship.Reason.ELEVATE
import com.faire.proto.data.FaireDirectDiscount
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsFaireDirectBenefitsFetcherDataLoader @Inject constructor(
    private val faireDirectRelationshipDataLoader: FaireDirectRelationshipFetcher.DataLoader,
    private val transactor: Transactor,
) : FaireDirectBenefitsFetcher.DataLoader {
    override fun getElevateSignupDiscounts(
        brandTokens: Set<Token<BRAND>>,
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND>, FaireDirectDiscount> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbElevateSignupDiscountTable) { discounts ->
                addEq(discounts.retailerToken, retailerToken)
                addIn(discounts.brandToken, brandTokens)
            }
                .list()
                .associate { it.brandToken to it.toFaireDirectDiscount() }
        }
    }

    override fun isFaireDirectRetailer(retailerToken: Token<RETAILER>): Boolean {
        return faireDirectRelationshipDataLoader.doesRetailerHaveFaireDirectBrandRelationship(
            retailerToken = retailerToken,
            reasons = listOf(ELEVATE),
        )
    }

    override fun filterBrandsWithFaireDirectRelationship(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return faireDirectRelationshipDataLoader.fetchConfirmedBrandRelationshipsForRetailerAndBrands(
            retailerToken = retailerToken,
            brandTokens = brandTokens,
        )
    }

    override fun getElevateSignupDiscountBrands(retailerToken: Token<RETAILER>): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbElevateSignupDiscountTable) { discounts ->
                addEq(discounts.retailerToken, retailerToken)
                project(discounts.brandToken)
            }
                .set()
        }
    }
}
