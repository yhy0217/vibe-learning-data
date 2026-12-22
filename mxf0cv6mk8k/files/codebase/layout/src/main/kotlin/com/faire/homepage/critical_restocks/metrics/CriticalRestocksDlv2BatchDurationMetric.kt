package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksDlv2BatchDurationMetric :
    LongDistributionMetric<CriticalRestocksDlv2BatchDurationMetric>(
        MetricDefinition(
            name = "faire.layout.critical_restocks.dlv2.batch.duration",
            description = "Time one inference batch of the homepage Critical Restocks DLV2 scoring took. The batches " +
                "run in parallel, so comparing this with faire.layout.critical_restocks.dlv2.duration shows whether " +
                "the slowest batch or the setup before inference drives the scoring latency.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
            labels = listOf(),
        ),
    )
