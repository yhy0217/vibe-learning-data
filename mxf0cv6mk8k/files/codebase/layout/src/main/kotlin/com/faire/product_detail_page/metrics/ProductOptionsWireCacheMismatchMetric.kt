package com.faire.product_detail_page.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason

internal object ProductOptionsWireCacheMismatchMetric :
    LongCounterMetric<ProductOptionsWireCacheMismatchMetric>(
        MetricDefinition(
            name = "faire.layout.product_detail_page.product_options_wire_cache_mismatch",
            description = """
                Counts /product-detail-page reads where WireCache product options disagreed with
                CockroachDB nonDeletedOptions, labeled by heal job enqueue outcome and mismatch reason.
            """.trimIndent(),
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRODUCT_PAGE,
            labels = listOf(Labels.OUTCOME, Labels.REASON),
        ),
    ) {
    enum class Outcome {
        HEAL_ENQUEUED,
        HEAL_DEDUPED,
        HEAL_SKIPPED_READ_ONLY,
        HEAL_ENQUEUE_FAILED,
    }

    object Labels : MetricLabels<ProductOptionsWireCacheMismatchMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
        val REASON = enumLabel<MismatchReason>("reason")
    }
}
