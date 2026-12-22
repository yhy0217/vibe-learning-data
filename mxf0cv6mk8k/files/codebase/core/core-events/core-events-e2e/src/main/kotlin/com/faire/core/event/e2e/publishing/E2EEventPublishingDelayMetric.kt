package com.faire.core.event.e2e.publishing

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricInfraLabelKey
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object E2EEventPublishingDelayMetric : LongDistributionMetric<E2EEventPublishingDelayMetric>(
    MetricDefinition(
        name = "faire.e2e.events.publishing_delay",
        description = "E2E - Event publishing delay after scheduled",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.E2E,
        labels = listOf(
            Labels.STREAM_NAME,
            Labels.SERVICE_URL,
        ),
        infraLabels = listOf(MetricInfraLabelKey.KUBE_NAMESPACE),
    ),
) {
    object Labels : MetricLabels<E2EEventPublishingDelayMetric>() {
        val STREAM_NAME = stringLabel(
            name = "stream_name",
            description = "Event stream name",
        )

        val SERVICE_URL = stringLabel(
            name = "service_url",
            description = "Service URL utilized",
        )
    }
}
