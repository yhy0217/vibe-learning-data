package com.faire.shipping.dtf_invoices.service.metrics

import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricLabel
import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

/**
 * The `feed` dimension every DTF carrier invoice ingestion metric carries.
 *
 * Feeds are the only bounded dimension shared across the whole pipeline, so every signal can be sliced per carrier
 * without coupling the metrics into one group. Everything narrower — S3 key, tracking code, account number, column
 * name — stays in structured logs.
 */
internal interface DtfInvoiceFeedLabelScope : MetricLabelScope {
    object Labels : MetricLabels<DtfInvoiceFeedLabelScope>() {
        val FEED = enumLabel<DtfInvoiceFeed>("feed")
    }
}

internal fun <M> M.recordForFeed(feed: DtfInvoiceFeed, count: Int, vararg labels: MetricLabel<in M, *>)
    where M : LongCounterMetric<M>, M : DtfInvoiceFeedLabelScope {
    if (count > 0) {
        record(count, DtfInvoiceFeedLabelScope.Labels.FEED withValue feed, *labels)
    }
}
