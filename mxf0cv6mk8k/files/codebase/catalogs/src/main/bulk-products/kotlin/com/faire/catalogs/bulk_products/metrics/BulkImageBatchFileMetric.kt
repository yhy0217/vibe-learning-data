package com.faire.catalogs.bulk_products.metrics

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

/**
 * Shows how many files brands upload directly to a run's image batch are rejected and why, the counterpart of
 * [BulkImageDownloadMetric] for images that arrive as files rather than URLs.
 */
internal object BulkImageBatchFileMetric :
    LongCounterMetric<BulkImageBatchFileMetric>(
        MetricDefinition(
            name = "faire.brand_bulk_products.image_batch_file",
            description = """
                Counts files uploaded to a bulk import run's image batch, by whether they were saved or why they were
                rejected.
            """.trimIndent(),
            unit = MetricUnit.OCCURRENCE,
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            labels = listOf(Labels.OUTCOME, Labels.REASON),
            sharedLabels = labelsOf(BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS),
        ),
    ),
    BulkImageIngestionLabelScope {
    enum class Outcome {
        SAVED,
        REJECTED,
    }

    object Labels : MetricLabels<BulkImageBatchFileMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "Whether the file was saved or rejected",
        )
        val REASON = enumLabelOptional<BulkImageFailureReason>(
            name = "reason",
            description = "Why the file was rejected; absent for saved files",
        )
    }
}
