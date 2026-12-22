package com.faire.catalogs.products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.product.exceptions.ProductValidationException
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Labels as SharedLabels

/**
 * Counts distinct [ProductValidationException.Type] values observed per failed ProductManager validation pass.
 */
internal object ProductValidationErrorMetric :
    LongCounterMetric<ProductValidationErrorMetric>(
        MetricDefinition(
            name = "faire.catalogs.product_validation.error",
            description = """
                Counts distinct ProductValidationException types observed per failed ProductManager validation pass.
            """.trimIndent(),
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRODUCTS_PLATFORM,
            labels = listOf(Labels.ERROR_TYPE),
            sharedLabels = labelsOf(
                SharedLabels.OPERATION,
                SharedLabels.VALIDATION_PHASE,
                SharedLabels.LIFECYCLE_STATE,
                SharedLabels.CREATED_WITH,
            ),
        ),
    ),
    ProductValidationLabelScope {
    object Labels : MetricLabels<ProductValidationErrorMetric>() {
        val ERROR_TYPE = enumLabel<ProductValidationException.Type>(
            name = "error_type",
            description = "Distinct ProductValidationException.Type observed in the failed validation pass.",
        )
    }
}
