package com.faire.layout.recommendations

import com.faire.brand.cache.BrandsCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutRecommendableBrandsDataLoaderTest {
    private val brandsCache = mockk<BrandsCache>()
    private val wireCache = mockk<WireCache>(relaxed = true)

    private lateinit var dataLoader: LayoutRecommendableBrandsDataLoader

    private val retailerToken: Token<RETAILER> = "r_123".toToken()
    private val activeBrandToken = "b_active".toToken<BRAND>()
    private val inactiveBrandToken = "b_inactive".toToken<BRAND>()
    private val onboardingBrandToken = "b_onboarding".toToken<BRAND>()
    private val brandTokens = listOf(
        activeBrandToken,
        inactiveBrandToken,
        onboardingBrandToken,
    )

    @BeforeEach
    fun setup() {
        dataLoader = LayoutRecommendableBrandsDataLoader(brandsCache, wireCache)
    }

    @Test
    fun `filterActiveBrandsForUserSession returns active brands when confirmed retailer`() {
        val retailer = LayoutRetailer(identityConfirmed = true)
        val activeBrands = setOf(activeBrandToken)

        every { wireCache.getRetailer(retailerToken) } returns retailer
        every {
            brandsCache.filterActiveBrandsForUserSession(
                isAdmin = false,
                isRetailerIdentityConfirmed = true,
                tokens = brandTokens.toSet(),
            )
        } returns activeBrands

        val result = dataLoader.filterActiveBrandsForUserSession(
            isAdmin = false,
            brandTokens = brandTokens.toSet(),
            retailerToken = retailerToken,
        )

        assertThat(result).isEqualTo(activeBrands)
    }

    @Test
    fun `filterAvailableBrandTokens returns filtered brand tokens`() {
        val availableBrands = setOf(activeBrandToken)

        every { brandsCache.filterAvailableBrandTokens(brandTokens.toSet()) } returns availableBrands

        val result = dataLoader.filterAvailableBrandTokens(brandTokens.toSet())

        assertThat(result).isEqualTo(availableBrands)
    }

    @Test
    fun `getLayoutBrandsWithTokens converts brands to layout brands`() {
        val brand1 = LayoutBrand(
            token = activeBrandToken.id,
            name = "Active Brand",
            score = 10,
            active = true,
            firstActiveAt = 1234567890L,
        )
        val brand2 = LayoutBrand(
            token = inactiveBrandToken.id,
            name = "Inactive Brand",
            score = 5,
            active = false,
            firstActiveAt = 1234567891L,
        )

        val brandsMap = mapOf(
            activeBrandToken.id to brand1,
            inactiveBrandToken.id to brand2,
        )

        every {
            wireCache.getEntitiesBatchedString(
                any(),
                DbBrand::class.java,
                LayoutBrand.ADAPTER,
                listOf(activeBrandToken.id, inactiveBrandToken.id),
            )
        } returns brandsMap

        val result = dataLoader.getLayoutBrandsWithTokens(listOf(activeBrandToken, inactiveBrandToken))

        assertThat(result).hasSize(2)

        with(result.getValue(activeBrandToken)) {
            assertThat(token).isEqualTo(brand1.token)
            assertThat(name).isEqualTo(brand1.name)
            assertThat(score).isEqualTo(brand1.score)
            assertThat(active).isEqualTo(brand1.active)
            assertThat(firstActiveAt).isNotNull()
        }

        with(result.getValue(inactiveBrandToken)) {
            assertThat(token).isEqualTo(brand2.token)
            assertThat(name).isEqualTo(brand2.name)
            assertThat(score).isEqualTo(brand2.score)
            assertThat(active).isEqualTo(brand2.active)
            assertThat(firstActiveAt).isNotNull()
        }
    }
}
