package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER

interface MoreFromBrandRecommendationService {

    companion object {
        const val RECOMMENDED_PRODUCT_MAX_RESULTS = 12
        const val RECOMMENDED_PRODUCT_MIN_RESULTS = 11
        const val PRODUCT_PAGE_MORE_FROM_BRAND_MAX_RESULTS = 10
        const val PRODUCT_PAGE_MORE_FROM_BRAND_REDESIGN_MAX_RESULTS = 12
        const val RETRIEVAL_EXTRA_RESULTS_BUFFER = 5
        const val MINI_SHOP_CAROUSEL_MIN_PRODUCTS = 5
        const val MINI_SHOP_CAROUSEL_MAX_PRODUCTS = 30
        const val PDP_PRODUCT_EXCLUSION_CAPACITY = 1
        const val MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE = "more_from_brand"
    }

    fun getMoreFromBrandRecommendations(
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        requestId: String,
        expandCandidatePool: Boolean = false,
    ): MoreFromBrandRecommendations
}

data class MoreFromBrandRecommendations(
    val productTokens: List<Token<PRODUCT>>,
    val postSlottingCandidateSetIdByProductToken: Map<String, String>,
)
