package com.faire.products.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object FulfilledByFaireMultiLocationFaireLocationCreatedMetric :
    LongCounterMetric<FulfilledByFaireMultiLocationFaireLocationCreatedMetric>(
        MetricDefinition(
            name = "faire.backend.inventory.fbf_multi_location_migration.faire_location_created",
            description = "Counts FAIRE inventory locations the Fulfilled by Faire multi-location migration job created.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(),
        ),
    ) {
    object Labels : MetricLabels<FulfilledByFaireMultiLocationFaireLocationCreatedMetric>()
}
