package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.http.safeExecute
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.producers.api.Batched
import com.faire.producers.api.Collector
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductSearchTopRelevantProductsRpcRequest
import com.faire.proto.data.ProductSearchTopRelevantProductsRpcResponse
import com.faire.proto.data.RefinementKind
import com.faire.proto.data.SearchServiceClient
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.search.producers.RefinementCandidatesProducer.RefinementCardCandidate
import com.faire.search.producers.SearchRefinementCardsProducer.Companion.MAX_REFINEMENT_CANDIDATES
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val REFINEMENT_CARDS_TOP_RELEVANT_BATCH_SIZE = 1

@Singleton
@Dependency(GridEndRefinementCandidatesProducer::class)
internal class SearchRefinementCardProductsProducer @Inject constructor(
    private val searchServiceClient: SearchServiceClient,
    private val discoverySpeedBundleH127XpResolver: DiscoverySpeedBundleH127XpResolver,
    private val searchRefinementPlacementFetchResolver: SearchRefinementPlacementFetchResolver,
) : Producer {

    @Produces
    fun produces(
        @Batched(REFINEMENT_CARDS_TOP_RELEVANT_BATCH_SIZE) @Collector(isMetacollector = true)
        refinementCandidates: List<RefinementCardCandidate>,
        sessionData: SessionData?,
    ): List<RefinementCardWithProducts> {
        if (refinementCandidates.isEmpty()) return listOf()

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val candidatesToFetch = if (
            retailerSessionData != null &&
            discoverySpeedBundleH127XpResolver.isWave1Active(retailerSessionData)
        ) {
            refinementCandidates.filter { candidate ->
                searchRefinementPlacementFetchResolver.shouldFetch(retailerSessionData, candidate.placement)
            }
        } else {
            refinementCandidates
        }
        if (candidatesToFetch.isEmpty()) return listOf()

        return candidatesToFetch.map { candidate ->
            val response = searchServiceClient.ProductSearchTopRelevantProducts().safeExecute(
                // Do not forward the primary search request id to this RPC
                // It will trigger ranking logs that are indistinguishable from primary SearchProductsSduiRpc and seen be duplicates.
                // This ensure the RPC server generates a new request id value.
                ProductSearchTopRelevantProductsRpcRequest(
                    query = candidate.refinementQuery,
                ),
            ) { _, _ ->
                ProductSearchTopRelevantProductsRpcResponse(products = listOf())
            }
            RefinementCardWithProducts(
                displayText = candidate.displayText,
                refinementQuery = candidate.refinementQuery,
                products = response.products.take(MAX_REFINEMENT_CANDIDATES).mapNotNull { it.token?.toToken() },
                kind = candidate.kind,
                placement = candidate.placement,
            )
        }
    }

    data class RefinementCardWithProducts(
        val displayText: String,
        val refinementQuery: String,
        val products: List<Token<TokenType.PRODUCT>>,
        val kind: RefinementKind,
        val placement: RefinementCardPlacement,
    )
}

/**
 * Decides whether a placement's refinement cards are worth fetching for a retailer whose requests may skip them.
 *
 * Exposure to a placement experiment is recorded client-side from a spacer that only renders when the retailer got
 * refinement cards, in both arms. Skipping the fetch for a retailer whose assignment would be recorded drops that
 * exposure from the control arm only, so the fetch is skipped only when the setting is off and no assignment would be
 * recorded (concluded experiment, or retailer outside its audience or traffic).
 */
@Singleton
internal class SearchRefinementPlacementFetchResolver @Inject constructor(
    private val settings: Settings,
) {
    fun shouldFetch(retailerSessionData: RetailerSessionData, placement: RefinementCardPlacement): Boolean {
        val setting = placement.setting
        if (settings.get(retailerSessionData, setting)) return true

        val experimentId = setting.metadata.identifierType.getIdentifier(retailerSessionData)
        return settings.trySelectBuckets(setting.metadata, experimentId)?.assignmentBucket != null
    }
}
