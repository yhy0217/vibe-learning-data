package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * Why discarded charge groups were discarded.
 *
 * Rows sharing a `(carrierInvoiceId, trackingCode)` key are expected to agree on currency, invoice date and account
 * number; a group that does not is discarded rather than resolved first-row-wins. A group can fail several checks at
 * once, so this counts distinct reasons rather than groups and does not sum to the `DISCARDED` outcome of
 * [DtfInvoiceChargeProcessedMetric].
 */
internal object DtfInvoiceChargeDiscardReasonMetric :
    LongCounterMetric<DtfInvoiceChargeDiscardReasonMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_charge.discard_reason",
            description = "Counts distinct discard reasons across discarded DTF carrier invoice charge groups.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.REASON),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Reason {
        BAD_INVOICE_DATA,
        MIXED_CURRENCY,
        MIXED_INVOICE_DATE,
        MIXED_ACCOUNT_NUMBER,
        AMOUNT_OVERFLOW,
    }

    object Labels : MetricLabels<DtfInvoiceChargeDiscardReasonMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }

    fun record(feed: DtfInvoiceFeed, reason: Reason, count: Int) {
        recordForFeed(feed, count, Labels.REASON withValue reason)
    }
}
