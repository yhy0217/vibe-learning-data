package com.faire.misk.web.marshall.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object GsonMarshallerResponseBodySerializationMetric :
    LongDistributionMetric<GsonMarshallerResponseBodySerializationMetric>(
        MetricDefinition(
            name = "faire.gson_marshaller.response_body_serialization",
            description = "Time taken to serialize response body in milliseconds.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.WEBSERVER,

            labels = listOf(
                Labels.PATH_PATTERN,
            ),
        ),
    ) {
    object Labels : MetricLabels<GsonMarshallerResponseBodySerializationMetric>() {
        val PATH_PATTERN = stringLabelOptional("path_pattern", "Endpoint path pattern")
    }
}
