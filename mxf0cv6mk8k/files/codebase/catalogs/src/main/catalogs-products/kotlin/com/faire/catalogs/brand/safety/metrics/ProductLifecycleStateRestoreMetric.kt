package com.faire.catalogs.brand.safety.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ProductLifecycleStateRestoreMetric : LongCounterMetric<ProductLifecycleStateRestoreMetric>(
    MetricDefinition(
        name = "faire.catalogs.internal_product_review.lifecycle_restore",
        description = "Counts attempts to restore a product's lifecycle state after an internal product review " +
            "denial is reversed to approved.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.BRAND_SAFETY,
        labels = listOf(
            Labels.RESULT,
        ),
    ),
) {
    enum class Result {
        RESTORED,
        SKIPPED_NOT_UNPUBLISHED,
        FAILED,
    }

    object Labels : MetricLabels<ProductLifecycleStateRestoreMetric>() {
        val RESULT = enumLabel<Result>(
            name = "result",
            description = "Whether the product lifecycle state was restored, skipped because the product was " +
                "no longer unpublished, or failed to update.",
        )
    }
}
