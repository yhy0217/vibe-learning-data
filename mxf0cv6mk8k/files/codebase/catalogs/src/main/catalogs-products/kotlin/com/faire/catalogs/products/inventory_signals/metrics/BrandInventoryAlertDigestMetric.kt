package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandInventoryAlertDigestMetric :
    LongCounterMetric<BrandInventoryAlertDigestMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory_alerts.digest.run",
            description = "Brand inventory alert digest runs, tagged by outcome.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.INVENTORY,
            labels = listOf(Labels.OUTCOME),
        ),
    ) {
    fun record(outcome: Outcome) {
        increment(Labels.OUTCOME withValue outcome)
    }

    enum class Outcome {
        SENT,
        CONTROL,
        DELIVERY_DISABLED,
        ALL_SUPPRESSED,
        NO_EVENT,
        DEFERRED,
        EMPTY,
        DISABLED,
    }

    object Labels : MetricLabels<BrandInventoryAlertDigestMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "How the digest run ended.",
        )
    }
}
