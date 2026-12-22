package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed
import org.joda.money.CurrencyUnit

internal object DtfInvoiceChargeAmountMetric :
    LongDistributionMetric<DtfInvoiceChargeAmountMetric>(
        MetricDefinition(
            name = "faire.shipping.dtf_invoice_charge.amount",
            description = "The net charge of each accepted DTF carrier invoice charge, in minor units of its " +
                "invoice currency. Recorded per read, so a file kept in the feed prefix adds its charges again " +
                "every run: watch the percentiles and the maximum rather than the count, since a misplaced " +
                "decimal in a carrier file moves them a hundredfold.",
            unit = MetricUnit.CENT,
            productArea = ProductArea.DUTIES,
            labels = listOf(Labels.CURRENCY),
            sharedLabels = labelsOf(DtfInvoiceFeedLabelScope.Labels.FEED),
        ),
    ),
    DtfInvoiceFeedLabelScope {
    object Labels : MetricLabels<DtfInvoiceChargeAmountMetric>() {
        val CURRENCY = stringLabel("currency")
    }

    fun record(feed: DtfInvoiceFeed, invoiceCurrency: CurrencyUnit, netChargeAmountMinor: Long) {
        record(
            netChargeAmountMinor,
            DtfInvoiceFeedLabelScope.Labels.FEED withValue feed,
            Labels.CURRENCY withValue invoiceCurrency.code,
        )
    }
}
