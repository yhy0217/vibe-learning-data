package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShipmentRefundRequestedMetric : LongCounterMetric<ShipmentRefundRequestedMetric>(
    MetricDefinition(
        name = "faire.shipments.ship_with_faire.refund_requested",
        description = "Counts label refund requests sent to EasyPost by refund status",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.PROVIDER,
            Labels.REFUND_STATUS,
        ),
    ),
) {
    object Labels : MetricLabels<ShipmentRefundRequestedMetric>() {
        val PROVIDER = Labels.stringLabel(
            name = "provider",
            description = "Shipping provider name",
        )

        val REFUND_STATUS = Labels.stringLabel(
            name = "refund_status",
            description = "EasyPost refund status, or request_failed when none was returned " +
                "(request error or missing status)",
        )
    }
}
