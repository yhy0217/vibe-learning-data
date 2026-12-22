package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * What the cost writer did with each charge it was handed.
 *
 * [Outcome.INSERTED] is the success denominator every ratio alert on this pipeline divides by.
 * [Outcome.SKIPPED_DUPLICATE_CHARGE] is the expected steady state: the job re-reads each object until it is moved, and
 * every re-read finds the charge it stored last time. [Outcome.SKIPPED_ALREADY_COSTED] is a different charge for a
 * shipment that already has one, such as a correction, re-bill or second parcel, dropped by the first-wins rule.
 * [Outcome.SKIPPED_INCOMPLETE_BREAKDOWN] is a charge not stored because its breakdown is incomplete, such as an
 * unmapped charge code; it is counted on every re-read until the gap is fixed.
 *
 * Both skip outcomes count reads, not distinct charges: a kept object is re-read every run, so the same re-bill adds to
 * [Outcome.SKIPPED_ALREADY_COSTED] once per run until the object leaves its feed prefix. Alert on it being non-zero,
 * not on a count.
 *
 * Nothing is recorded while a feed is PARSE_ONLY or SKIPPED, so the absence of this metric MUST NOT be read as a
 * failure.
 */
internal object DtfInvoiceCostWrittenMetric :
    LongCounterMetric<DtfInvoiceCostWrittenMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_cost.written",
            description = "Counts DTF carrier invoice charges by what the cost writer did with them.",
            unit = MetricUnit.EVENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.OUTCOME),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    enum class Outcome {
        INSERTED,
        SKIPPED_DUPLICATE_CHARGE,
        SKIPPED_ALREADY_COSTED,
        SKIPPED_INCOMPLETE_BREAKDOWN,
    }

    object Labels : MetricLabels<DtfInvoiceCostWrittenMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }

    fun record(feed: DtfInvoiceFeed, outcome: Outcome, count: Int) {
        recordForFeed(feed, count, Labels.OUTCOME withValue outcome)
    }
}
