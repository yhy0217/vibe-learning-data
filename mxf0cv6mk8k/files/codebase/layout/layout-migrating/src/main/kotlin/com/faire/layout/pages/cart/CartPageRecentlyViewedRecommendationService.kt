package com.faire.layout.pages.cart

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.OnClickEventNames.CART_PAGE_RECENTLY_VISITED_PRODUCTS
import com.faire.layout.pages.cart.CartRecommendationConstants.MIN_ELEMENTS_PER_CAROUSEL
import com.faire.layout.pages.cart.CartRecommendationConstants.PAGE_SIZE_TO_FETCH
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.product.ProductRecommendationHelper
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetches recently-viewed products for the cart-page carousel used by
 * [CartPageRecentlyViewedSduiRecommender].
 */
@Singleton
class CartPageRecentlyViewedRecommendationService @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val productRecommendationHelper: ProductRecommendationHelper,
) {
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val productTokens: List<String>,
    )

    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        isMultiUserRetailer: Boolean,
        sourceName: String,
    ): Carousel? {
        val recentlyViewed = productRecommendationHelper.getRecentlyViewedProductsAndBrands(
            retailerToken = retailerToken,
            excludedProduct = null,
            numResults = PAGE_SIZE_TO_FETCH,
            sourceName = sourceName,
        )

        if (recentlyViewed.products.size < MIN_ELEMENTS_PER_CAROUSEL) return null

        val mainTextKey = if (isMultiUserRetailer) {
            "layout.recently_viewed.multi_users_retailer_title"
        } else {
            "layout.recently_viewed.title"
        }

        return Carousel(
            mainText = layoutElementTranslator.get(mainTextKey),
            onClickEventName = CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            productTokens = recentlyViewed.products.mapNotNull { it.token },
        )
    }
}
