package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.proto.shipping.DtfInvoiceFeedModeEnum.DtfInvoiceFeedMode
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * The per-feed heartbeat for each feed ingestion job run.
 *
 * Every feed records an outcome on every run, whatever its mode, so `notify_no_data` on this metric means the task
 * itself is not running. A skipped feed records [Outcome.SKIPPED_DISABLED]. `mode` is the feed's configured mode for
 * that run, or DTF_INVOICE_FEED_MODE_UNKNOWN when the feed is missing from DTF_CARRIER_INVOICE_FEED_MODES or its mode
 * is not recognized (both skipped), or when its mode could not be read ([Outcome.FAILED]).
 */
internal object DtfInvoiceFeedRunMetric :
    LongCounterMetric<DtfInvoiceFeedRunMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_feed.run",
            description = "Counts DTF carrier invoice feed runs by outcome.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME, Labels.MODE),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        OK,
        LIST_FAILED,
        FAILED,
        SKIPPED_LOCKED,
        SKIPPED_DISABLED,
    }

    object Labels : MetricLabels<DtfInvoiceFeedRunMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
        val MODE = enumLabel<DtfInvoiceFeedMode>("mode")
    }

    fun record(feed: DtfInvoiceFeed, mode: DtfInvoiceFeedMode, outcome: Outcome) {
        increment(
            DtfInvoiceFeedLabelScope.Labels.FEED withValue feed,
            Labels.MODE withValue mode,
            Labels.OUTCOME withValue outcome,
        )
    }
}
