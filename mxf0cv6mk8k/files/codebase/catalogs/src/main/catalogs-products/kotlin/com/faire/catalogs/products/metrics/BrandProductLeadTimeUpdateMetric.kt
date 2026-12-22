package com.faire.catalogs.products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandProductLeadTimeUpdateMetric : LongCounterMetric<BrandProductLeadTimeUpdateMetric>(
    MetricDefinition(
        name = "faire.catalogs.custom_lead_time.product_update",
        description = "Counts lead-time-config update attempts split by active customizations " +
            "and the lead-time validation result (validation outcome, not a committed-update count).",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
        labels = listOf(
            Labels.HAS_ACTIVE_CUSTOMIZATIONS,
            Labels.RESULT,
        ),
    ),
) {
    enum class Result {
        PASSED_VALIDATION,
        REJECTED_NO_ACTIVE_CUSTOMIZATIONS,
        REJECTED_INVALID_BOUNDS,
    }

    object Labels : MetricLabels<BrandProductLeadTimeUpdateMetric>() {
        val HAS_ACTIVE_CUSTOMIZATIONS = booleanLabel(
            name = "has_active_customizations",
            description = "Whether the product has active customizations (is eligible for a custom lead time).",
        )
        val RESULT = enumLabel<Result>(
            name = "result",
            description = "Outcome of validating the lead-time config update (passed validation is not a commit guarantee).",
        )
    }
}
