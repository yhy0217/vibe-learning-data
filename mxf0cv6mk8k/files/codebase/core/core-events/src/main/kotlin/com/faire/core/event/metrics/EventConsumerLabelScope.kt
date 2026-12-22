package com.faire.core.event.metrics

import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels
import com.faire.priority.Priority

internal interface EventConsumerLabelScope : MetricLabelScope {
    object Labels : MetricLabels<EventConsumerLabelScope>() {
        val STREAM_NAME = stringLabel("streamname", "The name of the event stream (Kafka topic)")
        val IS_KAFKA = booleanLabel("is_kafka", "Whether the event is from Kafka (always true, kept for dashboard filters)")
        val PUBLISHER = stringLabelOptional("publisher", "Event publisher")
        val EXTERNAL = booleanLabel("external", "Is external event stream")
        val PUBLISHER_REGION = stringLabel("event.publisher_region", "Region of the event publisher")
        val PRIORITY = enumLabel<Priority>("faire.priority", "Endpoint priority")
    }
}
