package com.faire.carts.brand_cart_details

import com.faire.brands.BrandEvent
import com.faire.carts.BrandCartDetailsComputer
import com.faire.carts.CartSetting.DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.getAllCartItems
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart.State.CHECKED_OUT
import com.faire.proto.settings.DailyRefreshBrandCartDetailsConfig
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class DailyRefreshBrandCartDetailsTaskTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandCartDetailsComputer: BrandCartDetailsComputer

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var retailerUser1: RetailerUserTester
    private lateinit var retailerUser2: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser1 = retailerUserTesterFactory.create()
        retailerUser2 = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    @RunJobs
    fun `publishes jobs for brand carts with stale details`() {
        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser1.addToCart(product, productOption, 5L)
        retailerUser1.addToCart(product2, productOption2, 3L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token, brand2.token))

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs).hasSize(1)

        with(publishedJobs.single()) {
            assertThat(retailerToken).isEqualTo(retailerUser1.retailerToken)
            assertThat(brandTokens).containsExactlyInAnyOrder(brand.token, brand2.token)
            assertThat(recordDiscrepancies).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `does not publish jobs for brand carts with recently computed details`() {
        retailerUser1.addToCart(product, productOption, 5L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        clock.advance(Duration.ofHours(12))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `does not publish jobs for checked out brand carts`() {
        retailerUser1.addToCart(product, productOption, 5L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        retailerUser1.checkoutCart(listOf(brand.token))

        transactor.callPrimaryReadOnly { session ->
            val checkedOutBrandCart = session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.brandToken, brand.token)
                addEq(brandCarts.state, CHECKED_OUT)
                project(brandCarts.token)
            }.uniqueResult()
            assertThat(checkedOutBrandCart).isNotNull()
        }

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `does not publish jobs for brand carts older than cart age threshold`() {
        settingsMutator.writeSingleValue(
            DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG,
            DailyRefreshBrandCartDetailsConfig(
                enabled = true,
                cartAgeThresholdMaxDays = 30,
                cartAgeThresholdMinDays = 1,
            ),
        )

        retailerUser1.addToCart(product, productOption, 5L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        clock.advance(Duration.ofDays(35))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `does not publish jobs for brand carts without positive quantity items`() {
        val addToCartResponse = retailerUser1.addToCart(product, productOption, 5L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        val cartItemToken = addToCartResponse.getAllCartItems().single().token!!.toToken<CART_ITEM>()
        retailerUser1.removeFromCart(cartItemToken)

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `publishes jobs for empty brand carts with active removal resolution`() {
        val addToCartResponse = retailerUser1.addToCart(product, productOption, 5L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        val cartItemToken = addToCartResponse.getAllCartItems().single().token!!.toToken<CART_ITEM>()
        retailerUser1.removeFromCart(cartItemToken)

        transactor.callPrimaryReadOnly { session ->
            val emptyBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.brandToken, brand.token)
                addEq(brandCarts.retailerToken, retailerUser1.retailerToken)
            }.uniqueResult()!!
            assertThat(emptyBrandCart.hasPositiveQuantityItem).isFalse()
            assertThat(emptyBrandCart.hasActiveRemovalResolution).isFalse()
        }

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()

        transactor.callPrimary { session ->
            val emptyBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.brandToken, brand.token)
                addEq(brandCarts.retailerToken, retailerUser1.retailerToken)
            }.uniqueResult()!!
            emptyBrandCart.hasActiveRemovalResolution = true
        }

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        val job = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>().single()
        assertThat(job.retailerToken).isEqualTo(retailerUser1.retailerToken)
        assertThat(job.brandTokens).containsExactly(brand.token)
    }

    @Test
    @RunJobs
    fun `batch size setting controls number of brands per job`() {
        settingsMutator.writeSingleValue(
            DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG,
            DailyRefreshBrandCartDetailsConfig(
                enabled = true,
                jobBatchSize = 1,
                cartAgeThresholdMinDays = 1,
                cartAgeThresholdMaxDays = 180,
            ),
        )

        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        val brand3 = testSetupHelper.createBrand()
        val product3 = testSetupHelper.publishProduct(brandToken = brand3.token)
        val productOption3 = testSetupHelper.createProductOption(productToken = product3.token)

        retailerUser1.addToCart(product, productOption, 1L)
        retailerUser1.addToCart(product2, productOption2, 1L)
        retailerUser1.addToCart(product3, productOption3, 1L)

        brandCartDetailsComputer.updateBrandCartDetails(
            retailerUser1.retailerToken,
            setOf(brand.token, brand2.token, brand3.token),
        )

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs.map { it.brandTokens.single() })
            .containsExactlyInAnyOrder(brand.token, brand2.token, brand3.token)
    }

    @Test
    @RunJobs
    fun `processes multiple retailers`() {
        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser1.addToCart(product, productOption, 5L)
        retailerUser2.addToCart(product2, productOption2, 3L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))
        brandCartDetailsComputer.updateBrandCartDetails(retailerUser2.retailerToken, setOf(brand2.token))

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs).hasSize(2)

        val retailer1Job = publishedJobs.single { it.retailerToken == retailerUser1.retailerToken }
        assertThat(retailer1Job.brandTokens).containsExactly(brand.token)

        val retailer2Job = publishedJobs.single { it.retailerToken == retailerUser2.retailerToken }
        assertThat(retailer2Job.brandTokens).containsExactly(brand2.token)
    }

    @Test
    @RunJobs
    fun `publishes jobs for old brand carts when cartAgeThresholdMaxDays is null`() {
        settingsMutator.writeSingleValue(
            DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG,
            DailyRefreshBrandCartDetailsConfig(
                enabled = true,
                cartAgeThresholdMinDays = 1,
                cartAgeThresholdMaxDays = null,
            ),
        )

        retailerUser1.addToCart(product, productOption, 5L)
        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        clock.advance(Duration.ofDays(365))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandTokens).containsExactly(brand.token)
    }

    @Test
    @RunJobs
    fun `publishes jobs for recently computed brand carts when cartAgeThresholdMinDays is null`() {
        settingsMutator.writeSingleValue(
            DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG,
            DailyRefreshBrandCartDetailsConfig(
                enabled = true,
                cartAgeThresholdMinDays = null,
                cartAgeThresholdMaxDays = 180,
            ),
        )

        retailerUser1.addToCart(product, productOption, 5L)
        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        clock.advance(Duration.ofHours(1))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().brandTokens).containsExactly(brand.token)
    }

    @Test
    @RunJobs
    fun `does not publish jobs when task is disabled`() {
        settingsMutator.writeSingleValue(
            DAILY_REFRESH_BRAND_CART_DETAILS_CONFIG,
            DailyRefreshBrandCartDetailsConfig(enabled = false),
        )

        retailerUser1.addToCart(product, productOption, 5L)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser1.retailerToken, setOf(brand.token))

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `does not publish for brand carts with no owning retailer user`() {
        val retailer = testSetupHelper.createRetailer()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.token.id,
            brandToken = brand.token.id,
            cartToken = Token.generate<CART>().id,
        )
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)

        brandUser.addToBrandInvoiceCart(cartToken, product, productOption)

        clock.advance(Duration.ofDays(2))

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        taskRunner.runTask<DailyRefreshBrandCartDetailsTask>()

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()

        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo("Cannot compute brand cart details for retailer.")
    }
}
