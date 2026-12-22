package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Outcome
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Source

/**
 * Time to download and convert one label, emitted alongside [ShippingLabelPdfConversionMetric].
 */
internal object ShippingLabelPdfConversionDurationMetric :
    LongDistributionMetric<ShippingLabelPdfConversionDurationMetric>(
        MetricDefinition(
            name = "faire.shipments.shipping_label_pdf.conversion.duration",
            description = "Time to download and convert one shipping label to PDF.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.SHIPPING,
            labels = listOf(
                Labels.SOURCE,
                Labels.OUTCOME,
                Labels.LAYOUT,
            ),
        ),
    ) {
    object Labels : MetricLabels<ShippingLabelPdfConversionDurationMetric>() {
        val SOURCE = enumLabel<Source>(name = "source", description = "How the label was produced")
        val OUTCOME = enumLabel<Outcome>(name = "outcome", description = "Whether the conversion succeeded")
        val LAYOUT = enumLabel<Layout>(name = "layout", description = "Page layout requested for the PDF")
    }
}
