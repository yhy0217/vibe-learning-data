package com.faire.layout.discover_page

import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LeanProductTile

private val logger = Logger.getLogger(ProductArea.SEO)

// Eligibility: the brand must own at least this many products in the candidate set so the
// resulting carousel is fillable.
private const val MIN_PRODUCTS_PER_BRAND = 2

// Confidence threshold: filter out brands with very few reviews where the average is
// statistically meaningless. Tuned for "we have a real signal" rather than "rating is high";
// the rating itself decides ordering.
private const val MIN_REVIEW_COUNT = 10L

/**
 * Picks up to N brands to feature on the discover page from a ranked list of search results,
 * using brand review rating as the primary signal.
 *
 * Inputs are already-converted [LeanProductTile]s so this stays pure: no I/O, no Guice.
 *
 * Selection:
 *  - Eligibility: a brand must own at least [MIN_PRODUCTS_PER_BRAND] products in the candidate
 *    set and have at least [MIN_REVIEW_COUNT] reviews.
 *  - Score: [BrandReviewSummary.rating] (higher is better). Always picks the highest-rated
 *    eligible brand — no absolute rating floor, so we can iterate on the quality bar later
 *    via experiments rather than turning the section off entirely.
 *  - Tie-breakers: more reviews wins, then earliest product position in the search results.
 *
 * Brands with no [BrandReviewSummary] are ineligible — we will not feature a brand we can't
 * vouch for.
 */
internal object DiscoverFeaturedBrandRanker {
    /**
     * Picks up to [maxBrands] brands ordered by descending review rating.
     *
     * Returns an empty list when no brand clears the quality / fillability thresholds, and a
     * partial list when fewer than [maxBrands] brands qualify (i.e. we'd rather show 1 great
     * brand than 3 mediocre ones).
     */
    fun pickTopBrands(
        productTiles: List<LeanProductTile>,
        brandReviewSummariesByBrand: Map<Token<BRAND>, BrandReviewSummary>,
        maxBrands: Int,
    ): List<Token<BRAND>> {
        // Defensive early-return rather than require(); this is called from a request-serving
        // path (DiscoverPageTopReviewedBrandRecommender.updateOrRemoveElement), so a programmer
        // error here should drop the section, not crash the discover-page request.
        if (maxBrands < 1) {
            logger.warn("DiscoverFeaturedBrandRanker.pickTopBrands called with maxBrands=$maxBrands; returning empty list")
            return listOf()
        }
        if (productTiles.isEmpty()) return listOf()

        val tilesByBrand: Map<Token<BRAND>, List<IndexedTile>> = productTiles
            .mapIndexedNotNull { index, tile ->
                val brandToken = tile.product?.brandToken?.toToken<BRAND>()
                if (brandToken == null) null else IndexedTile(index = index, brandToken = brandToken)
            }
            .groupBy { it.brandToken }

        val eligibleBrands = tilesByBrand
            .asSequence()
            .filter { (_, indexedTiles) -> indexedTiles.size >= MIN_PRODUCTS_PER_BRAND }
            .mapNotNull { (brandToken, indexedTiles) ->
                val summary = brandReviewSummariesByBrand[brandToken] ?: return@mapNotNull null
                if (summary.reviewCount < MIN_REVIEW_COUNT) return@mapNotNull null
                EligibleBrand(
                    brandToken = brandToken,
                    rating = summary.rating,
                    reviewCount = summary.reviewCount,
                    earliestIndex = indexedTiles.minOf { it.index },
                )
            }
            .toList()

        if (eligibleBrands.isEmpty()) return listOf()

        return eligibleBrands
            .asSequence()
            .sortedWith(
                compareByDescending<EligibleBrand> { it.rating }
                    .thenByDescending { it.reviewCount }
                    .thenBy { it.earliestIndex },
            )
            .take(maxBrands)
            .map { it.brandToken }
            .toList()
    }

    private data class IndexedTile(
        val index: Int,
        val brandToken: Token<BRAND>,
    )

    private data class EligibleBrand(
        val brandToken: Token<BRAND>,
        val rating: Float,
        val reviewCount: Long,
        val earliestIndex: Int,
    )
}
