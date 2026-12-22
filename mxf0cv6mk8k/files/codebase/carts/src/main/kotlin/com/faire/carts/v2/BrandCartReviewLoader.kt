package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCartV2
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

@TagProductArea(ProductArea.CART_COLLABORATION)
internal interface BrandCartReviewLoader {
    fun loadMostRecentBrandCartReviews(
        brandCartTokens: List<Token<BRAND_CART>>,
    ): Map<Token<BRAND_CART>, BrandCartV2.BrandCartReview>

    @YawnProjection
    data class ReviewForBrandCart(
        val brandCartToken: Token<BRAND_CART>,
        val requestedByFirstName: String,
        val createdAt: DateTime?,
    )
}
