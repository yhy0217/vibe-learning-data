package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.Image

interface BuyItAgainRecommenderService {
    fun hasProductTokensForBrandWithOrderHistory(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean

    fun getPreviouslyOrderedSummary(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): PreviouslyOrderedSummary

    data class PreviouslyOrderedSummary(
        val productCount: Long,
        val mostRecentlyPurchasedImage: Image?,
    )
}
