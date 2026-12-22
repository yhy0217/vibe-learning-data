package com.faire.core.event.e2e.publishing

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricInfraLabelKey
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object E2EEventPublishingBatchSizeMetric : LongDistributionMetric<E2EEventPublishingBatchSizeMetric>(
    MetricDefinition(
        name = "faire.e2e.events.batch_size",
        description = "Size of batches for events.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.E2E,
        labels = listOf(
            Labels.STREAM_NAME,
        ),
        infraLabels = listOf(MetricInfraLabelKey.KUBE_NAMESPACE),
    ),
) {
    object Labels : MetricLabels<E2EEventPublishingBatchSizeMetric>() {
        val STREAM_NAME = stringLabel(
            name = "stream_name",
            description = "Event stream name",
        )
    }
}
