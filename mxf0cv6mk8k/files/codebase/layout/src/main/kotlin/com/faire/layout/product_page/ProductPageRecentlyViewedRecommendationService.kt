package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PAGE_SIZE_TO_FETCH = 20

/**
 * Data fetching for the product-page "recently viewed" carousel served by
 * [ProductPageRecentlyViewedSduiProducerRecommender].
 */
@Singleton
internal class ProductPageRecentlyViewedRecommendationService @Inject constructor(
    private val recentlyViewedProductTokenFetcher: RecentlyViewedProductTokenFetcher,
) {
    /**
     * Recently-viewed product tokens for [retailerToken], excluding [currentProductToken], or null
     * when fewer than [MIN_ELEMENTS_PER_CAROUSEL] remain.
     */
    fun resolveProductTokens(
        retailerToken: Token<RETAILER>,
        currentProductToken: String?,
    ): List<String>? {
        val recentlyViewedProducts = recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(
            retailerToken = retailerToken,
            // +1 to fill up to PAGE_SIZE_TO_FETCH after excluding the current product
            maxTokens = PAGE_SIZE_TO_FETCH + 1,
        )
        return recentlyViewedProducts
            .filter { it != currentProductToken }
            .take(PAGE_SIZE_TO_FETCH)
            .takeIf { it.size >= MIN_ELEMENTS_PER_CAROUSEL }
    }

    companion object {
        /** Downstream requires at least 5 tiles. */
        const val MIN_ELEMENTS_PER_CAROUSEL = 5
    }
}
