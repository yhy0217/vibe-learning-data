package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.ForceRefreshCartJob
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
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
internal class AutoResolutionTicketCreationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandCartResolutionTicketManager: BrandCartResolutionTicketManager

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    @RunJobs
    fun `can create auto resolution tickets when cart item issues are created`() {
        val product = productBuilderProvider.get().build(brand)
        val brandCartToken = retailer.addToCart(product).singleBrandCartToken
        testSetupHelper.updateProduct(product.token) { event -> event.copy(lifecycleState = UNPUBLISHED) }

        // re-fetch the cart to auto resolve the issue
        retailer.getCart()
        assertThat(jobPublisher.publishedJobsCount<CreateAutoResolutionTicketsJob>()).isEqualTo(1)
        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNotNull()
    }

    @Test
    fun `will batch auto resolution ticket creation jobs`() {
        val product1 = productBuilderProvider.get().build(brand)

        val brand2 = testSetupHelper.createBrand()
        val product2 = productBuilderProvider.get().build(brand2)

        retailer.addToCart(product1)
        retailer.addToCart(product2)
        testSetupHelper.updateProduct(product1.token) { event -> event.copy(lifecycleState = UNPUBLISHED) }
        testSetupHelper.updateBrand(brand2.token) { event -> event.copy(active = false) }

        // by now, 2 jobs will have been published. we clear them to verify that we can publish chunked jobs at the same time
        jobPublisher.clearJobs<CreateAutoResolutionTicketsJob>()
        jobPublisher.clearJobs<ForceRefreshCartJob>()

        // Updating the items publishes a refresh that re-creates their issues and then creates the tickets
        val cartItemsForUpdate = retailer.getCart().getAllCartItems().map { it.toCartItemForUpdate().copy(quantity = 12L) }
        retailer.updateCart(cartItemsForUpdate)
        jobPublisher.processJobsOfType<ForceRefreshCartJob>()

        assertThat(jobPublisher.publishedJobsCount<CreateAutoResolutionTicketsJob>()).isEqualTo(2) // 1 job per brand cart in tests
    }
}

private val UpdateCartResponseV2.singleBrandCartToken: Token<BRAND_CART>
    get() = brandCarts.single().token!!.toToken()
