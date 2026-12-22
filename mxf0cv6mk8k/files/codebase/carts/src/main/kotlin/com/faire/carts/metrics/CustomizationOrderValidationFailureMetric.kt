package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CustomizationOrderValidationFailureMetric :
    LongCounterMetric<CustomizationOrderValidationFailureMetric>(
        MetricDefinition(
            name = "faire.customization.order_validation.failure",
            description = "Counts carts rejected at order validation by a product customization rule.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
            labels = listOf(
                Labels.FAILURE_REASON,
                Labels.IS_BRAND_INVOICE,
            ),
        ),
    ) {
    enum class FailureReason {
        CUSTOMIZATION_INACTIVE,
        REQUIRED_CUSTOMIZATION_MISSING,
    }

    object Labels : MetricLabels<CustomizationOrderValidationFailureMetric>() {
        val FAILURE_REASON = enumLabel<FailureReason>("failure_reason")
        val IS_BRAND_INVOICE = booleanLabel("is_brand_invoice")
    }
}
