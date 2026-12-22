package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout

internal object ShippingLabelPdfOutputSizeMetric : LongDistributionMetric<ShippingLabelPdfOutputSizeMetric>(
    MetricDefinition(
        name = "faire.shipments.shipping_label_pdf.output.size",
        description = "Size of the PDF returned for one shipping label PDF request.",
        unit = MetricUnit.BYTE,
        productArea = ProductArea.SHIPPING,
        labels = listOf(Labels.LAYOUT),
    ),
) {
    object Labels : MetricLabels<ShippingLabelPdfOutputSizeMetric>() {
        val LAYOUT = enumLabel<Layout>(name = "layout", description = "Page layout requested for the PDF")
    }
}
