package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts each committed low-stock decision that consulted demand, by the demand curve that decided it.
 * Decisions settled before supply mattered (backordered, untracked, unorderable, sold-through continue
 * selling) carry no demand source and are not counted.
 */
internal object LowStockDemandSourceMetric : LongCounterMetric<LowStockDemandSourceMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.low_stock.demand_source",
        description = "Committed option low-stock decisions, tagged by the demand curve that decided them.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.SOURCE),
    ),
) {
    fun record(source: ForecastDemandSource) {
        increment(Labels.SOURCE withValue source)
    }

    object Labels : MetricLabels<LowStockDemandSourceMetric>() {
        val SOURCE = enumLabel<ForecastDemandSource>(
            name = "source",
            description = "FORECAST when an open forecast week decided, FALLBACK_FLAT when the trailing-sales rule decided.",
        )
    }
}
