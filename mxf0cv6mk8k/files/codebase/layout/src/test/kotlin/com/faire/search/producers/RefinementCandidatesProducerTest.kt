package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.proto.data.GetSearchRefinementSuggestionsRequest
import com.faire.proto.data.GetSearchRefinementSuggestionsResponse
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.QueryTransformationResult
import com.faire.proto.data.QueryTransformationResult.QueryTransformationType
import com.faire.proto.data.Refinement
import com.faire.proto.data.RefinementKind.LATERAL
import com.faire.proto.data.RefinementKind.NARROWING
import com.faire.proto.data.RefinementKind.REFINEMENT_KIND_UNKNOWN
import com.faire.proto.data.SearchServiceClient
import com.faire.proto.languages.Language
import com.faire.search.SearchRefinementShownCounter
import com.faire.search.SearchRefinementShownCounter.Labels.PLACEMENT
import com.faire.search.SearchRefinementShownCounter.Labels.STAGE
import com.faire.search.SearchRefinementShownCounter.Stage.DEDUPLICATED
import com.faire.search.SearchRefinementShownCounter.Stage.NO_PRODUCTS
import com.faire.search.SearchRefinementShownCounter.Stage.NO_REFINEMENTS
import com.faire.search.SearchRefinementShownCounter.Stage.POOR_REFINEMENTS
import com.faire.search.SearchRefinementShownCounter.Stage.SUCCESS
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import com.squareup.wire.GrpcCall
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@ExtendWith(TestMetricsExtension::class)
internal class RefinementCandidatesProducerTest {

    private val searchServiceClient = mockk<SearchServiceClient>(relaxed = true)
    private val producer = GridEndRefinementCandidatesProducer(searchServiceClient = searchServiceClient)

    private fun assertNoSearchRefinementMetricsRecorded() {
        assertThatMetric(SearchRefinementShownCounter).withLabels(STAGE.withAnyValue, PLACEMENT.withAnyValue).recordedNoMetrics()
    }

    private fun minimalProcessQueryTextResponse(query: String = "test"): ProcessQueryTextResponse =
        ProcessQueryTextResponse(
            rawQueryText = query,
            rawQueryLanguage = Language.ENG.name,
            processedQueryTexts = ProcessedQueryTexts(
                trimSpaceQuery = query,
                englishQuery = query,
                normalizedQuery = query,
                normalizedRequestQuery = query,
                normalizedUnaccentedRequestQuery = query,
            ),
        )

    @Test
    fun `returns empty list when eligibleForSearchRefinement is false`() {
        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = false,
        )

