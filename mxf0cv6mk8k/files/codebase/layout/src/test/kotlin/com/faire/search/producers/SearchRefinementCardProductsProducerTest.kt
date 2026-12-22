package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
import com.faire.proto.data.ProductSearchTopRelevantProductsRpcRequest
import com.faire.proto.data.ProductSearchTopRelevantProductsRpcResponse
import com.faire.proto.data.RefinementKind.NARROWING
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchServiceClient
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.search.SearchRefinementShownCounter
import com.faire.search.SearchRefinementShownCounter.Labels.PLACEMENT
import com.faire.search.SearchRefinementShownCounter.Labels.STAGE
import com.faire.search.producers.RefinementCandidatesProducer.RefinementCardCandidate
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import com.faire.settings.AssignmentValue
import com.faire.settings.BucketedValue
import com.faire.settings.Settings
import com.squareup.wire.GrpcCall
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@ExtendWith(TestMetricsExtension::class)
internal class SearchRefinementCardProductsProducerTest {

    private val searchServiceClient = mockk<SearchServiceClient>(relaxed = true)
    private val settings = mockk<Settings>()
    private val discoverySpeedBundleH127XpResolver = mockk<DiscoverySpeedBundleH127XpResolver>()
    private val producer = SearchRefinementCardProductsProducer(
        searchServiceClient = searchServiceClient,
        discoverySpeedBundleH127XpResolver = discoverySpeedBundleH127XpResolver,
        searchRefinementPlacementFetchResolver = SearchRefinementPlacementFetchResolver(settings = settings),
    )
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true) {
        every { retailerToken } returns Token.generate<TokenType.RETAILER>()
    }

    private fun assertNoSearchRefinementMetricsRecorded() {
        assertThatMetric(SearchRefinementShownCounter).withLabels(STAGE.withAnyValue, PLACEMENT.withAnyValue).recordedNoMetrics()
    }

    private fun candidate(displayText: String, refinementQuery: String): RefinementCardCandidate {
        return RefinementCardCandidate(
            displayText = displayText,
            refinementQuery = refinementQuery,
            kind = NARROWING,
            placement = GRID_END,
        )
    }

    private fun givenSpeedXp(enabled: Boolean) {
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(any<RetailerSessionData>())
        } returns enabled
    }

    private fun givenGridEndSetting(enabled: Boolean) {
        every {
            settings.get(
                any<RetailerSessionData>(),
                SEARCH_GRID_END_REFINEMENT_CARDS_260820,
            )
        } returns enabled
    }

    private fun givenGridEndAssignment(isRecorded: Boolean) {
        every {
            settings.trySelectBuckets(SEARCH_GRID_END_REFINEMENT_CARDS_260820.metadata, any(), any())
        } returns Settings.SelectedBuckets(
            behaviourBucket = BucketedValue(
                bucketName = "control",
                experimentName = "Logged-in retailers NAM",
                owningExperiment = null,
                jsonValue = "false",
                ratioBps = 5_000L,
            ),
            assignmentBucket = if (isRecorded) {
                AssignmentValue(
                    bucketName = "control",
                    experimentName = "Logged-in retailers NAM",
                    skipRecordPreviouslyAssigned = false,
                )
            } else {
                null
            },
            isPretest = false,
        )
    }

    @Test
    fun `returns empty list when refinementCandidates is empty`() {
        val result = producer.produces(
            refinementCandidates = listOf(),
            sessionData = retailerSessionData,
        )

        assertThat(result).isEmpty()
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), any()) }
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), any()) }
        verify(exactly = 0) {
            discoverySpeedBundleH127XpResolver.isWave1Active(any<RetailerSessionData>(), any())
        }
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `returns RefinementCardWithProducts with empty products when all candidates have no products from search`() {
        givenSpeedXp(false)
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } returns ProductSearchTopRelevantProductsRpcResponse(products = listOf())

        val result = producer.produces(
            refinementCandidates = listOf(
                candidate("A", "query-a"),
                candidate("B", "query-b"),
            ),
            sessionData = retailerSessionData,
        )

        assertThat(result).hasSize(2)
        assertThat(result[0].displayText).isEqualTo("A")
        assertThat(result[0].refinementQuery).isEqualTo("query-a")
        assertThat(result[0].products).isEmpty()
        assertThat(result[1].displayText).isEqualTo("B")
        assertThat(result[1].refinementQuery).isEqualTo("query-b")
        assertThat(result[1].products).isEmpty()
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `returns RefinementCardWithProducts when at least 3 candidates have products`() {
        givenSpeedXp(false)
        val productToken1 = Token.generate<TokenType.PRODUCT>()
        val productToken2 = Token.generate<TokenType.PRODUCT>()
        val productToken3 = Token.generate<TokenType.PRODUCT>()
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } answers {
            val request = firstArg<ProductSearchTopRelevantProductsRpcRequest>()
            when (request.query) {
                "query-a" -> ProductSearchTopRelevantProductsRpcResponse(
                    products = listOf(RpcProduct(token = productToken1.id)),
                )
                "query-b" -> ProductSearchTopRelevantProductsRpcResponse(
                    products = listOf(RpcProduct(token = productToken2.id)),
                )
                "query-c" -> ProductSearchTopRelevantProductsRpcResponse(
                    products = listOf(RpcProduct(token = productToken3.id)),
                )
                else -> ProductSearchTopRelevantProductsRpcResponse(products = listOf())
            }
        }

        val result = producer.produces(
            refinementCandidates = listOf(
                candidate("A", "query-a"),
                candidate("B", "query-b"),
                candidate("C", "query-c"),
            ),
            sessionData = retailerSessionData,
        )

        assertThat(result).hasSize(3)
        assertThat(result[0].displayText).isEqualTo("A")
        assertThat(result[0].refinementQuery).isEqualTo("query-a")
        assertThat(result[0].products).containsExactly(productToken1)
        assertThat(result[1].displayText).isEqualTo("B")
        assertThat(result[1].refinementQuery).isEqualTo("query-b")
        assertThat(result[1].products).containsExactly(productToken2)
        assertThat(result[2].displayText).isEqualTo("C")
        assertThat(result[2].refinementQuery).isEqualTo("query-c")
        assertThat(result[2].products).containsExactly(productToken3)
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `returns RefinementCardWithProducts for every candidate including those with no products`() {
        givenSpeedXp(false)
        val productToken = Token.generate<TokenType.PRODUCT>()
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } answers {
            val request = firstArg<ProductSearchTopRelevantProductsRpcRequest>()
            when (request.query) {
                "query-with-products" -> ProductSearchTopRelevantProductsRpcResponse(
                    products = listOf(RpcProduct(token = productToken.id)),
                )
                else -> ProductSearchTopRelevantProductsRpcResponse(products = listOf())
            }
        }

        val result = producer.produces(
            refinementCandidates = listOf(
                candidate("NoProducts", "query-empty"),
                candidate("WithProducts", "query-with-products"),
            ),
            sessionData = retailerSessionData,
        )

        assertThat(result).hasSize(2)
        assertThat(result[0].displayText).isEqualTo("NoProducts")
        assertThat(result[0].refinementQuery).isEqualTo("query-empty")
        assertThat(result[0].products).isEmpty()
        assertThat(result[1].displayText).isEqualTo("WithProducts")
        assertThat(result[1].refinementQuery).isEqualTo("query-with-products")
        assertThat(result[1].products).containsExactly(productToken)
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `skips top relevant product RPCs in treatment when placement is disabled and no assignment would be recorded`() {
        givenSpeedXp(true)
        givenGridEndSetting(false)
        givenGridEndAssignment(isRecorded = false)

        val result = producer.produces(
            refinementCandidates = listOf(
                candidate("A", "query-a"),
                candidate("B", "query-b"),
            ),
            sessionData = retailerSessionData,
        )

        assertThat(result).isEmpty()
        verify(exactly = 0) { searchServiceClient.ProductSearchTopRelevantProducts() }
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), any()) }
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `fetches top relevant products in treatment for a control arm retailer whose placement assignment would be recorded`() {
        givenSpeedXp(true)
        givenGridEndSetting(false)
        givenGridEndAssignment(isRecorded = true)
        val productToken = Token.generate<TokenType.PRODUCT>()
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } returns ProductSearchTopRelevantProductsRpcResponse(
            products = listOf(RpcProduct(token = productToken.id)),
        )

        val result = producer.produces(
            refinementCandidates = listOf(
                candidate("A", "query-a"),
                candidate("B", "query-b"),
            ),
            sessionData = retailerSessionData,
        )

        assertThat(result.map { it.refinementQuery }).containsExactly("query-a", "query-b")
        verify(exactly = 2) { searchServiceClient.ProductSearchTopRelevantProducts() }
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), any()) }
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `fetches top relevant products in treatment when placement setting is enabled`() {
        givenSpeedXp(true)
        givenGridEndSetting(true)
        val productToken = Token.generate<TokenType.PRODUCT>()
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } returns ProductSearchTopRelevantProductsRpcResponse(
            products = listOf(RpcProduct(token = productToken.id)),
        )

        val result = producer.produces(
            refinementCandidates = listOf(candidate("A", "query-a")),
            sessionData = retailerSessionData,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].products).containsExactly(productToken)
        verify(exactly = 1) { searchServiceClient.ProductSearchTopRelevantProducts() }
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `fetches top relevant products in control even when placement setting is disabled`() {
        givenSpeedXp(false)
        givenGridEndSetting(false)
        val productToken = Token.generate<TokenType.PRODUCT>()
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } returns ProductSearchTopRelevantProductsRpcResponse(
            products = listOf(RpcProduct(token = productToken.id)),
        )

        val result = producer.produces(
            refinementCandidates = listOf(candidate("A", "query-a")),
            sessionData = retailerSessionData,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].products).containsExactly(productToken)
        verify(exactly = 1) { searchServiceClient.ProductSearchTopRelevantProducts() }
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `treats null and non-retailer sessions as control without calling settings`() {
        val productToken = Token.generate<TokenType.PRODUCT>()
        val topProductsCall = mockk<GrpcCall<ProductSearchTopRelevantProductsRpcRequest, ProductSearchTopRelevantProductsRpcResponse>>(relaxed = true)
        every { searchServiceClient.ProductSearchTopRelevantProducts() } returns topProductsCall
        every { topProductsCall.executeBlocking(any()) } returns ProductSearchTopRelevantProductsRpcResponse(
            products = listOf(RpcProduct(token = productToken.id)),
        )
        val anonymousSession = mockk<SessionData> {
            every { retailerToken } returns null
        }

        val nullSessionResult = producer.produces(
            refinementCandidates = listOf(candidate("A", "query-a")),
            sessionData = null,
        )
        val anonymousSessionResult = producer.produces(
            refinementCandidates = listOf(candidate("A", "query-a")),
            sessionData = anonymousSession,
        )

        assertThat(nullSessionResult).hasSize(1)
        assertThat(anonymousSessionResult).hasSize(1)
        verify(exactly = 0) { settings.get(any<RetailerSessionData>(), any()) }
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), any()) }
        verify(exactly = 0) {
            discoverySpeedBundleH127XpResolver.isWave1Active(any<RetailerSessionData>(), any())
        }
        assertNoSearchRefinementMetricsRecorded()
    }
}
