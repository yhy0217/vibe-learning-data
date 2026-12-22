package com.faire.search

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object LayoutSDUISearchPageUnresolvedMissionMetric :
    LongCounterMetric<LayoutSDUISearchPageUnresolvedMissionMetric>(
        MetricDefinition(
            name = "faire.layout_sdui_search_page.unresolved_mission.count",
            description = "Number of search page requests whose mission token could not be resolved",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.LAYOUT_SERVICE,
        ),
    )
