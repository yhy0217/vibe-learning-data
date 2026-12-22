package com.faire.layout.recommendations

import com.faire.brand.ActiveLayoutBrandsCache
import com.faire.brand.cache.BrandsCache
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.recommenders.LayoutLightFMInternalRecommender
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutLightFMInternalRecommenderTest {
    private val brandRestrictions = mockk<BrandRestrictions>()
    private val wireCache = mockk<WireCache>(relaxed = true)
    private val activeLayoutBrandsCache = mockk<ActiveLayoutBrandsCache>()
    private val brandsCache = mockk<BrandsCache>()
    private val recommender = LayoutLightFMInternalRecommender(
        brandRestrictions = brandRestrictions,
        wireCache = wireCache,
        activeLayoutBrandsCache = activeLayoutBrandsCache,
        brandsCache = brandsCache,
    )

    @Test
    fun `filters only candidate tokens and keeps their ranked order and duplicates`() {
        val first = Token.generate<BRAND>()
        val second = Token.generate<BRAND>()
        val unavailable = Token.generate<BRAND>()
        val uncached = Token.generate<BRAND>()
        val outsideCandidates = Token.generate<BRAND>()
        val candidates = listOf(second, unavailable, first, uncached, second)
        every {
            activeLayoutBrandsCache.getLayoutBrands(candidates.toSet(), useBestEffort = true)
        } returns mapOf(
            first to LayoutBrand(token = first.id, name = first.id),
            second to LayoutBrand(token = second.id, name = second.id),
            unavailable to LayoutBrand(token = unavailable.id, name = unavailable.id),
        )
        every { brandsCache.filterAvailableBrandTokens(setOf(first, second, unavailable)) } returns
            setOf(first, second, uncached, outsideCandidates)
        every {
            brandRestrictions.isBrandForbidden(any(), any<BrandRestrictions.BrandRestrictionsRetailer>())
        } returns false

        assertThat(recommender.filterBrandTokens(candidates, Token.generate<RETAILER>()))
            .containsExactly(second, first, second)
    }

    @Test
    fun `continues to exclude restricted available brands`() {
        val restricted = Token.generate<BRAND>()
        val candidates = listOf(restricted)
        every {
            activeLayoutBrandsCache.getLayoutBrands(candidates.toSet(), useBestEffort = true)
        } returns mapOf(restricted to LayoutBrand(token = restricted.id, name = restricted.id))
        every { brandsCache.filterAvailableBrandTokens(candidates.toSet()) } returns candidates.toSet()
        every {
            brandRestrictions.isBrandForbidden(any(), any<BrandRestrictions.BrandRestrictionsRetailer>())
        } returns true

        assertThat(recommender.filterBrandTokens(candidates, Token.generate<RETAILER>())).isEmpty()
    }

    @Test
    fun `empty candidates return without cache lookups`() {
        assertThat(recommender.filterBrandTokens(listOf(), Token.generate<RETAILER>())).isEmpty()
    }

    @Test
    fun `no cached layout brands return without an availability lookup`() {
        val candidates = listOf(Token.generate<BRAND>())
        every {
            activeLayoutBrandsCache.getLayoutBrands(candidates.toSet(), useBestEffort = true)
        } returns mapOf()

        assertThat(recommender.filterBrandTokens(candidates, Token.generate<RETAILER>())).isEmpty()
    }
}
