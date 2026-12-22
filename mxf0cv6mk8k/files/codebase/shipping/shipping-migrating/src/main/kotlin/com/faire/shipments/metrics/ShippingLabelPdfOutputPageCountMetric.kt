package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout

internal object ShippingLabelPdfOutputPageCountMetric :
    LongDistributionMetric<ShippingLabelPdfOutputPageCountMetric>(
        MetricDefinition(
            name = "faire.shipments.shipping_label_pdf.output.page_count",
            description = "Number of pages in the PDF returned for one shipping label PDF request.",
            unit = MetricUnit.PAGE,
            productArea = ProductArea.SHIPPING,
            labels = listOf(Labels.LAYOUT),
        ),
    ) {
    object Labels : MetricLabels<ShippingLabelPdfOutputPageCountMetric>() {
        val LAYOUT = enumLabel<Layout>(name = "layout", description = "Page layout requested for the PDF")
    }
}
