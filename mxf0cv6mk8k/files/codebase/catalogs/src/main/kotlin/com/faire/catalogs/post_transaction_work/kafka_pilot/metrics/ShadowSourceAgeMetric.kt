package com.faire.catalogs.post_transaction_work.kafka_pilot.metrics

import com.faire.catalogs.post_transaction_work.kafka_pilot.RecordKind
import com.faire.catalogs.post_transaction_work.kafka_pilot.Route
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShadowSourceAgeMetric : LongDistributionMetric<ShadowSourceAgeMetric>(
    MetricDefinition(
        name = "faire.post_transaction_work.shadow_source_age",
        description = "Age of row commit or resolved frontier on entry to the Catalogs CDC shadow consumer.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.COCKROACH_DB,
        labels = listOf(Labels.ROUTE, Labels.KIND),
    ),
) {
    object Labels : MetricLabels<ShadowSourceAgeMetric>() {
        val ROUTE = enumLabel<Route>("route")
        val KIND = enumLabel<RecordKind>("record_kind")
    }
}
