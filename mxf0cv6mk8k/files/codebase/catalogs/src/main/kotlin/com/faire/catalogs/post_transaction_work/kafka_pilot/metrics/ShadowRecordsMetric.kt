package com.faire.catalogs.post_transaction_work.kafka_pilot.metrics

import com.faire.catalogs.post_transaction_work.kafka_pilot.RecordKind
import com.faire.catalogs.post_transaction_work.kafka_pilot.Route
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object ShadowRecordsMetric : LongCounterMetric<ShadowRecordsMetric>(
    MetricDefinition(
        name = "faire.post_transaction_work.shadow_records",
        description = "Counts records decoded by the Catalogs CDC shadow consumer, by route and record kind.",
        unit = MetricUnit.OPERATION,
        productArea = ProductArea.COCKROACH_DB,
        labels = listOf(Labels.ROUTE, Labels.KIND),
    ),
) {
    object Labels : MetricLabels<ShadowRecordsMetric>() {
        val ROUTE = enumLabel<Route>("route")
        val KIND = enumLabel<RecordKind>("record_kind")
    }
}