        assertThat(result).isEmpty()
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `returns empty list and increments NO_REFINEMENTS when the refinements RPC fails`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } throws RuntimeException("search service is down")

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result).isEmpty()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue NO_REFINEMENTS)
            .hasCountOf(1)
    }

    @Test
    fun `returns empty list and increments NO_REFINEMENTS when API returns no refinements`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } returns GetSearchRefinementSuggestionsResponse(refinements = listOf())

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result).isEmpty()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue NO_REFINEMENTS)
            .hasCountOf(1)
        listOf(POOR_REFINEMENTS, NO_PRODUCTS, DEDUPLICATED, SUCCESS).forEach { stage ->
            assertThatMetric(SearchRefinementShownCounter).withLabels(PLACEMENT withValue GRID_END, STAGE withValue stage).recordedNoMetrics()
        }
    }

    @Test
    fun `returns empty list and increments NO_REFINEMENTS when API returns fewer than 3 refinements`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } returns GetSearchRefinementSuggestionsResponse(
            refinements = listOf(
                Refinement(displayText = "A", query = "a"),
                Refinement(displayText = "B", query = "b"),
            ),
        )

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result).isEmpty()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue NO_REFINEMENTS)
            .hasCountOf(1)
        listOf(POOR_REFINEMENTS, NO_PRODUCTS, DEDUPLICATED, SUCCESS).forEach { stage ->
            assertThatMetric(SearchRefinementShownCounter).withLabels(PLACEMENT withValue GRID_END, STAGE withValue stage).recordedNoMetrics()
        }
    }

    @Test
    fun `returns empty list and increments POOR_REFINEMENTS when fewer than 3 valid candidates after mapping`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } returns GetSearchRefinementSuggestionsResponse(
            refinements = listOf(
                Refinement(displayText = "A", query = "a"),
                Refinement(displayText = "B", query = "b"),
                Refinement(displayText = null, query = "c"),
            ),
        )

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result).isEmpty()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue POOR_REFINEMENTS)
            .hasCountOf(1)
        listOf(NO_REFINEMENTS, NO_PRODUCTS, DEDUPLICATED, SUCCESS).forEach { stage ->
            assertThatMetric(SearchRefinementShownCounter).withLabels(PLACEMENT withValue GRID_END, STAGE withValue stage).recordedNoMetrics()
        }
    }

    @Test
    fun `returns candidates when 3 or more valid refinements`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        var capturedRequest: GetSearchRefinementSuggestionsRequest? = null
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } answers {
            capturedRequest = firstArg()
            GetSearchRefinementSuggestionsResponse(
                refinements = listOf(
                    Refinement(displayText = "A", query = "a"),
                    Refinement(displayText = "B", query = "b"),
                    Refinement(displayText = "C", query = "c"),
                ),
            )
        }

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result).hasSize(3)
        assertThat(result.map { it.displayText }).containsExactly("A", "B", "C")
        assertThat(result.map { it.refinementQuery }).containsExactly("a", "b", "c")
        assertNoSearchRefinementMetricsRecorded()

        assertThat(capturedRequest!!.query).isEqualTo("candles")
    }

    @ParameterizedTest
    @EnumSource(RefinementCardPlacement::class)
    fun `requests the placement's kinds and tags candidates with the placement`(placement: RefinementCardPlacement) {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        var capturedRequest: GetSearchRefinementSuggestionsRequest? = null
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } answers {
            capturedRequest = firstArg()
            GetSearchRefinementSuggestionsResponse(
                refinements = listOf(
                    Refinement(displayText = "A", query = "a"),
                    Refinement(displayText = "B", query = "b"),
                    Refinement(displayText = "C", query = "c"),
                ),
            )
        }

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(capturedRequest!!.requestedKinds).isEqualTo(placement.requestedKinds)
        assertThat(result.map { it.placement }).containsOnly(placement)
    }

    @Test
    fun `carries the refinement kind from the response onto each candidate`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } returns GetSearchRefinementSuggestionsResponse(
            refinements = listOf(
                Refinement(displayText = "A", query = "a", refinementKind = NARROWING),
                Refinement(displayText = "B", query = "b", refinementKind = LATERAL),
                Refinement(displayText = "C", query = "c", refinementKind = NARROWING),
            ),
        )

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result.map { it.kind }).containsExactly(NARROWING, LATERAL, NARROWING)
    }

    @Test
    fun `falls back to an unknown kind when the response omits it`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } returns GetSearchRefinementSuggestionsResponse(
            refinements = listOf(
                Refinement(displayText = "A", query = "a"),
                Refinement(displayText = "B", query = "b"),
                Refinement(displayText = "C", query = "c"),
            ),
        )

        val result = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            eligibleForSearchRefinement = true,
        )

        assertThat(result.map { it.kind }).containsOnly(REFINEMENT_KIND_UNKNOWN)
    }

    @Test
    fun `uses spell corrected query when SPELL_CHECK transformation is present`() {
        val refinementCall = mockk<GrpcCall<GetSearchRefinementSuggestionsRequest, GetSearchRefinementSuggestionsResponse>>(relaxed = true)
        var capturedRequest: GetSearchRefinementSuggestionsRequest? = null
        every { searchServiceClient.GetSearchRefinementSuggestions() } returns refinementCall
        every { refinementCall.executeBlocking(any()) } answers {
            capturedRequest = firstArg()
            GetSearchRefinementSuggestionsResponse(
                refinements = listOf(
                    Refinement(displayText = "A", query = "a"),
                    Refinement(displayText = "B", query = "b"),
                    Refinement(displayText = "C", query = "c"),
                ),
            )
        }

        val spellCheckedResponse = ProcessQueryTextResponse(
            rawQueryText = "shos",
            rawQueryLanguage = Language.ENG.name,
            processedQueryTexts = ProcessedQueryTexts(
                trimSpaceQuery = "shoes",
                englishQuery = "shoes",
                normalizedQuery = "shoes",
                normalizedRequestQuery = "shos",
                normalizedUnaccentedRequestQuery = "shos",
            ),
            queryTransformationResults = listOf(
                QueryTransformationResult(
                    queryTransformationType = QueryTransformationType.SPELL_CHECK,
                    queryText = "shoes",
                    language = Language.ENG.name,
                ),
            ),
        )

        val result = producer.produces(
            processQueryTextResponse = spellCheckedResponse,
            eligibleForSearchRefinement = true,
        )

        assertThat(result).hasSize(3)
        assertThat(capturedRequest!!.query).isEqualTo("shoes")
    }
}
