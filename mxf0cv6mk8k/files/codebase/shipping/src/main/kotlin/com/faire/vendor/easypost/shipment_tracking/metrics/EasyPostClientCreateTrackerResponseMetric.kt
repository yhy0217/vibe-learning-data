package com.faire.vendor.easypost.shipment_tracking.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.EASYPOST_CLIENT_CREATE_TRACKER_RESPONSE
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.INPUT_CARRIER
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.MetricResponseTypes
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.OUTPUT_CARRIER
import com.faire.vendor.easypost.shipment_tracking.EasyPostShipmentTrackingService.Companion.OUTPUT_TRACKING_RESULT

internal object EasyPostClientCreateTrackerResponseMetric : LongCounterMetric<EasyPostClientCreateTrackerResponseMetric>(
    MetricDefinition(
        name = EASYPOST_CLIENT_CREATE_TRACKER_RESPONSE,
        description = "Counts easypost create tracker response with status",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.INPUT_SHIPMENT_CARRIER,
            Labels.TRACKING_RESULT,
            Labels.OUTPUT_SHIPMENT_CARRIER,
        ),
    ),
) {
    object Labels : MetricLabels<EasyPostClientCreateTrackerResponseMetric>() {
        val INPUT_SHIPMENT_CARRIER = Labels.stringLabel(
            name = INPUT_CARRIER,
            description = "Input shipment carrier name",
        )
        val TRACKING_RESULT = Labels.enumLabel<MetricResponseTypes>(
            name = OUTPUT_TRACKING_RESULT,
            description = "Output tracker creation result",
        )
        val OUTPUT_SHIPMENT_CARRIER = Labels.stringLabel(
            name = OUTPUT_CARRIER,
            description = "Output shipment tracker carrier name",
        )
    }
}
