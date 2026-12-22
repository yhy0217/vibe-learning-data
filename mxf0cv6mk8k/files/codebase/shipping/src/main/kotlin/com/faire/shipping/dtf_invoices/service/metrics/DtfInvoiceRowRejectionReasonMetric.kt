package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * Why rejected rows were rejected, which is what separates a carrier format change from ordinary bad data.
 *
 * A row can fail several columns at once, so this counts distinct reasons rather than rows and does not sum to the
 * `REJECTED` outcome of [DtfInvoiceRowProcessedMetric].
 */
internal object DtfInvoiceRowRejectionReasonMetric :
    LongCounterMetric<DtfInvoiceRowRejectionReasonMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_row.rejection_reason",
            description = "Counts distinct rejection reasons across rejected DTF carrier invoice CSV rows.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.REASON),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Reason {
        BLANK,
        INVALID_DATE,
        INVALID_CURRENCY,
        INVALID_AMOUNT,
        INVALID_TRACKING_CODE,
    }

    object Labels : MetricLabels<DtfInvoiceRowRejectionReasonMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }

    fun record(feed: DtfInvoiceFeed, reason: Reason, count: Int) {
        recordForFeed(feed, count, Labels.REASON withValue reason)
    }
}
