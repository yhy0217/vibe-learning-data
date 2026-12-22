package com.faire.carts.brand_cart_details

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandCartDetailsTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ComputeBrandCartDetailsJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs
    fun `creates DbBrandCartDetails when job is processed`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption, 5L)
        val addedToCartAt = clock.currentDateTime()

        // Details are computed after product is added to cart
        transactor.callPrimaryReadOnly { session ->
            val existingDetails = session.createYawnCriteria(DbBrandCartDetailsTable) { details ->
                addEq(details.cartToken, retailerUser.cartToken)
                addEq(details.brandToken, brand.token)
            }.uniqueResult()!!
            assertThat(existingDetails.lastComputedAt).isEqualTo(addedToCartAt)
        }

        // Publish and process the compute job
        clock.advance(1, TimeUnit.HOURS)
        jobPublisher.publish(
            RetailerComputeBrandCartDetailsJob(
                retailerToken = retailerUser.retailerToken,
                brandTokens = setOf(brand.token),
                recordDiscrepancies = false,
            ),
        )

        // Verify DbBrandCartDetails was re-computed
        transactor.callPrimaryReadOnly { session ->
            val existingDetails = session.createYawnCriteria(DbBrandCartDetailsTable) { details ->
                addEq(details.cartToken, retailerUser.cartToken)
                addEq(details.brandToken, brand.token)
            }.uniqueResult()!!

            assertThat(existingDetails.lastComputedAt).isEqualTo(clock.currentDateTime())
        }
    }
}
