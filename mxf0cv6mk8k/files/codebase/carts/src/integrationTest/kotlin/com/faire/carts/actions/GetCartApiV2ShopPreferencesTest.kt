package com.faire.carts.actions

import com.faire.badges.FakeBadgeModule
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2ShopPreferencesTest {
    @MiskTestModule
    val module = ReusableModules.combine(TestCartsAppModule(), FakeBadgeModule)

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `shouldShowVerticalImagery is populated from brand preferences`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()

        // Set up shop preferences for brand1 with shouldShowVerticalImagery = true
        testSetupHelper.updateShopPreferences(
            brandToken = brand1.token,
            hidePreorderableProducts = false,
            shouldShowVerticalImagery = true,
        )
        // brand2 will not have preferences, should default to false

        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUserTester.addToCart(product1, productOption1, 1L)
        retailerUserTester.addToCart(product2, productOption2, 1L)

        val cartToken = retailerUserTester.cartToken
        with(retailerUserTester.getCart(cartToken)) {
            assertThat(brandCarts).hasSize(2)

            val brand1Cart = brandCarts.first { it.brandToken == brand1.token.id }
            val brand2Cart = brandCarts.first { it.brandToken == brand2.token.id }

            assertThat(brand1Cart.shouldShowVerticalImagery).isTrue()
            assertThat(brand2Cart.shouldShowVerticalImagery).isFalse()
        }
    }
}
