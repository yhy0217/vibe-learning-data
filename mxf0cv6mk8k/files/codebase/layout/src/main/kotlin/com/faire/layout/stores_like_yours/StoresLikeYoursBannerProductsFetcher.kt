@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CAROUSEL_LIMIT = StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS

/**
 * The products of the homepage banner: those of the Hub's product carousels, merged one carousel after the other and
 * without duplicates or products the retailer already ordered, cut to the candidate cap of a single Hub carousel so
 * that eligibility filtering has the same amount of work and headroom. A carousel with no products is skipped, and the
 * banner is hidden when fewer than the Hub's minimum remain.
 */
@Singleton
internal class StoresLikeYoursBannerProductsFetcher @Inject constructor(
    private val matchedProductsFetcher: StoresLikeYoursProductsFetcher,
    private val topReorderedProductsFetcher: DynamoTopReorderedProductsFetcher,
    private val popularNearYouFetcher: DynamoPopularNearYouFetcher,
    private val productSelector: StoresLikeYoursProductSelector,
) {
    fun products(
        retailerToken: Token<RETAILER>,
        retailer: LayoutRetailer?,
    ): StoresLikeYoursModuleResult<List<Token<PRODUCT>>> {
        val carousels = listOf(
            matchedProductsFetcher.products(retailerToken, CAROUSEL_LIMIT).productsOrEmpty { it },
            topReorderedProductsFetcher.topReorderedProducts(retailerToken, CAROUSEL_LIMIT)
                .productsOrEmpty { it.products },
            retailer?.let { popularNearYouFetcher.popularNearYou(it, CAROUSEL_LIMIT) }.productsOrEmpty { it.products },
        )
        val products = productSelector.selectNotOrdered(retailerToken, carousels.interleaved())
            .take(StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS)
        return if (products.size < StoresLikeYoursHubProductCarouselBuilder.MIN_PRODUCTS) {
            StoresLikeYoursModuleResult.Hidden
        } else {
            products.asModuleResult()
        }
    }

    private fun <T> StoresLikeYoursModuleResult<T>?.productsOrEmpty(
        products: (T) -> List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val available = this as? StoresLikeYoursModuleResult.Available ?: return listOf()
        return products(available.data)
    }

    private fun <T> List<List<T>>.interleaved(): List<T> {
        val longest = maxOfOrNull { it.size } ?: 0
        return (0 until longest).flatMap { index -> mapNotNull { it.getOrNull(index) } }
    }
}
