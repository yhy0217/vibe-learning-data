package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * Counts what happened to each object this run actually read.
 *
 * [Outcome.SUCCESS] is the only healthy outcome: the object parsed *and* its costs were either written or skipped
 * because the feed is PARSE_ONLY. Every other value is an object whose charges were lost for this run, so
 * the failure rate is the rest of the total and stays correct as failure modes are added.
 *
 * [Outcome.UNRECOGNIZED_LAYOUT] is the whole-file format signal — the mode where everything else looks healthy and
 * zero charges parse. [Outcome.PERSIST_FAILED] means the object parsed cleanly but the CockroachDB write threw. One
 * counter per grain means one outcome per object, so it takes precedence: an object that parsed and then failed to
 * persist is not a success.
 */
internal object DtfInvoiceObjectProcessedMetric :
    LongCounterMetric<DtfInvoiceObjectProcessedMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_object.processed",
            description = "Counts DTF carrier invoice objects processed by outcome.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        SUCCESS,
        UNRECOGNIZED_LAYOUT,
        FETCH_FAILED,
        PARSE_FAILED,
        PERSIST_FAILED,
    }

    object Labels : MetricLabels<DtfInvoiceObjectProcessedMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }

    fun record(feed: DtfInvoiceFeed, outcome: Outcome) {
        increment(
            DtfInvoiceFeedLabelScope.Labels.FEED withValue feed,
            Labels.OUTCOME withValue outcome,
        )
    }
}
