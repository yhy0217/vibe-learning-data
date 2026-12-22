package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.getDateTime
import com.faire.common.mapToSet
import com.faire.core.time.Clock
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val IGNORE_CHECKED_OUT_PRODUCT_DAYS = 14
private const val MAX_RECENTLY_CARTED_PRODUCTS = 30

@Singleton
internal class RecentlyViewedProductTokenFetcher @Inject internal constructor(
    private val clock: Clock,
    private val streamingFeatureStore: StreamingFeatureStore,
) {

    fun getProductTokens(
        retailerToken: Token<RETAILER>,
        storedTokens: List<String> = listOf(),
        maxTokens: Int,
    ): List<String> {
        val clickedProductTokens = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.ClickedProducts,
            identifier = retailerToken.id,
        )?.clickedProducts
            ?.map { it.product.productToken }
            ?: listOf()

        val checkedOutProductTokens = getCheckedOutProductTokens(retailerToken)

        return (clickedProductTokens + storedTokens - checkedOutProductTokens)
            .distinct()
            .take(maxTokens)
    }

    fun getRecentlyViewedProducts(
        retailerToken: Token<RETAILER>,
        offlineRetrievedProductTokens: List<String> = listOf(),
        maxTokens: Int,
    ): List<String> {
        val clickedProducts = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.ClickedProducts,
            identifier = retailerToken.id,
        )?.clickedProducts ?: listOf()
        val clickedWithTime = clickedProducts.map { it.product.productToken to it.timestamp?.getDateTime() }

        return mergeRecentlyViewedProducts(
            retailerToken = retailerToken,
            visitedProductsWithTime = clickedWithTime,
            offlineRetrievedProductTokens = offlineRetrievedProductTokens,
            maxTokens = maxTokens,
        )
    }

    fun getRecentlyViewedProductsFromVisits(
        retailerToken: Token<RETAILER>,
        visitedProductsWithTime: List<Pair<String, DateTime?>>,
        offlineRetrievedProductTokens: List<String> = listOf(),
        maxTokens: Int,
    ): List<String> {
        return mergeRecentlyViewedProducts(
            retailerToken = retailerToken,
            visitedProductsWithTime = visitedProductsWithTime,
            offlineRetrievedProductTokens = offlineRetrievedProductTokens,
            maxTokens = maxTokens,
        )
    }

    private fun mergeRecentlyViewedProducts(
        retailerToken: Token<RETAILER>,
        visitedProductsWithTime: List<Pair<String, DateTime?>>,
        offlineRetrievedProductTokens: List<String>,
        maxTokens: Int,
    ): List<String> {
        val allCartedProducts = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts ?: listOf()

        val (checkedOutProducts, cartedOnlyProducts) = allCartedProducts.partition { it.product.isCheckedOut }

        val fourteenDaysAgo = clock.currentDateTime().minusDays(IGNORE_CHECKED_OUT_PRODUCT_DAYS)
        val checkedOutTokens = checkedOutProducts
            .filter { it.timestamp?.getDateTime()?.isAfter(fourteenDaysAgo) ?: false }
            .mapToSet { it.product.productToken }

        // for visits & carted, we need timestamps so we can sort the products by recency
        val cartedOnlyWithTime = cartedOnlyProducts.map { it.product.productToken to it.timestamp?.getDateTime() }

        val orderedVisitedAndCartedProductTokens = (visitedProductsWithTime + cartedOnlyWithTime)
            .asSequence()
            .sortedByDescending { it.second }
            .distinctBy { it.first }
            .map { it.first }
            .toList()

        return (orderedVisitedAndCartedProductTokens + offlineRetrievedProductTokens - checkedOutTokens)
            .distinct()
            .take(maxTokens)
    }

    private fun getCheckedOutProductTokens(retailerToken: Token<RETAILER>): Set<String> {
        val retailerCartedProducts = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts?.take(MAX_RECENTLY_CARTED_PRODUCTS) ?: listOf()

        val timeToCompare = clock.currentDateTime().minusDays(IGNORE_CHECKED_OUT_PRODUCT_DAYS)
        return retailerCartedProducts
            .filter { it.product.isCheckedOut }
            .filter { it.timestamp?.getDateTime()?.isAfter(timeToCompare) ?: false }
            .mapToSet { it.product.productToken }
    }
}
