package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Tracks option-level inventory-signal recompute *requests* at the publish site, by source.
 *
 * Handled recomputes cannot be labeled with their trigger: [com.faire.core.jobqueue.DebouncerJobHandler]
 * coalesces by design, so an inventory edit and a forecast refresh inside the same debounce window
 * collapse into one recompute and the question has no single answer. Threading a source through the
 * job payload would also change an SQS wire format with messages in flight.
 *
 * Counting here, by option-token count rather than by message, and leaving
 * [RecomputeOptionInventorySignalsMetric] (`faire.catalogs.inventory_signals.option.handle`) alone
 * gives both the per-source request volume and the debounce collapse rate. A 1,000-token forecast
 * batch is 1,000 options, not one message.
 *
 * Recorded after a successful publish and not gated on the forecast killswitch. The gap between
 * [OptionForecastRefreshedParseMetric] `PARSED` and this metric's [Source.FORECAST_REFRESH] is the
 * signature of a killswitch-suppressed publish.
 */
internal object OptionInventorySignalRecomputeRequestMetric :
    LongCounterMetric<OptionInventorySignalRecomputeRequestMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory_signals.option.request",
            description = "Option tokens published onto MaybeRecomputeOptionInventorySignalsJob, tagged " +
                "by the site that published them.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.INVENTORY,
            labels = listOf(Labels.SOURCE),
        ),
    ) {
    fun record(source: Source, optionCount: Int) {
        record(optionCount, Labels.SOURCE withValue source)
    }

    enum class Source {
        FORECAST_REFRESH,
        INVENTORY_UPDATE,
        UNITS_SOLD_SYNC,
    }

    object Labels : MetricLabels<OptionInventorySignalRecomputeRequestMetric>() {
        val SOURCE = enumLabel<Source>(
            name = "source",
            description = "Where the MaybeRecomputeOptionInventorySignalsJob was published: the " +
                "data-science SQS notice, a Hibernate inventory/option POST_UPDATE, or the units-sold " +
                "pre-commit drain.",
        )
    }
}
