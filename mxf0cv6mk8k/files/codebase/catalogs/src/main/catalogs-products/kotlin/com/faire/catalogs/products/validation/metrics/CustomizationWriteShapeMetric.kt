package com.faire.catalogs.products.validation.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CustomizationWriteShapeMetric :
    LongCounterMetric<CustomizationWriteShapeMetric>(
        MetricDefinition(
            name = "faire.customization.product_write.shape",
            description = "Counts brand product writes that update customizations, by the field they were sent in and " +
                "whether the active v1 fields agree on surcharge, required flag and minimum order quantity.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.CUSTOMIZABLE_PRODUCTS,
            labels = listOf(
                Labels.INPUT,
                Labels.CONSISTENCY,
            ),
        ),
    ) {
    enum class Input {
        V1,
        V2,
    }

    enum class Consistency {
        CONSISTENT,
        CONFLICTING,
    }

    object Labels : MetricLabels<CustomizationWriteShapeMetric>() {
        val INPUT = enumLabel<Input>("input")
        val CONSISTENCY = enumLabel<Consistency>("consistency")
    }

    fun record(input: Input, consistency: Consistency) {
        increment(
            Labels.INPUT withValue input,
            Labels.CONSISTENCY withValue consistency,
        )
    }
}
