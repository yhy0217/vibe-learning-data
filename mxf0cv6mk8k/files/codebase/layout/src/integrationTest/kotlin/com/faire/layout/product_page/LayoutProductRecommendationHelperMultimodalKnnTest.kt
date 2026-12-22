package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product.ProductRecommendationHelper
import com.faire.product.metrics.SimilarProductsFromOtherBrandsLabelScope
import com.faire.search.TestSearchServiceClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutProductRecommendationHelperMultimodalKnnTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var productRecommendationHelper: ProductRecommendationHelper

    @Test
    fun `returns KNN candidates that pass the pipeline`() {
        val retailer = retailerUserTesterFactory.create()
        val source = createProduct()
        val candidateTokens = List(6) { createProduct() }

        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(candidateTokens)

        val result = productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
            productToken = source.id,
            maxNumSimilarProducts = 6,
            minNumSimilarProducts = 1,
            maxProductsFromSameBrand = 6,
            shouldFilterOffensiveProducts = false,
            shouldApplyFallback = false,
            maxNumResultsFromES = null,
            requestId = "test-request",
            retailerToken = retailer.token,
            sourceName = "test",
            shouldApplyRealTimeRanker = false,
            page = SimilarProductsFromOtherBrandsLabelScope.Page.CART,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.mapNotNull { it.token })
            .containsExactlyInAnyOrderElementsOf(candidateTokens.map { it.id })
    }

    @Test
    fun `falls back to other-brand search when the pipeline is short`() {
        val retailer = retailerUserTesterFactory.create()
        val source = createProduct()
        val fallbackTokens = List(3) { createProduct() }

        searchServiceClient.overrideSimilarProductsFromOtherBrand(fallbackTokens)

        val result = productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
            productToken = source.id,
            maxNumSimilarProducts = 6,
            minNumSimilarProducts = 1,
            maxProductsFromSameBrand = 6,
            shouldFilterOffensiveProducts = false,
            shouldApplyFallback = true,
            maxNumResultsFromES = null,
            requestId = "test-request",
            retailerToken = retailer.token,
            sourceName = "test",
            shouldApplyRealTimeRanker = false,
            page = SimilarProductsFromOtherBrandsLabelScope.Page.CART,
        )

        assertThat(result).isNotNull()
        assertThat(result!!.mapNotNull { it.token })
            .containsExactlyInAnyOrderElementsOf(fallbackTokens.map { it.id })
    }

    @Test
    fun `returns null when fewer than the minimum are found`() {
        val retailer = retailerUserTesterFactory.create()
        val source = createProduct()

        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(listOf(createProduct()))

        val result = productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
            productToken = source.id,
            maxNumSimilarProducts = 6,
            minNumSimilarProducts = 5,
            maxProductsFromSameBrand = 6,
            shouldFilterOffensiveProducts = false,
            shouldApplyFallback = false,
            maxNumResultsFromES = null,
            requestId = "test-request",
            retailerToken = retailer.token,
            sourceName = "test",
            shouldApplyRealTimeRanker = false,
            page = SimilarProductsFromOtherBrandsLabelScope.Page.CART,
        )

        assertThat(result).isNull()
    }

    private fun createProduct(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        return testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Coffee Pods",
        ).token
    }
}
