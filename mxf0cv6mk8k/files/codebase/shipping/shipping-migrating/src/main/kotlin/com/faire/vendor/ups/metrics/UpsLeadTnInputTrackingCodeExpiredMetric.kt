package com.faire.vendor.ups.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

/**
 * Counts UPS LeadTN input tracking codes that exceeded the 3-day cost-finalization deadline
 * without a matching output CSV row, and were marked EXPIRED.
 *
 * A non-zero value here means tracking codes were submitted to UPS SFTP (as retries) but
 * UPS never returned them in any output CSV within the 3-day window. Each increment
 * represents one tracking code that will never have its multi-parcel child cost data
 * resolved.
 */
internal object UpsLeadTnInputTrackingCodeExpiredMetric :
    LongCounterMetric<UpsLeadTnInputTrackingCodeExpiredMetric>(
        MetricDefinition(
            name = "faire.shipping.ups_lead_tn_input_tracking_code_expired",
            description = "Counts UPS LeadTN input tracking codes marked EXPIRED after exceeding " +
                "the 3-day cost-finalization deadline with no matching output CSV row returned by UPS.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.SHIPPING,
            labels = listOf(),
        ),
    )
