package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed
import com.faire.shipping.dtf_invoices.service.DtfInvoiceRetainedReason

/**
 * Counts the unprocessed objects a feed's run read, by what the run did with each one.
 *
 * The outcomes partition that set: every unprocessed object is read and then [Outcome.PROCESSED] (costs written and
 * moved under the feed's `processed/` prefix), [Outcome.MOVED_TO_FAILED] (unresolved charges given up on after the
 * retry window and moved under `failed/`), [Outcome.RETAINED] (left in place for the [DtfInvoiceRetainedReason] in its
 * `reason` label, which no other outcome sets), or [Outcome.MOVE_FAILED] (costs written but the move failed). The
 * total across outcomes is therefore the feed-falloff signal.
 *
 * Objects moved under `processed/` or `failed/` are excluded from the listing. [Outcome.RETAINED] objects are counted
 * again on every run until they are moved or expire from the bucket, so a sustained count is a standing backlog.
 */
internal object DtfInvoiceObjectListedMetric :
    LongCounterMetric<DtfInvoiceObjectListedMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_object.listed",
            description = "Counts unprocessed DTF carrier invoice objects read per run by outcome.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME, Labels.REASON),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        PROCESSED,
        MOVED_TO_FAILED,
        RETAINED,
        MOVE_FAILED,
    }

    object Labels : MetricLabels<DtfInvoiceObjectListedMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
        val REASON = enumLabelOptional<DtfInvoiceRetainedReason>("reason")
    }

    fun record(feed: DtfInvoiceFeed, outcome: Outcome, count: Int, reason: DtfInvoiceRetainedReason? = null) {
        recordForFeed(feed, count, Labels.OUTCOME withValue outcome, Labels.REASON withValue reason)
    }
}
