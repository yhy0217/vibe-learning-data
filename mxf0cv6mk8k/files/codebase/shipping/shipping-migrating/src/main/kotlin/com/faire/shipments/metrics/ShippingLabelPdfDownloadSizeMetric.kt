package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Source

internal object ShippingLabelPdfDownloadSizeMetric : LongDistributionMetric<ShippingLabelPdfDownloadSizeMetric>(
    MetricDefinition(
        name = "faire.shipments.shipping_label_pdf.download.size",
        description = "Size of each downloaded shipping label that passed the download cap.",
        unit = MetricUnit.BYTE,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.SOURCE,
            Labels.LAYOUT,
        ),
    ),
) {
    object Labels : MetricLabels<ShippingLabelPdfDownloadSizeMetric>() {
        val SOURCE = enumLabel<Source>(name = "source", description = "How the label was produced")
        val LAYOUT = enumLabel<Layout>(name = "layout", description = "Page layout requested for the PDF")
    }
}
