package com.faire.layout.cart

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsByName
import com.faire.layout.migrating.GlobalLayoutCalculatorJob
import com.faire.layout.users.RetailerUserTester
import com.faire.search.TestSearchServiceClient
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Publishes the global layout job the way production does, so omitting the cart compiler from its
 * handler fails the build.
 */
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class CartPageGlobalLayoutGenerationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var cartRecommendationsLayoutFetcher: CartRecommendationsLayoutFetcher
    @Inject private lateinit var jobPublisher: JobPublisher
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()

        val sourceProduct = testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token)
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = listOf(sourceProduct.token),
            lastPerformedAt = clock.currentDateTime(),
        )

        val similarProducts = (1..6).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        searchServiceClient.clearSimilarProductsWithMultimodalImageKNN()
        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(similarProducts.map { it.token })

        jobPublisher.publish(GlobalLayoutCalculatorJob())
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `global layout calculation generates the cart page products you may like carousel`() {
        val viewLayout = retailerUser.inSession { cartRecommendationsLayoutFetcher.getPage(retailerUser.token) }

        assertThat(viewLayout.getComponentsByName(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)).hasSize(1)
    }
}
