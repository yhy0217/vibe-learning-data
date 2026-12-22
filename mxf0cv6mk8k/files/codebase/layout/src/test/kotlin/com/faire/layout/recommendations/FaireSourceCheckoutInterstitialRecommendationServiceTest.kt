package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RequestInformation
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER
import com.faire.layout.OnClickEventNames.CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID
import com.faire.layout.faire_source_checkout_interstitial.metrics.FaireSourceCheckoutInterstitialOutcomeMetric
import com.faire.layout.faire_source_checkout_interstitial.metrics.FaireSourceCheckoutInterstitialOutcomeMetric.Labels.OUTCOME
import com.faire.layout.faire_source_checkout_interstitial.metrics.FaireSourceCheckoutInterstitialOutcomeMetric.Outcome
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.search.brands.BrandsInActiveCartFetcher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val MAX_ANCHOR_PRODUCTS = 2L

@TagProductArea(ProductArea.FAIRE_SOURCE)
@ExtendWith(TestMetricsExtension::class)
internal class FaireSourceCheckoutInterstitialRecommendationServiceTest {

    private val retailerToken = Token.generate<RETAILER>()
    private val cartedTokensMostRecentFirst = List(3) { Token.generate<PRODUCT>() }
    private val checkoutBrandToken = Token.generate<BRAND>()
    private val otherCartedBrandTokens = List(2) { Token.generate<BRAND>() }

    private val activeCartedProductTokensFetcher = mockk<ActiveCartedProductTokensFetcher> {
        every { getNonCheckedOutProductTokens(retailerToken) } returns cartedTokensMostRecentFirst
    }
    private val brandsInActiveCartFetcher = mockk<BrandsInActiveCartFetcher> {
        every { getBrandTokens(retailerToken) } returns otherCartedBrandTokens.toSet() + checkoutBrandToken
    }
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns mockk {
            every { platformId } returns "web"
        }
    }
    private val settings = mockk<Settings> {
        every { get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_RECOMMENDATIONS) } returns 2L
        every { get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_RETRIEVAL_OVER_FETCH_MULTIPLIER) } returns 3L
        every { get(FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_MAX_ANCHOR_PRODUCTS) } returns MAX_ANCHOR_PRODUCTS
    }

    private val service = FaireSourceCheckoutInterstitialRecommendationService(
        activeCartedProductTokensFetcher = activeCartedProductTokensFetcher,
        brandsInActiveCartFetcher = brandsInActiveCartFetcher,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
    )

    @Test
    fun `resolveGrid anchors search on the most recently carted products and excludes every carted product`() {
        val searchRpcProducts = listOf(
            RpcProduct(token = "p_product1", productCandidateId = "candidate_p_product1"),
            RpcProduct(token = "p_product2", productCandidateId = "candidate_p_product2"),
        )
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = retailerToken.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
                anchorProductTokens = cartedTokensMostRecentFirst.take(MAX_ANCHOR_PRODUCTS.toInt()).map { it.id },
                requestId = "layout-request-id",
                maxNumResults = 6,
                excludedProductTokens = cartedTokensMostRecentFirst.mapToSet { it.id },
                excludedBrandTokens = setOf(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(requestId = "search-request-id", rpcProducts = searchRpcProducts)

        val result = resolveGrid()!!

        assertThat(result.rpcProducts).containsExactlyElementsOf(searchRpcProducts)
        assertThat(result.onClickEventName).isEqualTo("web$CHECKOUT_INTERSTITIAL_FAIRE_SOURCE_PRODUCT_GRID")
        assertOnlyOutcomeRecorded(Outcome.RESOLVED)
    }

    @Test
    fun `resolveGrid excludes every other carted brand when a checkout brand is passed`() {
        stubSearchWithAnyRequest(
            ProductRecommendationResponse(requestId = "search-request-id", rpcProducts = listOf(RpcProduct(token = "p_1"))),
        )

        resolveGrid(checkoutBrandToken = checkoutBrandToken)

        verify {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = any(),
                surface = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                excludedProductTokens = any(),
                excludedBrandTokens = otherCartedBrandTokens.mapToSet { it.id },
                productContainerDefinition = any(),
            )
        }
    }

    @Test
    fun `resolveGrid drops products without a token and caps at the max recommendations`() {
        stubSearchWithAnyRequest(
            ProductRecommendationResponse(
                requestId = "search-request-id",
                rpcProducts = listOf(
                    RpcProduct(token = null),
                    RpcProduct(token = "p_1"),
                    RpcProduct(token = "p_2"),
                    RpcProduct(token = "p_3"),
                ),
            ),
        )

        assertThat(resolveGrid()!!.rpcProducts.map { it.token }).containsExactly("p_1", "p_2")
    }

    @Test
    fun `resolveGrid returns null when there are no non-checked-out carted products`() {
        every { activeCartedProductTokensFetcher.getNonCheckedOutProductTokens(retailerToken) } returns listOf()

        assertThat(resolveGrid()).isNull()
        assertOnlyOutcomeRecorded(Outcome.NO_CARTED_PRODUCTS)
    }

    @Test
    fun `resolveGrid returns null when search returns no products`() {
        stubSearchWithAnyRequest(ProductRecommendationResponse(requestId = "search-request-id"))

        assertThat(resolveGrid()).isNull()
        assertOnlyOutcomeRecorded(Outcome.EMPTY_RPC_RESPONSE)
    }

    @Test
    fun `resolveGrid returns null when search fails`() {
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = any(),
                surface = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                excludedProductTokens = any(),
                excludedBrandTokens = any(),
                productContainerDefinition = any(),
            )
        } throws RuntimeException("search unavailable")

        assertThat(resolveGrid()).isNull()
        assertOnlyOutcomeRecorded(Outcome.RETRIEVAL_ERROR)
    }

    private fun stubSearchWithAnyRequest(response: ProductRecommendationResponse) {
        every {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = any(),
                surface = any(),
                anchorProductTokens = any(),
                requestId = any(),
                maxNumResults = any(),
                excludedProductTokens = any(),
                excludedBrandTokens = any(),
                productContainerDefinition = any(),
            )
        } returns response
    }

    private fun assertOnlyOutcomeRecorded(outcome: Outcome) {
        assertThatMetric(FaireSourceCheckoutInterstitialOutcomeMetric).withLabels(OUTCOME withValue outcome).hasCountOf(1)
        Outcome.entries.filterNot { it == outcome }.forEach {
            assertThatMetric(FaireSourceCheckoutInterstitialOutcomeMetric).withLabels(OUTCOME withValue it).recordedNoMetrics()
        }
    }

    private fun resolveGrid(
        checkoutBrandToken: Token<BRAND>? = null,
    ): FaireSourceCheckoutInterstitialRecommendationService.Grid? = service.resolveGrid(
        retailerToken = retailerToken,
        requestId = "layout-request-id",
        checkoutBrandToken = checkoutBrandToken,
        productContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL_PRODUCT_GRID,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        ),
    )
}
