package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * Counts every CSV row a run read, by what the parser did with it.
 *
 * The outcomes partition the rows of a file, so the total is the volume baseline every ratio alert divides by and
 * [Outcome.PARSED] is the healthy share of it.
 *
 * [Outcome.UNATTRIBUTABLE] is a rejected row too: one rejected before its invoice id or tracking code could be read,
 * so it could not be tied to a charge key. Total rejections are therefore [Outcome.REJECTED] plus
 * [Outcome.UNATTRIBUTABLE]. It is counted apart because such a row silently leaves its charge group short instead of
 * discarding it, which is both rare and high-signal.
 *
 * [Outcome.SKIPPED_ACCOUNT_NOT_ALLOWED] is the account-change signal: a sustained non-zero value means the carrier may
 * be billing under an account number that is not on the DDU allowlist, and every charge on those rows is being
 * dropped. It is counted apart from [Outcome.SKIPPED_ACCOUNT_MISSING], which is a malformed row rather than a carrier
 * changing how it bills.
 */
internal object DtfInvoiceRowProcessedMetric :
    LongCounterMetric<DtfInvoiceRowProcessedMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_row.processed",
            description = "Counts DTF carrier invoice CSV rows processed by outcome.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        PARSED,
        REJECTED,
        UNATTRIBUTABLE,
        SKIPPED_NON_SHIPMENT,
        SKIPPED_NO_AMOUNT_DUE,
        SKIPPED_ACCOUNT_MISSING,
        SKIPPED_ACCOUNT_NOT_ALLOWED,
    }

    object Labels : MetricLabels<DtfInvoiceRowProcessedMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }

    fun record(feed: DtfInvoiceFeed, outcome: Outcome, count: Int) {
        recordForFeed(feed, count, Labels.OUTCOME withValue outcome)
    }
}
