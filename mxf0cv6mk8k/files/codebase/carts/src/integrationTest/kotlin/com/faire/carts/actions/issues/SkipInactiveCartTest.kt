package com.faire.carts.actions.issues

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.issues.ForceRefreshCartJob
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.carts.CartV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue.Reason
import com.faire.proto.data.Product
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SkipInactiveCartTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @BeforeEach
    fun setup() {
        autoResolutionTaskConfigWriter.createSyncConfig()
    }

    @Test
    @RunJobs
    fun `inactive cart won't be updated`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1po1 = testSetupHelper.createProductOption(productToken = p1.token)

        retailerUser.addToCart(p1, p1po1)

        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()
        clock.advanceMonths(6)

        // Move product to draft state with unit multiplier set to 0
        testSetupHelper.updateProduct(p1.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()
    }

    @Test
    @RunJobs
    fun `active cart will be updated`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1po1 = testSetupHelper.createProductOption(productToken = p1.token)

        retailerUser.addToCart(p1, p1po1)

        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()

        // Move product to draft state with unit multiplier set to 0
        testSetupHelper.updateProduct(p1.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isTrue()
    }

    @Test
    @RunJobs
    fun `reactivated cart will be updated`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1po1 = testSetupHelper.createProductOption(productToken = p1.token)
        val p2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p2po1 = testSetupHelper.createProductOption(productToken = p2.token)

        retailerUser.addToCart(p1, p1po1)

        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()
        assertThat(takeBrandCartRefreshes()).isEmpty()
        clock.advanceMonths(6)

        // Move product to draft state with unit multiplier set to 0
        testSetupHelper.updateProduct(p1.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()

        retailerUser.addToCart(p2, p2po1)
        taskRunner.runTask<AutoResolutionTask>()
        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isTrue()
        assertThat(takeBrandCartRefreshes()).isNotEmpty()

        // cart has already been updated, shouldn't force refresh the whole cart again
        retailerUser.addToCart(p1, p1po1)
        assertThat(takeBrandCartRefreshes()).isEmpty()
    }

    @Test
    @RunJobs
    fun `save for later brand carts will be updated in cart redesign`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val cartItems = retailerUser.addToCart(product, productOption).getAllCartItems()

        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = cartItems.map { it.toCartItemForUpdate() },
                        savedForLater = true,
                    ),
                ),
            ),
        )

        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()

        // Move product to draft state with unit multiplier set to 0
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(retailerUser.getCart(brandTokens = listOf(brand.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isTrue()
    }

    @Test
    @RunJobs
    fun `ignoring by brand cart`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand1 = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val p1po1 = testSetupHelper.createProductOption(productToken = p1.token)

        val brand2 = testSetupHelper.createBrand()
        val p2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val p2po1 = testSetupHelper.createProductOption(productToken = p2.token)
        val p3 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val p3po1 = testSetupHelper.createProductOption(productToken = p3.token)

        retailerUser.addToCart(p1, p1po1)
        retailerUser.addToCart(p2, p2po1)

        assertThat(retailerUser.getCart(brandTokens = listOf(brand2.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()
        assertThat(takeBrandCartRefreshes()).isEmpty()
        clock.advanceMonths(6)

        // Move product to draft state with unit multiplier set to 0
        testSetupHelper.updateProduct(p1.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }
        testSetupHelper.updateProduct(p2.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }

        taskRunner.runTask<AutoResolutionTask>()
        assertThat(retailerUser.getCart(brandTokens = listOf(brand2.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isFalse()
        assertThat(takeBrandCartRefreshes()).isEmpty()

        retailerUser.addToCart(p3, p3po1)
        taskRunner.runTask<AutoResolutionTask>()
        val brand2BrandCartToken = retailerUser.getCart(brandTokens = listOf(brand2.token))
            .brandCarts.single { it.brandToken == brand2.token.id }.token
        assertThat(retailerUser.getCart(brandTokens = listOf(brand2.token)).hasAutoResolutionFor(Reason.PRODUCT_DEACTIVATED)).isTrue()
        val refreshJob = jobPublisher.takePublishedJobs<ForceRefreshCartJob>().single()
        assertThat(refreshJob.brandCartToken!!.id).isEqualTo(brand2BrandCartToken)
        assertThat(refreshJob.cartItemTokens).isNull()
        assertThat(refreshJob.enqueuedAt).isEqualTo(clock.currentDateTime())
    }

    private fun takeBrandCartRefreshes(): List<ForceRefreshCartJob> =
        jobPublisher.takePublishedJobs<ForceRefreshCartJob>().filter { it.cartItemTokens == null }

    /** With redesign, issues are auto-resolved; assert resolution surfaced on cart API (itemUpdates / removedCartItems). */
    private fun CartV2.hasAutoResolutionFor(reason: Reason): Boolean {
        val itemUpdatesReasons = brandCarts.flatMap { bc -> bc.cartItems.values.flatMap { it.itemUpdates } }.map { it.reason }
        val removedReasons = brandCarts.flatMap { bc -> bc.removedCartItems.values.flatMap { it.itemUpdates } }
            .map { it.reason }
        return (itemUpdatesReasons + removedReasons).any { it == reason }
    }
}
