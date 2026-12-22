package com.faire.carts.brand_cart_details

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleBrandCartToken
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class IdentifyProductsForBrandCartDetailsRecomputeJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs
    fun `handler publishes recompute jobs for all brand carts for products`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()
        val productInCartForBrandWithSomeProductsInCart = productBuilderProvider.get().build(brand1)
        val productNotInCartForBrandWithSomeProductsInCart = productBuilderProvider.get().build(brand1)
        val productInCartForBrandWithAllProductsInCart = productBuilderProvider.get().build(brand2)
        val productNotInCartForBrandWithNoProductsInCart = productBuilderProvider.get().build(brand3)
        val allProductTokens = setOf(
            productInCartForBrandWithSomeProductsInCart.token,
            productNotInCartForBrandWithSomeProductsInCart.token,
            productInCartForBrandWithAllProductsInCart.token,
            productNotInCartForBrandWithNoProductsInCart.token,
        )

        val brand1CartToken = retailerUser.addToCart(productInCartForBrandWithSomeProductsInCart).getSingleBrandCartToken()
        val brand2CartToken = retailerUser.addToCart(productInCartForBrandWithAllProductsInCart).getSingleBrandCartToken()

        jobPublisher.clearJobs<SystemRecomputeBrandCartDetailsJob>() // jobs are published when the brand cart is created/updated

        jobPublisher.publish(IdentifyProductsForBrandCartDetailsRecomputeJob(allProductTokens))

        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>().single().brandCartTokens)
            .containsExactlyInAnyOrder(brand1CartToken, brand2CartToken)
    }

    @Test
    @RunJobs
    fun `checked out brand carts are not included`() {
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)
        retailerUser.addToCart(product)
        retailerUser.checkoutCart(listOf(brand.token))

        jobPublisher.clearJobs<SystemRecomputeBrandCartDetailsJob>() // jobs are published when the brand cart is created/updated

        jobPublisher.publish(IdentifyProductsForBrandCartDetailsRecomputeJob(setOf(product.token)))

        assertThat(jobPublisher.publishedJobsCount<SystemRecomputeBrandCartDetailsJob>()).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `empty brand carts are not included`() {
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)
        val cartItemToken = retailerUser.addToCart(product).singleAddedItemToken()
        retailerUser.removeFromCart(cartItemToken)

        jobPublisher.clearJobs<SystemRecomputeBrandCartDetailsJob>() // jobs are published when the brand cart is created/updated

        jobPublisher.publish(IdentifyProductsForBrandCartDetailsRecomputeJob(setOf(product.token)))

        assertThat(jobPublisher.publishedJobsCount<SystemRecomputeBrandCartDetailsJob>()).isEqualTo(0)
    }

    @Test
    @RunJobs
    fun `origin is correct`() {
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)
        retailerUser.addToCart(product)

        jobPublisher.clearJobs<SystemRecomputeBrandCartDetailsJob>() // jobs are published when the brand cart is created/updated

        jobPublisher.publish(IdentifyProductsForBrandCartDetailsRecomputeJob(setOf(product.token)))

        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>().single().origin)
            .isEqualTo(BrandCartDetailsRecomputeOrigin.PRODUCT_LEVEL_CHANGE)
    }
}
