package com.faire.catalogs.bulk_products.metrics

import com.faire.catalogs.bulk_products.images.UnassignedPhotoReason
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Lets a dashboard show how often, and why, bulk upload photos reach no product, so the matching rules can be tuned
 * against real misses. Labelled by reason only: brands, tokens and file names belong in logs, never in a label.
 */
object BulkImageUnassignedMetric : LongCounterMetric<BulkImageUnassignedMetric>(
    MetricDefinition(
        name = "faire.brand_bulk_products.image_unassigned",
        description = "Counts every bulk upload photo the pass photo planner leaves unassigned, by reason",
        unit = MetricUnit.OCCURRENCE,
        productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        labels = listOf(Labels.REASON),
    ),
) {
    object Labels : MetricLabels<BulkImageUnassignedMetric>() {
        val REASON = enumLabel<UnassignedPhotoReason>(name = "reason", description = "Why the photo reached no product")
    }
}
