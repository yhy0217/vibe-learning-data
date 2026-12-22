package com.faire.layout.search

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SearchMissionEmailCandidateSearchRpcsMetric :
    LongDistributionMetric<SearchMissionEmailCandidateSearchRpcsMetric>(
        MetricDefinition(
            name = "faire.layout.search_mission_email_candidate.search_rpcs",
            description = "Number of mission search RPCs issued per search mission email candidate job.",
            unit = MetricUnit.REQUEST,
            productArea = ProductArea.SEARCH,
            labels = listOf(),
        ),
    ) {
    object Labels : MetricLabels<SearchMissionEmailCandidateSearchRpcsMetric>()
}
