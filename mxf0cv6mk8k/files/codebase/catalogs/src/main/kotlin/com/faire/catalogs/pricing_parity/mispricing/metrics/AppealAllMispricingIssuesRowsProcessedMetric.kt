package com.faire.catalogs.pricing_parity.mispricing.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object AppealAllMispricingIssuesRowsProcessedMetric :
    LongDistributionMetric<AppealAllMispricingIssuesRowsProcessedMetric>(
        MetricDefinition(
            name = "faire.catalogs.pricing_parity.appeal_all.rows_processed",
            description = "Egregious mispricing issue rows appealed by one successful appeal-all request, so the " +
                "endpoint's latency can be correlated with brand size.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.PRICING_PARITY,
        ),
    )
