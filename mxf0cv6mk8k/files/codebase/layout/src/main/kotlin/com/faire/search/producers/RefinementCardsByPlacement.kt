package com.faire.search.producers

import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820
import com.faire.proto.data.RefinementKind
import com.faire.search.producers.SearchRefinementCardsProducer.RefinementCard
import com.faire.settings.definitions.ExperimentSetting

internal enum class RefinementCardPlacement(
    val setting: ExperimentSetting<Boolean, RetailerSessionData>,
    val requestedKinds: List<RefinementKind>,
) {
    GRID_END(
        setting = SEARCH_GRID_END_REFINEMENT_CARDS_260820,
        requestedKinds = listOf(RefinementKind.NARROWING, RefinementKind.LATERAL),
    ),
}

internal data class RefinementCardsByPlacement(
    private val cardsByPlacement: Map<RefinementCardPlacement, List<RefinementCard>>,
) {
    operator fun get(placement: RefinementCardPlacement): List<RefinementCard> {
        return cardsByPlacement[placement].orEmpty()
    }

    fun filterPlacements(predicate: (RefinementCardPlacement) -> Boolean): RefinementCardsByPlacement {
        return RefinementCardsByPlacement(cardsByPlacement.filterKeys(predicate))
    }
}
