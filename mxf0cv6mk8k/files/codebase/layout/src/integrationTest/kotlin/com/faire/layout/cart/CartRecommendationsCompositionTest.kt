package com.faire.layout.cart

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.OnClickEventNames.CART_PAGE_RECENTLY_VISITED_PRODUCTS
import com.faire.layout.ProductsYouMayLikeHelper.Companion.MIN_SIMILAR_PRODUCTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsByName
import com.faire.layout.users.RetailerUserTester
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Composition-level coverage for the cart-recs endpoint: confirms the Recently Viewed and Products
 * You May Like carousels render together on a single fetch.
 */
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class CartRecommendationsCompositionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var clock: Clock
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var cartRecommendationsLayoutFetcher: CartRecommendationsLayoutFetcher
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient

    @Test
    fun `renders both the recently viewed and products you may like carousels together`() {
        val retailerUser = retailerUserTesterFactory.create()

        val visitedProducts = (1..5).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = visitedProducts.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )

        val similarProducts =
            (1..(MIN_SIMILAR_PRODUCTS + 1)).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(similarProducts.map { it.token })

        val viewLayout = retailerUser.inSession {
            cartRecommendationsLayoutFetcher.getPage(retailerUser.token)
        }

        assertThat(viewLayout.getComponentsByName(CART_PAGE_RECENTLY_VISITED_PRODUCTS)).hasSize(1)
        assertThat(viewLayout.getComponentsByName(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)).hasSize(1)
    }
}
