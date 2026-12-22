package com.faire.layout.recommendations.landing

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.product.ProductRecommendationHelper
import com.faire.product.ProductRecommendationHelper.ProductsAndBrands
import com.faire.product.metrics.SimilarProductsFromOtherBrandsLabelScope
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.RecommendationsLandingPageType.BUY_IT_AGAIN_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECENTLY_VIEWED_PRODUCTS
import com.faire.proto.data.RecommendationsLandingPageType.RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN
import com.faire.proto.data.RecommendationsLandingPageType.SIMILAR_PRODUCTS_V2
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.data_providers.ProductPointwiseMutualInformationRecommendationsProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

private const val REQUEST_ID = "request-id"

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class RecommendationResolutionServiceTest {
    private val productRecommendationHelper = mockk<ProductRecommendationHelper>()
    private val previouslyOrderedProductFetcher = mockk<RecommendationsLandingPreviouslyOrderedProductFetcher>()
    private val frequentlyBoughtTogetherProvider = mockk<ProductPointwiseMutualInformationRecommendationsProvider>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()

    private val service = RecommendationResolutionService(
        productRecommendationHelper = productRecommendationHelper,
        previouslyOrderedProductFetcher = previouslyOrderedProductFetcher,
        frequentlyBoughtTogetherProvider = frequentlyBoughtTogetherProvider,
        layoutEntitiesProvider = layoutEntitiesProvider,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val seedToken = Token.generate<PRODUCT>()

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `recently viewed resolves the retailer's recently viewed products in order`() {
        val productTokens = List(3) { Token.generate<PRODUCT>() }
        every {
            productRecommendationHelper.getRecentlyViewedProductsAndBrands(
                retailerToken = retailerToken,
                excludedProduct = null,
                numResults = 24L,
                sourceName = RecommendationResolutionService.SOURCE_NAME,
                requestId = REQUEST_ID,
            )
        } returns ProductsAndBrands(
            products = productTokens.map { LayoutProduct(token = it.id) },
            brandsByToken = mapOf(),
        )

        val resolved = service.resolveProductTokens(retailerToken, RECENTLY_VIEWED_PRODUCTS, null, REQUEST_ID)

        assertThat(resolved).containsExactlyElementsOf(productTokens)
    }

    @Test
    fun `buy it again ranks the retailer's previously ordered products`() {
        val candidates = List(3) { Token.generate<PRODUCT>() }
        val layoutRetailer = layoutRetailer()
        every {
            previouslyOrderedProductFetcher.getMostRecentlyOrderedProductTokens(retailerToken, maxProducts = 72)
        } returns candidates
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns layoutRetailer
        every {
            productRecommendationHelper.rankProductsInRealTime(
                productTokens = candidates.map { it.id },
                retailerToken = retailerToken,
                retailer = any(),
                categoryPathIdentifier = null,
                requestId = REQUEST_ID,
                sourceName = RecommendationResolutionService.SOURCE_NAME,
                minProducts = 0,
                maxProducts = 24,
            )
        } returns candidates.reversed().map { it.id }

        val resolved = service.resolveProductTokens(retailerToken, BUY_IT_AGAIN_PRODUCTS, null, REQUEST_ID)

        assertThat(resolved).containsExactlyElementsOf(candidates.reversed())
    }

    @Test
    fun `buy it again returns unranked candidates when the retailer cannot be loaded`() {
        val candidates = List(2) { Token.generate<PRODUCT>() }
        every {
            previouslyOrderedProductFetcher.getMostRecentlyOrderedProductTokens(retailerToken, maxProducts = 72)
        } returns candidates
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns null

        val resolved = service.resolveProductTokens(retailerToken, BUY_IT_AGAIN_PRODUCTS, null, REQUEST_ID)

        assertThat(resolved).containsExactlyElementsOf(candidates)
    }

    @Test
    fun `buy it again returns empty when the retailer has no previously ordered products`() {
        every {
            previouslyOrderedProductFetcher.getMostRecentlyOrderedProductTokens(retailerToken, maxProducts = 72)
        } returns listOf()

        val resolved = service.resolveProductTokens(retailerToken, BUY_IT_AGAIN_PRODUCTS, null, REQUEST_ID)

        assertThat(resolved).isEmpty()
    }

    @Test
    fun `similar products resolves multimodal KNN neighbours of the seed`() {
        val similarTokens = List(3) { Token.generate<PRODUCT>() }
        every {
            productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
                productToken = seedToken.id,
                maxNumSimilarProducts = 24,
                minNumSimilarProducts = 1,
                maxProductsFromSameBrand = any(),
                shouldFilterOffensiveProducts = true,
                shouldApplyFallback = any(),
                maxNumResultsFromES = any(),
                requestId = REQUEST_ID,
                retailerToken = retailerToken,
                sourceName = RecommendationResolutionService.SOURCE_NAME,
                shouldApplyRealTimeRanker = any(),
                page = SimilarProductsFromOtherBrandsLabelScope.Page.RECOMMENDATIONS_LANDING_PAGE,
            )
        } returns similarTokens.map { Product(token = it.id) }

        val resolved = service.resolveProductTokens(retailerToken, SIMILAR_PRODUCTS_V2, seedToken, REQUEST_ID)

        assertThat(resolved).containsExactlyElementsOf(similarTokens)
    }

    @Test
    fun `similar products returns empty when the KNN helper has no results`() {
        every {
            productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
                productToken = any(),
                maxNumSimilarProducts = any(),
                minNumSimilarProducts = any(),
                maxProductsFromSameBrand = any(),
                shouldFilterOffensiveProducts = any(),
                shouldApplyFallback = any(),
                maxNumResultsFromES = any(),
                requestId = any(),
                retailerToken = any(),
                sourceName = any(),
                shouldApplyRealTimeRanker = any(),
                page = any(),
            )
        } returns null

        val resolved = service.resolveProductTokens(retailerToken, SIMILAR_PRODUCTS_V2, seedToken, REQUEST_ID)

        assertThat(resolved).isEmpty()
    }

    @Test
    fun `frequently bought together ranks PMI neighbours of the seed excluding the seed itself`() {
        val neighbours = List(3) { Token.generate<PRODUCT>() }
        every { frequentlyBoughtTogetherProvider.getRecommendations(seedToken) } returns neighbours + seedToken
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns layoutRetailer()
        every {
            productRecommendationHelper.rankProductsInRealTime(
                productTokens = neighbours.map { it.id },
                retailerToken = retailerToken,
                retailer = any(),
                categoryPathIdentifier = null,
                requestId = REQUEST_ID,
                sourceName = RecommendationResolutionService.SOURCE_NAME,
                minProducts = 0,
                maxProducts = 24,
            )
        } returns neighbours.map { it.id }

        val resolved = service.resolveProductTokens(
            retailerToken,
            FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS,
            seedToken,
            REQUEST_ID,
        )

        assertThat(resolved).containsExactlyElementsOf(neighbours)
    }

    @Test
    fun `seeded recommendation types reject a missing seed token`() {
        listOf(SIMILAR_PRODUCTS_V2, FREQUENTLY_BOUGHT_TOGETHER_PRODUCTS).forEach { type ->
            assertThatThrownBy { service.resolveProductTokens(retailerToken, type, null, REQUEST_ID) }
                .isBadRequest("seedToken is required for recommendation type ${type.name}")
        }
    }

    @Test
    fun `unknown recommendation type resolves to no products`() {
        val resolved = service.resolveProductTokens(retailerToken, RECOMMENDATIONS_LANDING_PAGE_TYPE_UNKNOWN, null, REQUEST_ID)

        assertThat(resolved).isEmpty()
    }

    private fun layoutRetailer(): LayoutRetailer = LayoutRetailer(
        token = retailerToken.id,
        countryCode = "USA",
    )
}
