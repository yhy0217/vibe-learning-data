package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.retailer_assistant.RetailerAssistantProductsAndBrandsFailureMetric.Reason
import com.faire.producers.api.ProducerGraphTimeoutException
import com.faire.producers.api.RunnableNodeTimeoutException
import com.faire.search_suggestions.producers.typeahead.BrandReviewsProducer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantFailingNodeResolverTest {
    @Test
    fun `attributes a stack frame in a graph producer to that producer's name`() {
        val failure = IllegalStateException("reviews unavailable").apply {
            stackTrace = arrayOf(
                StackTraceElement("com.faire.brand.reviews.BrandReviewSummaryFetcher", "fetch", "Fetcher.kt", 42),
                StackTraceElement(BrandReviewsProducer::class.java.name, "produces", "BrandReviewsProducer.kt", 24),
            )
        }

        assertThat(RetailerAssistantFailingNodeResolver.resolveFailingNode(failure))
            .isEqualTo("BrandReviewsProducer")
        assertThat(RetailerAssistantFailingNodeResolver.resolveReason(failure)).isEqualTo(Reason.FAILURE)
    }

    @Test
    fun `attributes a wrapped cause whose stack frame is in a graph producer`() {
        val cause = IllegalStateException("minimums unavailable").apply {
            stackTrace = arrayOf(
                StackTraceElement(
                    RetailerAssistantBrandMinimumsProducer::class.java.name,
                    "produces",
                    "RetailerAssistantBrandMinimumsProducer.kt",
                    18,
                ),
            )
        }
        val wrapped = RuntimeException("wrapper", cause).apply {
            stackTrace = arrayOf(StackTraceElement("com.faire.other.Wrapper", "wrap", "Wrapper.kt", 10))
        }

        assertThat(RetailerAssistantFailingNodeResolver.resolveFailingNode(wrapped))
            .isEqualTo("RetailerAssistantBrandMinimumsProducer")
    }

    @Test
    fun `attributes a RunnableNodeTimeoutException to the timed-out graph producer`() {
        val timeout = mockk<RunnableNodeTimeoutException>(relaxed = true) {
            every { cause } returns null
            every { message } returns "RetailerAssistantOptionPricingProducer exceeded its 300ms timeout."
            every { stackTrace } returns emptyArray()
        }

        assertThat(RetailerAssistantFailingNodeResolver.resolveFailingNode(timeout))
            .isEqualTo("RetailerAssistantOptionPricingProducer")
        assertThat(RetailerAssistantFailingNodeResolver.resolveReason(timeout)).isEqualTo(Reason.TIMEOUT)
    }

    @Test
    fun `falls back to unknown when a RunnableNodeTimeoutException names an unrecognized node`() {
        val timeout = mockk<RunnableNodeTimeoutException>(relaxed = true) {
            every { cause } returns null
            every { message } returns "ArbitraryDynamicName exceeded its 300ms timeout."
            every { stackTrace } returns emptyArray()
        }

        assertThat(RetailerAssistantFailingNodeResolver.resolveFailingNode(timeout))
            .isEqualTo(RetailerAssistantFailingNodeResolver.UNKNOWN_NODE)
    }

    @Test
    fun `attributes a ProducerGraphTimeoutException to graph_timeout`() {
        val timeout = mockk<ProducerGraphTimeoutException>(relaxed = true) {
            every { cause } returns null
            every { message } returns "Graph exceeded its timeout."
            every { stackTrace } returns emptyArray()
        }

        assertThat(RetailerAssistantFailingNodeResolver.resolveFailingNode(timeout))
            .isEqualTo(RetailerAssistantFailingNodeResolver.GRAPH_TIMEOUT_NODE)
        assertThat(RetailerAssistantFailingNodeResolver.resolveReason(timeout)).isEqualTo(Reason.TIMEOUT)
    }

    @Test
    fun `returns unknown when no stack frame belongs to the producer graph`() {
        val failure = IllegalStateException("unexpected failure").apply {
            stackTrace = arrayOf(StackTraceElement("com.faire.unrelated.SomeHelper", "run", "SomeHelper.kt", 12))
        }

        assertThat(RetailerAssistantFailingNodeResolver.resolveFailingNode(failure))
            .isEqualTo(RetailerAssistantFailingNodeResolver.UNKNOWN_NODE)
    }

    @Test
    fun `classifies a wrapped RuntimeTimeoutException as TIMEOUT`() {
        val failure = IllegalStateException("downstream timed out", RuntimeTimeoutException("timed out"))

        assertThat(RetailerAssistantFailingNodeResolver.resolveReason(failure)).isEqualTo(Reason.TIMEOUT)
    }
}
