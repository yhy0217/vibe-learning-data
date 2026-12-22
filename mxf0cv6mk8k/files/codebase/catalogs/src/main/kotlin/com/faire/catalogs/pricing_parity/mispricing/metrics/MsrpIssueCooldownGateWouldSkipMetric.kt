package com.faire.catalogs.pricing_parity.mispricing.metrics

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object MsrpIssueCooldownGateWouldSkipMetric : LongCounterMetric<MsrpIssueCooldownGateWouldSkipMetric>(
    MetricDefinition(
        name = "faire.catalogs.pricing_parity.msrp_issue_cooldown_gate.would_skip",
        description = "MSRP mispricing issues committed while the cooldown gate is in SHADOW mode that ENFORCE mode " +
            "would have skipped because the brand is blocked for a pricing program the issue feeds. Recorded after " +
            "the insert commits, so plan-only runs, rolled-back transactions and duplicate re-ingests are not counted.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRICING_PARITY,
        labels = listOf(Labels.SOURCE),
    ),
) {
    object Labels : MetricLabels<MsrpIssueCooldownGateWouldSkipMetric>() {
        val SOURCE = enumLabel<ProductUniverseProductOptionPriceSource>("source")
    }
}
