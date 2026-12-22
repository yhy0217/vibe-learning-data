package com.faire.product_detail_page.producers

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.BrandRestrictedForRetailer
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandRestrictedForRetailerProducer @Inject constructor(
    private val brandRestrictionRules: BrandRestrictionRules,
    private val brandRestrictionRulesDataLoader: BrandRestrictionRules.DataLoader,
) : Producer {
    @Produces
    @BrandRestrictedForRetailer
    fun produces(
        brandTokens: List<Token<BRAND>>,
        retailerToken: Token<RETAILER>?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Map<Token<BRAND>, Boolean> {
        if (shouldSkipExclusivityComputation || retailerToken == null) {
            return brandTokens.associateWith { false }
        }

        val brandRestrictionsRetailer = brandRestrictionRulesDataLoader.getRetailer(retailerToken)
        val restrictedBrands = brandRestrictionRules.getRetailerRestrictionsWithRetailer(
            brandRestrictionsRetailer = brandRestrictionsRetailer,
            brandTokens = brandTokens.toSet(),
        ).filter { it.value.isNotEmpty() }.keys

        return brandTokens.associateWith { it in restrictedBrands }
    }
}
