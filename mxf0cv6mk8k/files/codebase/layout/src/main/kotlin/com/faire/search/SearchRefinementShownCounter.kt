package com.faire.search

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.search.producers.RefinementCardPlacement

internal object SearchRefinementShownCounter : LongCounterMetric<SearchRefinementShownCounter>(
    MetricDefinition(
        name = "faire.layout_sdui_search_page.refinement_shown.count",
        description = "Counter for search refinement cards enrichment pipeline",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SEARCH_SUGGESTIONS,
        labels = listOf(Labels.STAGE, Labels.PLACEMENT),
    ),
) {
    object Labels : MetricLabels<SearchRefinementShownCounter>() {
        val STAGE = enumLabelOptional<Stage>(
            name = "stage",
            description = "The stage at which refinement was or was not shown",
        )
        val PLACEMENT = enumLabel<RefinementCardPlacement>(
            name = "placement",
            description = "The placement the refinement cards were fetched for",
        )
    }

    enum class Stage {
        NO_REFINEMENTS,
        POOR_REFINEMENTS,
        NO_PRODUCTS,
        DEDUPLICATED,
        SUCCESS,
    }
}
