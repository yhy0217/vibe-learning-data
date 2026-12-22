package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCartV2
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartImprovedCustomizationsEnabledTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    @RunJobs
    fun `brand cart exposes hasImprovedCustomizations`() {
        val brandCart = brandCartAfterAddingProduct()
        assertThat(brandCart.hasImprovedCustomizations).isTrue()
    }

    private fun brandCartAfterAddingProduct(): BrandCartV2 {
        val brand = testSetupHelper.createBrand()

        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption)

        return retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }
    }
}
