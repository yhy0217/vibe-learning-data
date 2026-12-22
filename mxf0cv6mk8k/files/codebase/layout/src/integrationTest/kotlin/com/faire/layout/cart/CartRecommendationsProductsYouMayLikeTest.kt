package com.faire.layout.cart

import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.ProductsYouMayLikeHelper.Companion.MIN_SIMILAR_PRODUCTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.pages.cart.CartPageProductsYouMayLikeRecommendationService
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests [CartPageProductsYouMayLikeRecommendationService] directly rather than the full cart-recs
 * endpoint, so this suite is independent of the recently-viewed migration flag/data.
 */
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class CartRecommendationsProductsYouMayLikeTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var clock: Clock
    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var productsYouMayLikeRecommendationService: CartPageProductsYouMayLikeRecommendationService
    @Inject private lateinit var layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var sourceProduct: ProductEvent

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()

        // Seeds a recently-engaged source product, which drives PYML's KNN candidate generation (the
        // same product-visit data source the recently-viewed carousel uses).
        sourceProduct = testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token)
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = listOf(sourceProduct.token),
            lastPerformedAt = clock.currentDateTime(),
        )
    }

    @Test
    fun `renders the products you may like carousel from KNN similar products`() {
        val similarProducts =
            (1..(MIN_SIMILAR_PRODUCTS + 1)).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        val similarProductTokens = similarProducts.map { it.token }
        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(similarProductTokens)

        val carousel = resolveCarousel()

        assertThat(carousel).isNotNull()
        assertThat(carousel!!.productTokens.map { it.id })
            .containsExactlyInAnyOrderElementsOf(similarProductTokens.map { it.id })
        assertThat(searchServiceClient.getPreviousSimilarProductsWithMultimodalImageKNNRequest()?.productToken)
            .isEqualTo(sourceProduct.token.id)
    }

    @Test
    fun `omits the carousel when fewer than the minimum similar products are found`() {
        val tooFewSimilarProducts =
            (1 until MIN_SIMILAR_PRODUCTS).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(tooFewSimilarProducts.map { it.token })

        assertThat(resolveCarousel()).isNull()
    }

    private fun resolveCarousel(): CartPageProductsYouMayLikeRecommendationService.Carousel? {
        return retailerUser.inSession {
            productsYouMayLikeRecommendationService.resolveCarousel(
                layoutCompilerContextProvider.get().setRequestId("test-request"),
            )
        }
    }
}
