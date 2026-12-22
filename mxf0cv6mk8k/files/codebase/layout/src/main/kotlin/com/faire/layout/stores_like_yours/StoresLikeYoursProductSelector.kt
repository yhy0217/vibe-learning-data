@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.badges.LayoutPreviouslyOrderedProductsFetcher
import com.faire.layout_compiler.RecommenderFailureIsolator
import com.faire.layout_compiler.RecommenderStep
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_RESERVED_PRODUCTS = StoresLikeYoursHubProductCarouselBuilder.MAX_PRODUCTS * 2

/**
 * Narrows the candidate products of Stores Like Yours modules before they are rendered: products the retailer already
 * ordered are removed, and a product that several modules offer stays only in the first of them, so that the modules
 * of a page never repeat one another. A module keeps only the products it reserves, which is twice what it can show so
 * that it still fills up once ineligible products are filtered out, and reserves nothing when too few remain to show.
 * Keeping only what it reserves is what stops a later module from showing a product that an earlier one falls back to
 * after filtering, at the price that a module is hidden when more than three quarters of its reserved products turn out
 * ineligible, even though further candidates could have filled it. When the ordered products cannot be read, the
 * modules are deduplicated without that filter, so that one failed read does not take them all away.
 */
@Singleton
internal class StoresLikeYoursProductSelector @Inject constructor(
    private val previouslyOrderedProductsFetcher: LayoutPreviouslyOrderedProductsFetcher,
) {
    /** Returns the remaining products of each entry of [candidatesInPriorityOrder], which is read in its order. */
    fun <K> select(
        retailerToken: Token<RETAILER>,
        candidatesInPriorityOrder: Map<K, List<Token<PRODUCT>>>,
    ): Map<K, List<Token<PRODUCT>>> {
        val previouslyOrdered = previouslyOrdered(retailerToken, candidatesInPriorityOrder.values.flatten())
        val reserved = mutableSetOf<Token<PRODUCT>>()
        return candidatesInPriorityOrder.mapValues { (_, candidates) ->
            val remaining = candidates.filter { it !in previouslyOrdered && it !in reserved }.distinct()
            if (remaining.size < StoresLikeYoursHubProductCarouselBuilder.MIN_PRODUCTS) {
                return@mapValues remaining
            }
            val kept = remaining.take(MAX_RESERVED_PRODUCTS)
            reserved.addAll(kept)
            kept
        }
    }

    /** Removes the products the retailer already ordered, and the repeated ones, from a single list. */
    fun selectNotOrdered(retailerToken: Token<RETAILER>, products: List<Token<PRODUCT>>): List<Token<PRODUCT>> {
        val previouslyOrdered = previouslyOrdered(retailerToken, products)
        return products.filter { it !in previouslyOrdered }.distinct()
    }

    private fun previouslyOrdered(
        retailerToken: Token<RETAILER>,
        products: List<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return RecommenderFailureIsolator.runOrNull(
            recommenderClassName = javaClass.name,
            step = RecommenderStep.PRODUCE,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        ) {
            previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(
                retailerToken = retailerToken,
                productTokens = products.toSet(),
            )
        }.orEmpty()
    }
}
