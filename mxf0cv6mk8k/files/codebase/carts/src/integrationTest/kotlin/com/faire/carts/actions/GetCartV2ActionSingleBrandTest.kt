package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartV2ActionSingleBrandTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()

        brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        // Add items to cart
        retailerUser.addToCart(product, productOption, 10)
    }

    @Test
    fun `return savedForLater correctly when state is SAVED_FOR_LATER`() {
        retailerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).brandCarts.single().savedForLater).isTrue()
    }

    @Test
    fun `savedForLater is false when brand cart state is ACTIVE`() {
        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).brandCarts.single().savedForLater).isFalse()
    }
}
