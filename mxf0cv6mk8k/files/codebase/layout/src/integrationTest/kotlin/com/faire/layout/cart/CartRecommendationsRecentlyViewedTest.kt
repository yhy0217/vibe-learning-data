package com.faire.layout.cart

import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.pages.cart.CartPageRecentlyViewedRecommendationService
import com.faire.layout.users.RetailerUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.collections.map

/**
 * Tests [CartPageRecentlyViewedRecommendationService] directly rather than the full cart-recs
 * endpoint, so this suite is independent of the PYML migration flag/data.
 */
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class CartRecommendationsRecentlyViewedTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var clock: Clock
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var recentlyViewedRecommendationService: CartPageRecentlyViewedRecommendationService

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var visitedProducts: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        visitedProducts = (1..5).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = visitedProducts.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )
    }

    @Test
    fun `renders the recently viewed carousel from seeded product visits`() {
        val carousel = retailerUser.inSession {
            recentlyViewedRecommendationService.resolveCarousel(
                retailerToken = retailerUser.token,
                isMultiUserRetailer = false,
                sourceName = "test",
            )
        }

        assertThat(carousel).isNotNull()
        assertThat(carousel!!.productTokens)
            .containsExactlyInAnyOrderElementsOf(visitedProducts.map { it.token.id })
    }
}
