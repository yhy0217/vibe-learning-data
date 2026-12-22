package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

object CarrierVendorRequestMetric : LongCounterMetric<CarrierVendorRequestMetric>(
    MetricDefinition(
        name = "faire.shipments.carrier_vendor_request.hit",
        description = "Counts outbound HTTP requests made to shipping carrier/vendor APIs (UPS, FedEx, DHL, " +
            "EasyPost), tagged with the request host, so production traffic hitting a vendor's sandbox/test " +
            "host can be detected.",
        unit = MetricUnit.HIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.TARGET_HOST,
            Labels.HTTP_STATUS_CODE,
        ),
    ),
) {

    object Labels : MetricLabels<CarrierVendorRequestMetric>() {
        val TARGET_HOST = stringLabel("target_host")
        val HTTP_STATUS_CODE = statusCodeLabel("http_status_code")
    }

    fun record(host: String, httpStatusCode: Int) {
        increment(
            Labels.TARGET_HOST withValue host,
            Labels.HTTP_STATUS_CODE withValue httpStatusCode,
        )
    }
}
