package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.createProductLeadTime
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartLeadTimeOverrideTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    @RunJobs
    fun `brand cart lead time window is max of brand and product override`() {
        val brand = testSetupHelper.createBrand(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        serviceEventFixture.createProductLeadTime(
            productToken = product.token,
            lowerBoundLeadTimeDays = 5L,
            upperBoundLeadTimeDays = 12L,
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption, 1)

        val brandCart = retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }
        assertThat(brandCart.lowerBoundLeadTimeDays).isEqualTo(5L)
        assertThat(brandCart.upperBoundLeadTimeDays).isEqualTo(12L)
        assertThat(brandCart.hasLeadTimeOverride).isTrue()
    }

    @Test
    @RunJobs
    fun `hasLeadTimeOverride is false when an override only raises the lower bound (ship-date floor unchanged)`() {
        val brand = testSetupHelper.createBrand(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        // Override raises the lower bound but not the upper — the upper-bound-driven floor does not move.
        serviceEventFixture.createProductLeadTime(
            productToken = product.token,
            lowerBoundLeadTimeDays = 5L,
            upperBoundLeadTimeDays = 7L,
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption, 1)

        val brandCart = retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }
        assertThat(brandCart.lowerBoundLeadTimeDays).isEqualTo(5L)
        assertThat(brandCart.upperBoundLeadTimeDays).isEqualTo(7L)
        assertThat(brandCart.hasLeadTimeOverride).isFalse()
    }

    @Test
    @RunJobs
    fun `hasLeadTimeOverride is false when an override shortens the upper bound`() {
        val brand = testSetupHelper.createBrand(lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 10L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        serviceEventFixture.createProductLeadTime(
            productToken = product.token,
            lowerBoundLeadTimeDays = 1L,
            upperBoundLeadTimeDays = 2L,
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption, 1)

        val brandCart = retailerUser.getCart().brandCarts.single { it.brandToken == brand.token.id }
        with(brandCart) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(1L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(2L)
            assertThat(hasLeadTimeOverride).isFalse()
        }
    }
}
