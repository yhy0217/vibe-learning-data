package com.faire.brand

import com.faire.brand.cache.BrandsCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_CORE)
internal class LayoutBrandsCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var brandsCache: BrandsCache

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `filterAvailableBrandTokens returns only active candidates with an available product`() {
        val availableBrand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.createProductForBrand(brandToken = availableBrand.token)

        val inactiveBrand = testSetupHelper.createBrand(active = false)
        val preorderableOnlyBrand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.createProductForBrand(brandToken = preorderableOnlyBrand.token, preorderable = true)

        val notForSaleBrand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.createProductForBrand(brandToken = notForSaleBrand.token, state = Product.State.NOT_FOR_SALE)

        val unpublishedBrand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.createProductForBrand(
            brandToken = unpublishedBrand.token,
            lifecycleState = Product.LifecycleState.DRAFT,
        )

        val noProductsBrand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.createBrand()

        val candidates = setOf(
            availableBrand.token,
            inactiveBrand.token,
            preorderableOnlyBrand.token,
            notForSaleBrand.token,
            unpublishedBrand.token,
            noProductsBrand.token,
            Token.generate<BRAND>(),
        )

        assertThat(brandsCache.filterAvailableBrandTokens(candidates)).containsExactly(availableBrand.token)
    }

    @Test
    fun `filterAvailableBrandTokens deduplicates candidates with multiple available products`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThat(brandsCache.filterAvailableBrandTokens(listOf(brand.token, brand.token)))
            .containsExactly(brand.token)
    }

    @Test
    fun `filterAvailableBrandTokens returns empty when only other brands are available`() {
        testSetupHelper.createBrand()
        val candidate = testSetupHelper.createBrand(initialProductCount = 0)

        assertThat(brandsCache.filterAvailableBrandTokens(setOf(candidate.token))).isEmpty()
    }

    @Test
    fun `filterAvailableBrandTokens returns empty for no candidates`() {
        testSetupHelper.createBrand()

        assertThat(brandsCache.filterAvailableBrandTokens(setOf())).isEmpty()
    }
}
