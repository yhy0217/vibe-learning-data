package com.faire.catalogs.products.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit
import com.faire.catalogs.products.metrics.ProductValidationLabelScope.Labels as SharedLabels

/**
 * Counts failed ProductManager validation passes that encountered at least one BadRequestException.
 *
 * A bad request means a user, integration, or other caller sent an invalid request (for example, `null` for a
 * non-null value) rather than failing a domain product validation rule.
 */
internal object ProductValidationBadRequestMetric :
    LongCounterMetric<ProductValidationBadRequestMetric>(
        MetricDefinition(
            name = "faire.catalogs.product_validation.bad_request",
            description = """
                Counts failed ProductManager validation passes that encountered at least one BadRequestException
                (an invalid request from a user, integration, etc., such as null for a non-null value, rather than a
                domain validation failure).
            """.trimIndent(),
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRODUCTS_PLATFORM,
            sharedLabels = labelsOf(
                SharedLabels.OPERATION,
                SharedLabels.VALIDATION_PHASE,
                SharedLabels.LIFECYCLE_STATE,
                SharedLabels.CREATED_WITH,
            ),
        ),
    ),
    ProductValidationLabelScope
