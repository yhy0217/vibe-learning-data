package com.faire.carts.retailer_engagement_signals

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementCartReaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var cartReader: RetailerEngagementCartReader

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `getCartContents returns the products and brands in the retailer's cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val productInCart = testSetupHelper.publishProduct(brandToken = brand.token)
        testSetupHelper.publishProduct(brandToken = testSetupHelper.createBrand().token)
        addToCart(retailer, productInCart)

        assertThat(cartReader.getCartContents(retailer.cartToken)).isEqualTo(
            RetailerEngagementCartContents(
                productTokensByBrand = mapOf(brand.token to listOf(productInCart.token)),
            ),
        )
    }

    @Test
    fun `getCartContents orders each brand's products by most recently added to the cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val first = testSetupHelper.publishProduct(brandToken = brand.token)
        val second = testSetupHelper.publishProduct(brandToken = brand.token)
        val third = testSetupHelper.publishProduct(brandToken = brand.token)
        addToCart(retailer, first)
        clock.advance(1, TimeUnit.MINUTES)
        addToCart(retailer, second)
        clock.advance(1, TimeUnit.MINUTES)
        addToCart(retailer, third)

        assertThat(cartReader.getCartContents(retailer.cartToken).productTokensByBrand.getValue(brand.token))
            .containsExactly(third.token, second.token, first.token)
    }

    private fun addToCart(retailer: RetailerUserTester, product: ProductEvent) {
        retailer.addToCart(
            product = product,
            productOption = testSetupHelper.createProductOption(productToken = product.token),
        )
    }
}
