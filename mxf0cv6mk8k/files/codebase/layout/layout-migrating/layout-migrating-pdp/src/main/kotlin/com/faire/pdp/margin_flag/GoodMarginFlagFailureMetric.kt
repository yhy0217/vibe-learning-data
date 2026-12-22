package com.faire.pdp.margin_flag

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.pdp.margin_flag.GoodMarginFlagFailureMetric.Labels.REASON

/**
 * Counts good margin flags dropped because something failed rather than because the option does not qualify, so a
 * Datadog monitor can alert on a metric instead of on logs. Labelled by reason only: the option token belongs in the
 * warning that goes with a build exception.
 */
internal object GoodMarginFlagFailureMetric : LongCounterMetric<GoodMarginFlagFailureMetric>(
    MetricDefinition(
        name = "faire.pdp.good_margin_flag.failures",
        description = "Counts PDP good margin flags dropped because building them threw or the excluded options " +
            "store threw.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRODUCT_PAGE,
        labels = listOf(REASON),
    ),
) {
    enum class Reason {
        /** Building the flag threw, and the exception was logged. */
        BUILD_EXCEPTION,

        /** Loading the excluded options store threw, so the option could not be checked. */
        EXCLUDED_OPTIONS_UNAVAILABLE,
    }

    fun record(reason: Reason) = increment(REASON withValue reason)

    object Labels : MetricLabels<GoodMarginFlagFailureMetric>() {
        val REASON = enumLabel<Reason>(name = "reason", description = "Why the flag was dropped")
    }
}
