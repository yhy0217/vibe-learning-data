package com.faire.layout.search

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SearchMissionEmailCandidateOutcomeMetric :
    LongCounterMetric<SearchMissionEmailCandidateOutcomeMetric>(
        MetricDefinition(
            name = "faire.layout.search_mission_email_candidate.outcome",
            description = "Outcome of computing a search mission email candidate, recorded once per mission.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.SEARCH,
            labels = listOf(Labels.OUTCOME),
        ),
    ) {
    object Labels : MetricLabels<SearchMissionEmailCandidateOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the candidate was written, skipped, or failed to search or write.",
        )
    }

    enum class Outcome {
        CANDIDATE_WRITTEN,
        CANDIDATE_SKIPPED_DUPLICATE,
        CANDIDATE_SKIPPED_EMPTY,
        CANDIDATE_SEARCH_FAILED,
        CANDIDATE_WRITE_FAILED,
    }
}
