package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Labels.FAILING_NODE
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Reason
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.AI_TOOLS)
@ExtendWith(TestMetricsExtension::class)
internal class RetailerAssistantProductsAndBrandsServiceUnitTest {
    private val currentSessionInfoProvider = mockk<ActionScopedOptional<CurrentSessionInfo>>()
    private val productsAndBrandsGraph = mockk<RetailerAssistantProductsAndBrandsProducerGraph>()
    private val service = RetailerAssistantProductsAndBrandsService(
        currentSessionInfoProvider = currentSessionInfoProvider,
        productsAndBrandsGraph = productsAndBrandsGraph,
    )

    @Test
    fun `records no failure metric when the request is empty`() {
        val response = service.batchFetch(BatchFetchRetailerAssistantProductsAndBrandsRequest(), RETAILER_TOKEN)

        assertThat(response).isEqualTo(BatchFetchRetailerAssistantProductsAndBrandsResponse())
        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns empty response when includeBrands is false and no tokens are requested`() {
        val response = service.batchFetch(
            BatchFetchRetailerAssistantProductsAndBrandsRequest(includeBrands = false),
            RETAILER_TOKEN,
        )

        assertThat(response).isEqualTo(BatchFetchRetailerAssistantProductsAndBrandsResponse())
        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `rejects non-empty brandTokens when includeBrands is false`() {
        val brandOnlyRequest = BatchFetchRetailerAssistantProductsAndBrandsRequest(
            brandTokens = listOf(BRAND_TOKEN.id),
            includeBrands = false,
        )
        val mixedRequest = BatchFetchRetailerAssistantProductsAndBrandsRequest(
            productTokens = listOf(PRODUCT_TOKEN.id),
            brandTokens = listOf(BRAND_TOKEN.id),
            includeBrands = false,
        )

        assertThatThrownBy {
            service.batchFetch(brandOnlyRequest, RETAILER_TOKEN)
        }.isBadRequest("brandTokens must be empty when includeBrands is false")
        assertThatThrownBy {
            service.batchFetch(mixedRequest, RETAILER_TOKEN)
        }.isBadRequest("brandTokens must be empty when includeBrands is false")
        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records no failure metric when the graph succeeds`() {
        val request = BatchFetchRetailerAssistantProductsAndBrandsRequest(brandTokens = listOf(BRAND_TOKEN.id))
        every { currentSessionInfoProvider.getIfInScope() } returns mockk<RetailerSessionInfo>()
        every { productsAndBrandsGraph.produce(request) } returns BatchFetchRetailerAssistantProductsAndBrandsResponse()

        service.batchFetch(request, RETAILER_TOKEN)

        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records retailer_not_found when no retailer session is in scope`() {
        val request = BatchFetchRetailerAssistantProductsAndBrandsRequest(brandTokens = listOf(BRAND_TOKEN.id))
        every { currentSessionInfoProvider.getIfInScope() } returns null

        assertThatThrownBy {
            service.batchFetch(request, RETAILER_TOKEN)
        }.isNotFound()
        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric)
            .withLabels(
                FAILING_NODE withValue RetailerAssistantFailingNodeResolver.RETAILER_NOT_FOUND_NODE,
                REASON withValue Reason.RETAILER_NOT_FOUND,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records failing node and FAILURE reason and rethrows when a graph node throws`() {
        val request = BatchFetchRetailerAssistantProductsAndBrandsRequest(brandTokens = listOf(BRAND_TOKEN.id))
        val failure = IllegalStateException("minimums unavailable").apply {
            stackTrace = arrayOf(
                StackTraceElement(
                    RetailerAssistantBrandMinimumsProducer::class.java.name,
                    "produces",
                    "RetailerAssistantBrandMinimumsProducer.kt",
                    18,
                ),
            )
        }
        every { currentSessionInfoProvider.getIfInScope() } returns mockk<RetailerSessionInfo>()
        every { productsAndBrandsGraph.produce(request) } throws failure

        assertThatThrownBy {
            service.batchFetch(request, RETAILER_TOKEN)
        }.isSameAs(failure)
        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric)
            .withLabels(
                FAILING_NODE withValue "RetailerAssistantBrandMinimumsProducer",
                REASON withValue Reason.FAILURE,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records failing node and TIMEOUT reason and rethrows when a graph node times out`() {
        val request = BatchFetchRetailerAssistantProductsAndBrandsRequest(brandTokens = listOf(BRAND_TOKEN.id))
        val failure = RuntimeTimeoutException("pricing timed out").apply {
            stackTrace = arrayOf(
                StackTraceElement(
                    RetailerAssistantOptionPricingProducer::class.java.name,
                    "produces",
                    "RetailerAssistantOptionPricingProducer.kt",
                    22,
                ),
            )
        }
        every { currentSessionInfoProvider.getIfInScope() } returns mockk<RetailerSessionInfo>()
        every { productsAndBrandsGraph.produce(request) } throws failure

        assertThatThrownBy {
            service.batchFetch(request, RETAILER_TOKEN)
        }.isSameAs(failure)
        MetricAssert.assertThatMetric(RetailerAssistantProductsAndBrandsFailureMetric)
            .withLabels(
                FAILING_NODE withValue "RetailerAssistantOptionPricingProducer",
                REASON withValue Reason.TIMEOUT,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }
}
