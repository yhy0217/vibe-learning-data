package com.faire.catalogs.bulk_products.metrics

import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels

/**
 * Labels shared by every bulk image ingestion metric, so match, download and image-batch counts can be split the same
 * way: by the brand's core-improvements experiment arm and, where a matcher pass is involved, by whether it was a
 * dry run.
 */
internal interface BulkImageIngestionLabelScope : MetricLabelScope {
    object Labels : MetricLabels<BulkImageIngestionLabelScope>() {
        val CORE_IMPROVEMENTS = booleanLabel(
            name = "core_improvements",
            description = "Whether ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008 is on for the brand",
        )

        val DRY_RUN = booleanLabel(
            name = "dry_run",
            description = "Whether the image was handled by a dry run, which validates images without persisting them",
        )
    }
}
