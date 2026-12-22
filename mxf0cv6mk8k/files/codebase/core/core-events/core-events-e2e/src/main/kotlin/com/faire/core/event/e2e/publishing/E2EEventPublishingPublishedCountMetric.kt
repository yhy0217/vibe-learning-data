package com.faire.core.event.e2e.publishing

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricInfraLabelKey
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object E2EEventPublishingPublishedCountMetric : LongCounterMetric<E2EEventPublishingPublishedCountMetric>(
    MetricDefinition(
        name = "faire.e2e.events.publish_count",
        description = "Count of service event publish calls made.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.E2E,
        labels = listOf(
            Labels.SUCCESS,
            Labels.SERVICE_URL,
            Labels.STREAM_NAME,
        ),
        infraLabels = listOf(MetricInfraLabelKey.KUBE_NAMESPACE),
    ),
) {
    object Labels : MetricLabels<E2EEventPublishingPublishedCountMetric>() {
        val SUCCESS = booleanLabel(
            name = "success",
            description = "True if request was successful",
        )

        val SERVICE_URL = stringLabel(
            name = "service_url",
            description = "Service URL utilized",
        )

        val STREAM_NAME = stringLabel(
            name = "stream_name",
            description = "Event stream name",
        )
    }

    const val BACKEND_SERVICE_URL = "http://backend/"
}
