package com.faire.carts.brand_cart_details

import com.faire.carts.CartSetting.COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.RETAILER_CART_UPDATE
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeOrigin.SYSTEM_CART_UPDATE
import com.faire.carts.getSingleBrandCartToken
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class DebouncedRecomputeBrandCartDetailsJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser1: RetailerUserTester
    private lateinit var retailerUser2: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser1 = retailerUserTesterFactory.create()
        retailerUser2 = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs
    fun `publishes compute jobs partitioned by retailer token`() {
        // Create brands and products
        val brand1 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        val brand3 = testSetupHelper.createBrand()
        val product3 = testSetupHelper.publishProduct(brandToken = brand3.token)
        val productOption3 = testSetupHelper.createProductOption(productToken = product3.token)

        // Retailer 1 adds items from brands 1, and 2
        val retailer1BrandCart1Token = retailerUser1.addToCart(product1, productOption1, 5L).getSingleBrandCartToken()
        val retailer1BrandCart2Token = retailerUser1.addToCart(product2, productOption2, 5L).getSingleBrandCartToken()

        // Retailer 2 adds items from brands 1 and 3
        val retailer2BrandCart1Token = retailerUser2.addToCart(product1, productOption1, 5L).getSingleBrandCartToken()
        retailerUser2.addToCart(product3, productOption3, 5L).getSingleBrandCartToken()

        // Generate some unknown brand cart tokens that don't exist in the database
        val unknownBrandCartToken1 = Token.generate<BRAND_CART>()
        val unknownBrandCartToken2 = Token.generate<BRAND_CART>()

        // Publish the debounced job with all brand cart tokens (including unknown ones)
        val allBrandCartTokens = setOf(
            retailer1BrandCart1Token,
            retailer1BrandCart2Token,
            retailer2BrandCart1Token,
            // no retailer1brandCart3Token, so brand3 should not be in the job
            unknownBrandCartToken1,
            unknownBrandCartToken2,
        )

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        jobPublisher.publish(DebouncedRecomputeBrandCartDetailsJob(allBrandCartTokens, SYSTEM_CART_UPDATE))

        val computeJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(computeJobs).hasSize(2)
        assertThat(computeJobs.single { it.retailerToken == retailerUser1.retailerToken }.brandTokens)
            .containsExactlyInAnyOrder(brand1.token, brand2.token)
        assertThat(computeJobs.single { it.retailerToken == retailerUser2.retailerToken }.brandTokens)
            .containsExactlyInAnyOrder(brand1.token)
    }

    @Test
    @RunJobs
    fun `batch size setting controls number of brands per job`() {
        settingsMutator.writeSingleValue(COMPUTE_BRAND_CART_DETAILS_JOB_BATCH_SIZE, 1)
        val brand1 = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)

        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        val brandCart1Token = retailerUser1.addToCart(product1, productOption1, 1L).getSingleBrandCartToken()
        val brandCart2Token = retailerUser1.addToCart(product2, productOption2, 1L).getSingleBrandCartToken()

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        jobPublisher.publish(DebouncedRecomputeBrandCartDetailsJob(setOf(brandCart1Token, brandCart2Token), SYSTEM_CART_UPDATE))

        val publishedJobs = jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()
        assertThat(publishedJobs.map { it.brandTokens.single() })
            .containsExactlyInAnyOrder(brand1.token, brand2.token)
    }

    @Test
    @RunJobs
    fun `retailer origin routes to RetailerComputeBrandCartDetailsJob`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val brandCartToken = retailerUser1.addToCart(product, productOption, 1L).getSingleBrandCartToken()

        jobPublisher.clearJobs<RetailerComputeBrandCartDetailsJob>()
        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        jobPublisher.publish(DebouncedRecomputeBrandCartDetailsJob(setOf(brandCartToken), RETAILER_CART_UPDATE))

        assertThat(jobPublisher.takePublishedJobs<RetailerComputeBrandCartDetailsJob>()).hasSize(1)
        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `SYSTEM_CART_UPDATE origin routes to SystemComputeBrandCartDetailsJob`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val brandCartToken = retailerUser1.addToCart(product, productOption, 1L).getSingleBrandCartToken()

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        jobPublisher.clearJobs<RetailerComputeBrandCartDetailsJob>()
        jobPublisher.publish(DebouncedRecomputeBrandCartDetailsJob(setOf(brandCartToken), SYSTEM_CART_UPDATE))

        assertThat(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>()).hasSize(1)
        assertThat(jobPublisher.takePublishedJobs<RetailerComputeBrandCartDetailsJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `do not record discrepancies`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val brandCartToken = retailerUser1.addToCart(product, productOption, 1L).getSingleBrandCartToken()

        jobPublisher.clearJobs<SystemComputeBrandCartDetailsJob>()
        jobPublisher.clearJobs<RetailerComputeBrandCartDetailsJob>()
        jobPublisher.publish(DebouncedRecomputeBrandCartDetailsJob(setOf(brandCartToken), SYSTEM_CART_UPDATE))
        jobPublisher.publish(DebouncedRecomputeBrandCartDetailsJob(setOf(brandCartToken), RETAILER_CART_UPDATE))

        with(jobPublisher.takePublishedJobs<SystemComputeBrandCartDetailsJob>().single()) {
            assertThat(recordDiscrepancies).isFalse()
        }
        with(jobPublisher.takePublishedJobs<RetailerComputeBrandCartDetailsJob>().single()) {
            assertThat(recordDiscrepancies).isFalse()
        }
    }
}
