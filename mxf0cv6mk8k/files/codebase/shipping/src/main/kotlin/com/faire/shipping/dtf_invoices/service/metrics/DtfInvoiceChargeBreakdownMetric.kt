package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

internal object DtfInvoiceChargeBreakdownMetric :
    LongCounterMetric<DtfInvoiceChargeBreakdownMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_charge.breakdown",
            description = "Counts accepted DTF carrier invoice charges broken down into duties, taxes and fees, by outcome.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        COMPLETE,
        UNCLASSIFIED,
        LINE_ITEMS_MISMATCH,
        MALFORMED_COMPONENT,
    }

    object Labels : MetricLabels<DtfInvoiceChargeBreakdownMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }

    fun record(feed: DtfInvoiceFeed, outcome: Outcome, count: Int) {
        recordForFeed(feed, count, Labels.OUTCOME withValue outcome)
    }
}
