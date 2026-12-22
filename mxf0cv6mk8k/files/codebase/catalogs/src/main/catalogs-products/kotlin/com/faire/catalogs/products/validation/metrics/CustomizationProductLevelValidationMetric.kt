package com.faire.catalogs.products.validation.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.product.exceptions.ProductValidationException.Type

internal object CustomizationProductLevelValidationMetric :
    LongCounterMetric<CustomizationProductLevelValidationMetric>(
        MetricDefinition(
            name = "faire.customization.product_write.product_validation",
            description = "Counts brand product writes rejected by a customization rule that applies to the whole " +
                "product rather than to a single customization field, by the rule that rejected them.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
            labels = listOf(Labels.FAILURE_REASON),
        ),
    ) {
    enum class FailureReason {
        MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION,
        CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
        OTHER,
    }

    object Labels : MetricLabels<CustomizationProductLevelValidationMetric>() {
        val FAILURE_REASON = enumLabel<FailureReason>("failure_reason")
    }

    fun recordRejected(failureType: Type) {
        increment(Labels.FAILURE_REASON withValue failureType.toFailureReason())
    }

    private fun Type.toFailureReason(): FailureReason = when (this) {
        Type.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION -> FailureReason.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION
        Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION ->
            FailureReason.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
        else -> FailureReason.OTHER
    }
}
