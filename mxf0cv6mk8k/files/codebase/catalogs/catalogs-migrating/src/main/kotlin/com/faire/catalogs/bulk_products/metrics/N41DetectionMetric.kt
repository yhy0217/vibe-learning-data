package com.faire.catalogs.bulk_products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Shows how often the bulk upload classifier recognizes an N41 export when it tries the N41 template, and how often
 * it rejects the file, so detector misses can be sized before anyone changes the detection rules. Labelled by result
 * only: brand and document tokens and the header summary belong in the matching log line, never in a label.
 */
object N41DetectionMetric : LongCounterMetric<N41DetectionMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.n41_detection",
        description = "Counts every time the bulk upload classifier tries the N41 template on a file, by result",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.RESULT),
    ),
) {
    enum class Result {
        /** The file matched the N41 headers and passed validation, so it is classified as an N41 export. */
        HIT,

        /** The file did not parse, or no sheet had the N41 header in its top rows. */
        NO_MATCH,

        /** The file matched the N41 headers but its rows failed validation. */
        VALIDATION_FAILED,
    }

    object Labels : MetricLabels<N41DetectionMetric>() {
        val RESULT = enumLabel<Result>(name = "result", description = "Whether the N41 template recognized the file")
    }
}
