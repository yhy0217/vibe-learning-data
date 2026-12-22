package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import kotlin.random.Random

/**
 * Picks a small, varied sample of egregious prices for an agent to review.
 *
 * Reviewers can only look at a limited number of prices, so the sample favours two things:
 *  - Variety across products. We would rather show one price each from many different products than
 *    several prices from the same product, so problems are spread across the catalog.
 *  - Prices that have a URL. A URL gives the reviewer a source to check against, which makes the
 *    price easier to judge, so products with at least one such price are preferred.
 */
internal object EgregiousPricesForReviewSampler {

    data class PriceCandidate(
        val priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val productToken: Token<PRODUCT>,
    )

    /**
     * Returns up to [limit] price tokens chosen from [candidates].
     *
     * Prices are sampled one per product at a time so that every product is shown once before any
     * product is shown twice, which keeps the sample varied. Products that have a URL (given by
     * [priceTokensWithUrl]) are sampled first, because those are easier to review. Within that
     * ordering the choice is random, so that when [limit] is too small to cover every product
     * the sample is not biased toward any particular product beyond the URL preference.
     */
    fun sample(
        candidates: List<PriceCandidate>,
        limit: Int,
        priceTokensWithUrl: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> = setOf(),
        random: Random = Random.Default,
    ): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        if (limit <= 0 || candidates.isEmpty()) return listOf()

        // Shuffle each product's prices so there is no bias when only a subset of the product's
        // prices are selected for review.
        val queuedPricesByProduct = candidates
            .groupBy { it.productToken }
            .mapValues { (_, prices) -> ArrayDeque(prices.shuffled(random)) }

        // Prioritise products that have at a URL, since those are easier to review for
        // an agent. Shuffle the products to avoid any bias other than the URL prioritization.
        val (urlProductTokens, nonUrlProductTokens) = queuedPricesByProduct.keys.partition { productToken ->
            queuedPricesByProduct.getValue(productToken).any { it.priceToken in priceTokensWithUrl }
        }
        val randomizedProductTokens = urlProductTokens.shuffled(random) + nonUrlProductTokens.shuffled(random)

        val selected = mutableListOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()

        // Sample one price per product from the randomized list of products until the limit
        // is reached. Reshuffle the products when traversing the list of products again.
        val productTokensWithPricesRemaining = randomizedProductTokens.toMutableList()
        while (selected.size < limit && productTokensWithPricesRemaining.isNotEmpty()) {
            val iterator = productTokensWithPricesRemaining.iterator()
            while (iterator.hasNext() && selected.size < limit) {
                val productToken = iterator.next()
                val queue = queuedPricesByProduct.getValue(productToken)
                selected.add(queue.removeFirst().priceToken)
                if (queue.isEmpty()) iterator.remove()
            }
            productTokensWithPricesRemaining.shuffle(random)
        }
        return selected
    }
}
