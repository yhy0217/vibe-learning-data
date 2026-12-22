package com.faire.layout.products

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.product_page.MoreFromBrandRecommendationService
import com.faire.layout.product_page.MoreFromBrandRecommendations
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * A fake [com.faire.layout.product_page.MoreFromBrandRecommendationService] that can be used to fake the response that
 * comes from more from brand searcher.
 */
@Singleton
class FakeMoreFromBrandRecommendationService @Inject internal constructor() : MoreFromBrandRecommendationService {
    var productTokens: List<Token<PRODUCT>> = listOf()
    override fun getMoreFromBrandRecommendations(
        retailerToken: Token<TokenType.RETAILER>,
        productToken: Token<PRODUCT>,
        brandToken: Token<TokenType.BRAND>,
        requestId: String,
        expandCandidatePool: Boolean,
    ): MoreFromBrandRecommendations {
        return MoreFromBrandRecommendations(productTokens = productTokens, postSlottingCandidateSetIdByProductToken = mapOf())
    }
}
