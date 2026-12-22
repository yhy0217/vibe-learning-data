package com.faire.layout.discover_page

import com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class DiscoverFeaturedBrandRankerTest {
    private val brandA: Token<BRAND> = "b_aaaaaaaaaa".toToken()
    private val brandB: Token<BRAND> = "b_bbbbbbbbbb".toToken()
    private val brandC: Token<BRAND> = "b_cccccccccc".toToken()
    private val brandD: Token<BRAND> = "b_dddddddddd".toToken()

    // Per-test instance counter (JUnit 5 default lifecycle creates a new test class instance
    // per @Test method), so token minting is deterministic and isolated across tests — even
    // under parallel execution.
    private var counter = 0

    @Test
    fun `returns empty for empty inputs`() {
        assertThat(
            DiscoverFeaturedBrandRanker.pickTopBrands(
                productTiles = listOf(),
                brandReviewSummariesByBrand = mapOf(),
                maxBrands = 3,
            ),
        ).isEmpty()
    }

    @Test
    fun `returns empty when no brand has a review summary`() {
        val tiles = listOf(tileFor(brandA), tileFor(brandA), tileFor(brandB), tileFor(brandB))

        assertThat(
            DiscoverFeaturedBrandRanker.pickTopBrands(
                productTiles = tiles,
                brandReviewSummariesByBrand = mapOf(),
                maxBrands = 3,
            ),
        ).isEmpty()
    }

    @Test
    fun `picks the highest-rated eligible brand`() {
        val tiles = listOf(
            tileFor(brandA),
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandB),
            tileFor(brandC),
            tileFor(brandC),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.6f, reviewCount = 100),
                brandB to summary(rating = 4.9f, reviewCount = 50),
                brandC to summary(rating = 4.7f, reviewCount = 80),
            ),
            maxBrands = 1,
        )

        assertThat(winners).containsExactly(brandB)
    }

    @Test
    fun `returns up to maxBrands ordered by rating desc`() {
        val tiles = listOf(
            tileFor(brandA),
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandB),
            tileFor(brandC),
            tileFor(brandC),
            tileFor(brandD),
            tileFor(brandD),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.6f, reviewCount = 100),
                brandB to summary(rating = 4.9f, reviewCount = 50),
                brandC to summary(rating = 4.7f, reviewCount = 80),
                brandD to summary(rating = 4.8f, reviewCount = 60),
            ),
            maxBrands = 3,
        )

        assertThat(winners).containsExactly(brandB, brandD, brandC)
    }

    @Test
    fun `excludes brands below the review count threshold`() {
        val tiles = listOf(
            tileFor(brandA),
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandB),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                // brandA has a perfect rating but only 3 reviews — not statistically meaningful.
                brandA to summary(rating = 5.0f, reviewCount = 3),
                brandB to summary(rating = 4.7f, reviewCount = 50),
            ),
            maxBrands = 3,
        )

        assertThat(winners).containsExactly(brandB)
    }

    @Test
    fun `returns fewer than maxBrands when only some brands have enough reviews`() {
        val tiles = listOf(
            tileFor(brandA),
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandB),
            tileFor(brandC),
            tileFor(brandC),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.7f, reviewCount = 50),
                // brandB and brandC fail the review-count floor (default minReviewCount = 10).
                brandB to summary(rating = 4.9f, reviewCount = 3),
                brandC to summary(rating = 4.8f, reviewCount = 1),
            ),
            maxBrands = 3,
        )

        assertThat(winners).containsExactly(brandA)
    }

    @Test
    fun `breaks ties on equal rating by review count`() {
        val tiles = listOf(
            tileFor(brandA),
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandB),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.8f, reviewCount = 50),
                brandB to summary(rating = 4.8f, reviewCount = 200),
            ),
            maxBrands = 1,
        )

        assertThat(winners).containsExactly(brandB)
    }

    @Test
    fun `breaks ties on equal rating and review count by earliest position`() {
        // brandB's first product appears at index 0; brandA's first at index 1.
        val tiles = listOf(
            tileFor(brandB),
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandA),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.8f, reviewCount = 50),
                brandB to summary(rating = 4.8f, reviewCount = 50),
            ),
            maxBrands = 1,
        )

        assertThat(winners).containsExactly(brandB)
    }

    @Test
    fun `excludes brands below minProductsPerBrand`() {
        val tiles = listOf(
            tileFor(brandA),
            tileFor(brandB),
            tileFor(brandB),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.9f, reviewCount = 1_000),
                brandB to summary(rating = 4.7f, reviewCount = 50),
            ),
            maxBrands = 3,
        )

        assertThat(winners).containsExactly(brandB)
    }

    @Test
    fun `ignores tiles with no brand token`() {
        val tiles = listOf(
            LeanProductTile(product = LeanProduct(token = "p_x", brandToken = null)),
            tileFor(brandA),
            tileFor(brandA),
        )

        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = tiles,
            brandReviewSummariesByBrand = mapOf(
                brandA to summary(rating = 4.7f, reviewCount = 50),
            ),
            maxBrands = 3,
        )

        assertThat(winners).containsExactly(brandA)
    }

    @Test
    fun `returns empty list for maxBrands less than 1 instead of throwing`() {
        // Defensive: this is called from a request-serving path, so a programmer error must
        // drop the section rather than crash the discover-page request.
        val winners = DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = listOf(tileFor(brandA), tileFor(brandA)),
            brandReviewSummariesByBrand = mapOf(brandA to summary(rating = 4.9f, reviewCount = 100)),
            maxBrands = 0,
        )

        assertThat(winners).isEmpty()
    }

    private fun tileFor(brandToken: Token<BRAND>): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = "p_${brandToken.id}_${counter++}",
                brandToken = brandToken.id,
            ),
        )
    }

    private fun summary(rating: Float, reviewCount: Long): BrandReviewSummary {
        return BrandReviewSummary(
            rating = rating,
            reviewCount = reviewCount,
            reviewCountByRating = mapOf(),
            averageRatingByMetricName = mapOf(),
        )
    }
}
