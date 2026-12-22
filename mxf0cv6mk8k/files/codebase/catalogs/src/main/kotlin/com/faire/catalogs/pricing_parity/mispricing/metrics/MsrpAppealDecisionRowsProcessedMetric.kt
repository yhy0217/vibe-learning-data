package com.faire.catalogs.pricing_parity.mispricing.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

internal object MsrpAppealDecisionRowsProcessedMetric :
    LongDistributionMetric<MsrpAppealDecisionRowsProcessedMetric>(
        MetricDefinition(
            name = "faire.catalogs.pricing_parity.appeal_decision.rows_processed",
            description = "Mispricing issue rows transitioned by one brand-wide MSRP appeal decision (rejected plus " +
                "reopened), so the admin submit endpoint's latency can be correlated with brand size.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.PRICING_PARITY,
        ),
    )
