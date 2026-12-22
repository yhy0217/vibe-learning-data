package com.faire.brand_page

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
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageShowroomBrandCheckerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var checker: LayoutBrandPageShowroomBrandChecker

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `returns true for an active brand with an elevated mid price point audience and an active product`() {
        val brand = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThat(checker.isShowroomBrand(brand.token)).isTrue()
    }

    @Test
    fun `returns false when the brand has no brand audience row`() {
        val brand = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThat(checker.isShowroomBrand(brand.token)).isFalse()
    }

    @Test
    fun `returns false when the brand audience is not elevated mid price point plus`() {
        val brand = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isElevatedMidPricePointPlus = false)
        testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThat(checker.isShowroomBrand(brand.token)).isFalse()
    }

    @Test
    fun `returns false when the brand is not active`() {
        val brand = testSetupHelper.createBrand(active = false, initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThat(checker.isShowroomBrand(brand.token)).isFalse()
    }

    @Test
    fun `returns false when the brand has no products`() {
        val brand = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isElevatedMidPricePointPlus = true)

        assertThat(checker.isShowroomBrand(brand.token)).isFalse()
    }

    @Test
    fun `returns false when the brand's only product is sales paused`() {
        val brand = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.createProductForBrand(brandToken = brand.token, state = Product.State.SALES_PAUSED)

        assertThat(checker.isShowroomBrand(brand.token)).isFalse()
    }

    @Test
    fun `returns false when the brand's only product is not published`() {
        val brand = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        testSetupHelper.setBrandAudience(brand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
        )

        assertThat(checker.isShowroomBrand(brand.token)).isFalse()
    }

    @Test
    fun `a batch load answers each brand by its own products`() {
        val withActiveProducts = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        val withPausedProduct = testSetupHelper.createBrand(active = true, initialProductCount = 0)
        listOf(withActiveProducts, withPausedProduct).forEach {
            testSetupHelper.setBrandAudience(it.token, isElevatedMidPricePointPlus = true)
        }
        repeat(2) { testSetupHelper.createProductForBrand(brandToken = withActiveProducts.token) }
        testSetupHelper.createProductForBrand(brandToken = withPausedProduct.token, state = Product.State.SALES_PAUSED)

        assertThat(checker.loadShowroomBrandCache(setOf(withActiveProducts.token, withPausedProduct.token)))
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(withActiveProducts.token to true, withPausedProduct.token to false),
            )
    }
}
