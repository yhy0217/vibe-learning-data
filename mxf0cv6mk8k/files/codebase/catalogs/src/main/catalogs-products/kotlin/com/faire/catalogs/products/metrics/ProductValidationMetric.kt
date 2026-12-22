package com.faire.catalogs.products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Labels as SharedLabels

/**
 * Counts ProductManager validation passes by outcome (VALID or INVALID), recorded alongside
 * [ProductValidationErrorMetric] and [ProductValidationBadRequestMetric].
 */
internal object ProductValidationMetric :
    LongCounterMetric<ProductValidationMetric>(
        MetricDefinition(
            name = "faire.catalogs.product_validation",
            description = """
                Counts product validation pass outcomes (VALID or INVALID) across ProductManager create and update passes.
            """.trimIndent(),
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRODUCTS_PLATFORM,
            labels = listOf(Labels.RESULT),
            sharedLabels = labelsOf(
                SharedLabels.OPERATION,
                SharedLabels.VALIDATION_PHASE,
                SharedLabels.LIFECYCLE_STATE,
                SharedLabels.CREATED_WITH,
            ),
        ),
    ),
    ProductValidationLabelScope {
    enum class Result {
        VALID,
        INVALID,
    }

    object Labels : MetricLabels<ProductValidationMetric>() {
        val RESULT = enumLabel<Result>(
            name = "result",
            description = "Mutually exclusive pass-level validation outcome.",
        )
    }
}
