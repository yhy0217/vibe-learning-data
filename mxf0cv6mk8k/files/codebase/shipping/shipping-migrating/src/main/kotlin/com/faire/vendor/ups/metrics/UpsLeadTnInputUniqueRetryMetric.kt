package com.faire.vendor.ups.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts UPS LeadTN input tracking codes uploaded as a retry for the first time within the
 * 3-day cost-finalization window.
 *
 * Subsequent hourly retries for the same tracking code do not increment this metric, which
 * makes it possible to distinguish how many distinct tracking codes are in a bad state from
 * the total volume of retry uploads.
 */
internal object UpsLeadTnInputUniqueRetryMetric :
    LongCounterMetric<UpsLeadTnInputUniqueRetryMetric>(
        MetricDefinition(
            name = "faire.shipping.ups_lead_tn_input_unique_retry",
            description = "Counts UPS LeadTN input tracking codes uploaded as a retry for the " +
                "first time within the 3-day cost-finalization window.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.SHIPPING,
            labels = listOf(),
        ),
    ) {
    fun record(count: Int) {
        if (count > 0) {
            record(count.toLong())
        }
    }
}
