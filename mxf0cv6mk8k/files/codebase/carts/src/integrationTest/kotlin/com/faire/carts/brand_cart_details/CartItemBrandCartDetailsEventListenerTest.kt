package com.faire.carts.brand_cart_details

import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleBrandCartToken
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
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
internal class CartItemBrandCartDetailsEventListenerTest {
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

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setUnitMultiplier(2)
            .build(brand)
    }

    @Test
    @RunJobs
    fun `cart item insert publishes retailer job when retailer logged in`() {
        retailerUser.addToCart(product)

        assertThat(jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `cart item quantity update publishes retailer job`() {
        val cartItem = retailerUser.addToCart(product).getSingleCartItem()
        jobPublisher.clearJobs<RetailerRecomputeBrandCartDetailsJob>()

        retailerUser.updateCart(cartItem.copy(quantity = 20L))

        assertThat(jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>()).hasSize(1)
    }

    @Test
    @RunJobs
    fun `cart item unrelated property update does not publish job`() {
        val cartItemToken = retailerUser.addToCart(product).getSingleCartItem().token!!.toToken<CART_ITEM>()
        jobPublisher.clearJobs<RetailerRecomputeBrandCartDetailsJob>()

        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)
            dbCartItem.addedToCartAt = clock.currentDateTime().plusDays(1)
            session.update(dbCartItem)
        }

        assertThat(jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `retailer job includes correct brand cart token`() {
        val brandCartToken = retailerUser.addToCart(product).getSingleBrandCartToken()

        val job = jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>().single()
        assertThat(job.brandCartTokens).containsExactly(brandCartToken)
    }

    @Test
    @RunJobs
    fun `system job when no retailer session`() {
        val cartItemToken = retailerUser.addToCart(product).getSingleCartItem().token!!.toToken<CART_ITEM>()
        jobPublisher.clearJobs<RetailerRecomputeBrandCartDetailsJob>()

        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)
            dbCartItem.updateQuantity(20L)
            session.update(dbCartItem)
        }

        val job = jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>().single()
        assertThat(job.origin).isEqualTo(BrandCartDetailsRecomputeOrigin.SYSTEM_CART_UPDATE)
    }

    @Test
    @RunJobs
    fun `savedForLater update does not publish job`() {
        retailerUser.addToCart(product)
        jobPublisher.clearJobs<RetailerRecomputeBrandCartDetailsJob>()

        retailerUser.updateBrandCartSavedForLater(brand.token)

        assertThat(jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `checkout does not publish job`() {
        retailerUser.addToCart(product)
        jobPublisher.clearJobs<RetailerRecomputeBrandCartDetailsJob>()

        retailerUser.checkoutCart(listOf(brand.token))

        assertThat(jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `jobs are not published when publishing is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203, false)

        retailerUser.addToCart(product)

        assertThat(jobPublisher.takePublishedJobs<RetailerRecomputeBrandCartDetailsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<SystemRecomputeBrandCartDetailsJob>()).isEmpty()
    }
}
