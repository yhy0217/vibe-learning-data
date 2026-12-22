package com.faire.layout.recommendations

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric.Outcome
import com.faire.layout.recommendations.metrics.PslySurface
import com.faire.proto.data.RpcProduct
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.net.SocketTimeoutException

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@ExtendWith(TestMetricsExtension::class)
internal class PredictedGnnPslyProductRetrieverTest {
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val retriever = PredictedGnnPslyProductRetriever(searchRecommendedProductsClient)

    private val retailerToken = Token.generate<RETAILER>()

    @Test
    fun `retrieve returns the product tokens in the order Search returned them`() {
        val first = Token.generate<PRODUCT>()
        val second = Token.generate<PRODUCT>()
        stubSearch(response(first.id, second.id))

        val result = retriever.retrieve(retailerToken, PslySurface.BRAND_PAGE)

        assertThat(result).containsExactly(first, second)
        assertThatMetric(PslyCarouselOutcomeMetric)
            .withLabels(
                PslyCarouselOutcomeMetric.Labels.SURFACE.withAnyValue,
                PslyCarouselOutcomeMetric.Labels.OUTCOME.withAnyValue,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `retrieve returns no products when the Search call fails`() {
        every {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(any(), any(), any(), any())
        } throws RuntimeException("timed out")

        val result = retriever.retrieve(retailerToken, PslySurface.BRAND_PAGE)

        assertThat(result).isEmpty()
        assertThatMetric(PslyCarouselOutcomeMetric)
            .withLabels(
                PslyCarouselOutcomeMetric.Labels.SURFACE withValue PslySurface.BRAND_PAGE,
                PslyCarouselOutcomeMetric.Labels.OUTCOME withValue Outcome.SEARCH_ERROR,
            )
            .hasCountOf(1)
    }

    @Test
    fun `retrieve records SEARCH_TIMEOUT when the Search call hits the client-side deadline`() {
        every {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(any(), any(), any(), any())
        } throws SocketTimeoutException("timeout")

        val result = retriever.retrieve(retailerToken, PslySurface.BRAND_PAGE)

        assertThat(result).isEmpty()
        assertOutcomeRecorded(Outcome.SEARCH_TIMEOUT)
        assertOutcomeNotRecorded(Outcome.SEARCH_ERROR)
    }

    @Test
    fun `retrieve records SEARCH_TIMEOUT when Search answers with a gateway timeout`() {
        every {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(any(), any(), any(), any())
        } throws ApiException.gatewayTimeout("deadline exceeded")

        val result = retriever.retrieve(retailerToken, PslySurface.BRAND_PAGE)

        assertThat(result).isEmpty()
        assertOutcomeRecorded(Outcome.SEARCH_TIMEOUT)
        assertOutcomeNotRecorded(Outcome.SEARCH_ERROR)
    }

    @Test
    fun `retrieve records SEARCH_TIMEOUT when a Search service error carries a 504 status`() {
        every {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(any(), any(), any(), any())
        } throws ApiException.externalException(statusCode = 504, message = "deadline exceeded")

        val result = retriever.retrieve(retailerToken, PslySurface.BRAND_PAGE)

        assertThat(result).isEmpty()
        assertOutcomeRecorded(Outcome.SEARCH_TIMEOUT)
        assertOutcomeNotRecorded(Outcome.SEARCH_ERROR)
    }

    @Test
    fun `retrieve records SEARCH_ERROR when Search answers with a server error`() {
        every {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(any(), any(), any(), any())
        } throws ApiException.serverError("boom")

        val result = retriever.retrieve(retailerToken, PslySurface.BRAND_PAGE)

        assertThat(result).isEmpty()
        assertOutcomeRecorded(Outcome.SEARCH_ERROR)
        assertOutcomeNotRecorded(Outcome.SEARCH_TIMEOUT)
    }

    private fun assertOutcomeRecorded(outcome: Outcome) {
        assertThatMetric(PslyCarouselOutcomeMetric)
            .withLabels(
                PslyCarouselOutcomeMetric.Labels.SURFACE withValue PslySurface.BRAND_PAGE,
                PslyCarouselOutcomeMetric.Labels.OUTCOME withValue outcome,
            )
            .hasCountOf(1)
    }

    private fun assertOutcomeNotRecorded(outcome: Outcome) {
        assertThatMetric(PslyCarouselOutcomeMetric)
            .withLabels(
                PslyCarouselOutcomeMetric.Labels.SURFACE withValue PslySurface.BRAND_PAGE,
                PslyCarouselOutcomeMetric.Labels.OUTCOME withValue outcome,
            )
            .recordedNoMetrics()
    }

    private fun stubSearch(response: ProductRecommendationResponse) {
        every {
            searchRecommendedProductsClient.getGnnEmbeddingC3FilteredRecommendationsForPsly(any(), any(), any(), any())
        } returns response
    }

    private fun response(vararg productTokens: String): ProductRecommendationResponse = ProductRecommendationResponse(
        requestId = "request-id",
        rpcProducts = productTokens.map { RpcProduct(token = it) },
    )
}
