package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * Counts every charge group a run collapsed, by whether it passed the collapser's checks and became a charge.
 *
 * The outcomes partition the groups with at least one parsed row, so the total is the charge-grain volume baseline
 * and [Outcome.ACCEPTED] is the healthy share of it. An accepted charge is not necessarily stored: resolving it to a
 * shipment and writing it are counted further on, so this is the charge-grain denominator for the unresolved rate. It
 * is recorded whether or not the feed stores costs, which makes it the only charge-grain signal while the feed is
 * PARSE_ONLY.
 */
internal object DtfInvoiceChargeProcessedMetric :
    LongCounterMetric<DtfInvoiceChargeProcessedMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_charge.processed",
            description = "Counts DTF carrier invoice charge groups processed by outcome.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        ACCEPTED,
        DISCARDED,
    }

    object Labels : MetricLabels<DtfInvoiceChargeProcessedMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }

    fun record(feed: DtfInvoiceFeed, outcome: Outcome, count: Int) {
        recordForFeed(feed, count, Labels.OUTCOME withValue outcome)
    }
}
