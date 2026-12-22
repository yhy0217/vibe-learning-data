package com.faire.layout.recommendations

import com.faire.brand.cache.BrandsCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.RecommendableBrandsFilter
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
class LayoutRecommendableBrandsDataLoader @Inject internal constructor(
    private val brandsCache: BrandsCache,
    private val wireCache: WireCache,
) : RecommendableBrandsFilter.DataLoader {
    override fun filterActiveBrandsForUserSession(
        isAdmin: Boolean,
        brandTokens: Set<Token<BRAND>>,
        retailerToken: Token<RETAILER>?,
    ): Set<Token<BRAND>> {
        val retailer = retailerToken?.let { wireCache.getRetailer(it) }
        return brandsCache.filterActiveBrandsForUserSession(
            isAdmin = isAdmin,
            isRetailerIdentityConfirmed = retailer?.identityConfirmed,
            tokens = brandTokens,
        )
    }

    override fun filterAvailableBrandTokens(tokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return brandsCache.filterAvailableBrandTokens(tokens)
    }

    override fun getLayoutBrandsWithTokens(
        brandTokens: Iterable<Token<BRAND>>,
    ): Map<Token<BRAND>, LayoutBrand> {
        return wireCache.getBrandsByTokens(brandTokens.toList())
    }
}
