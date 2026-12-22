package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * Charges that could not be attributed to a Ship With Faire shipment of the invoicing carrier, so were not stored.
 *
 * This is the metric to keep monitored: the S3 bucket retains 90 days, so a charge that
 * never resolves inside that window is unrecoverable money. A sustained non-zero [Reason.MATCHED_UNEXPECTED_CARRIER]
 * means a provider value is missing from the invoice format's `matchableProviders` and real charges are being dropped. A
 * sustained non-zero [Reason.MATCHED_NON_SWF] means the carrier is invoicing labels bought outside Ship With Faire,
 * such as third-party billing.
 *
 * The reason values are named for what an operator sees rather than for the
 * `DtfInvoiceShipmentResolution.Unresolved` subtype they map from.
 */
internal object DtfInvoiceChargeUnresolvedShipmentMetric :
    LongCounterMetric<DtfInvoiceChargeUnresolvedShipmentMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_charge.unresolved_shipment",
            description = "Counts DTF carrier invoice charges with no usable shipment match, by reason.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.REASON),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Reason {
        NO_MATCHING_SHIPMENT,
        MATCHED_MULTIPLE_SHIPMENTS,
        MATCHED_UNEXPECTED_CARRIER,
        MATCHED_NON_SWF,
    }

    object Labels : MetricLabels<DtfInvoiceChargeUnresolvedShipmentMetric>() {
        val REASON = enumLabel<Reason>("reason")
    }

    fun record(feed: DtfInvoiceFeed, reason: Reason, count: Int) {
        recordForFeed(feed, count, Labels.REASON withValue reason)
    }
}
