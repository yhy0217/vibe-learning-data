package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Tracks why a forecast days-of-supply shadow comparison was or was not built.
 *
 * [com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder.build] can return
 * null at five gates, and the only caller drops that null without logging. An empty
 * `inventory_daysofsupply_shadow` stream therefore has five indistinguishable causes. Every path
 * through `build` is counted here, [Decision.EMITTED] included, so the emit *rate* is visible and
 * an alert does not have to guess how many options a healthy pass considers.
 *
 * [Decision.EMITTED] means a record was built and returned to the caller. Delivery to Firehose
 * happens after that return and can still throw; this counter is not a delivery count.
 */
internal object ForecastShadowEligibilityMetric : LongCounterMetric<ForecastShadowEligibilityMetric>(
    MetricDefinition(
        name = "faire.catalogs.inventory_signals.forecast_shadow.eligibility",
        description = "Forecast days-of-supply shadow comparison attempts, tagged by the gate that " +
            "rejected the option or by EMITTED when a record was built.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.INVENTORY,
        labels = listOf(Labels.DECISION),
    ),
) {
    fun record(decision: Decision) {
        increment(Labels.DECISION withValue decision)
    }

    enum class Decision {
        KILLSWITCH_OFF,
        NOT_ORDERABLE,
        INVENTORY_NOT_TRACKED,
        CONTINUE_SELLING,
        NOT_SAMPLED,
        EMITTED,
    }

    object Labels : MetricLabels<ForecastShadowEligibilityMetric>() {
        val DECISION = enumLabel<Decision>(
            name = "decision",
            description = "The gate that rejected the option, or EMITTED when a record was built and " +
                "returned. EMITTED is not a Firehose delivery count.",
        )
    }
}
