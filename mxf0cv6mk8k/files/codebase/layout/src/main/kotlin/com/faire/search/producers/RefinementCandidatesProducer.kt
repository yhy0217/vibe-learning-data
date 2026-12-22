package com.faire.search.producers

import com.faire.core.http.safeExecute
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.GetSearchRefinementSuggestionsRequest
import com.faire.proto.data.GetSearchRefinementSuggestionsResponse
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.RefinementKind
import com.faire.proto.data.RefinementKind.REFINEMENT_KIND_UNKNOWN
import com.faire.proto.data.SearchServiceClient
import com.faire.search.SearchRefinementShownCounter
import com.faire.search.SearchRefinementShownCounter.Labels.PLACEMENT
import com.faire.search.SearchRefinementShownCounter.Labels.STAGE
import com.faire.search.SearchRefinementShownCounter.Stage.NO_REFINEMENTS
import com.faire.search.SearchRefinementShownCounter.Stage.POOR_REFINEMENTS
import com.faire.search.producers.SearchRefinementCardsProducer.Companion.MAX_REFINEMENT_CANDIDATES
import com.faire.search.producers.SearchRefinementCardsProducer.Companion.MIN_REFINEMENT_CARDS
import com.faire.search.queryprocessing.QueryProcessResults

internal abstract class RefinementCandidatesProducer(
    private val placement: RefinementCardPlacement,
    private val searchServiceClient: SearchServiceClient,
) : Producer {

    @Produces
    fun produces(
        processQueryTextResponse: ProcessQueryTextResponse,
        eligibleForSearchRefinement: Boolean,
    ): List<RefinementCardCandidate> {
        if (!eligibleForSearchRefinement) return listOf()

        val queryProcessResults = QueryProcessResults.fromProto(processQueryTextResponse)
        val queryText = (
            queryProcessResults.getAutoCorrectedQueryIfAny()
                ?: processQueryTextResponse.rawQueryText
            )?.trim()
            ?: return listOf()

        val response = searchServiceClient.GetSearchRefinementSuggestions().safeExecute(
            GetSearchRefinementSuggestionsRequest(
                query = queryText,
                requestedKinds = placement.requestedKinds,
            ),
        ) { _, _ ->
            GetSearchRefinementSuggestionsResponse()
        }

        val refinements = response.refinements
        val candidates = refinements.mapNotNull { refinement ->
            val displayText = refinement.displayText ?: return@mapNotNull null
            val refinementQuery = refinement.query ?: return@mapNotNull null
            RefinementCardCandidate(
                displayText = displayText,
                refinementQuery = refinementQuery,
                kind = refinement.refinementKind ?: REFINEMENT_KIND_UNKNOWN,
                placement = placement,
            )
        }.take(MAX_REFINEMENT_CANDIDATES)

        if (candidates.size < MIN_REFINEMENT_CARDS) {
            val stage = if (refinements.size < MIN_REFINEMENT_CARDS) NO_REFINEMENTS else POOR_REFINEMENTS
            SearchRefinementShownCounter.increment(STAGE withValue stage, PLACEMENT withValue placement)
            return listOf()
        }

        return candidates
    }

    data class RefinementCardCandidate(
        val displayText: String,
        val refinementQuery: String,
        val kind: RefinementKind,
        val placement: RefinementCardPlacement,
    )
}
