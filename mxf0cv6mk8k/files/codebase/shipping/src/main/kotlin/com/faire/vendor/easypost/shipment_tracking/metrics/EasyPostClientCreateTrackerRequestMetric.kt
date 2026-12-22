package com.faire.vendor.easypost.shipment_tracking.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.EASYPOST_CLIENT_CREATE_TRACKER_REQUEST
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.INPUT_CARRIER

internal object EasyPostClientCreateTrackerRequestMetric : LongCounterMetric<EasyPostClientCreateTrackerRequestMetric>(
    MetricDefinition(
        name = EASYPOST_CLIENT_CREATE_TRACKER_REQUEST,
        description = "Counts easypost create tracker request",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.SHIPMENT_CARRIER,
        ),
    ),
) {
    object Labels : MetricLabels<EasyPostClientCreateTrackerRequestMetric>() {
        val SHIPMENT_CARRIER = Labels.stringLabel(
            name = INPUT_CARRIER,
            description = "Input shipment carrier name",
        )
    }
}
