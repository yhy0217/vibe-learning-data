package com.faire.carts.producers

import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.v2.BrandCartReviewLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandCartReviewsProducer @Inject internal constructor(
    private val brandCartReviewLoader: BrandCartReviewLoader,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsData,
    ): Map<Token<BRAND_CART>, BrandCartV2.BrandCartReview> {
        val brandCartTokens = paginatedBrandCartsData.brandCarts
            .mapNotNull { it.brandCart?.token?.toToken<BRAND_CART>() }
        if (brandCartTokens.isEmpty()) return mapOf()

        return brandCartReviewLoader.loadMostRecentBrandCartReviews(brandCartTokens)
    }
}
