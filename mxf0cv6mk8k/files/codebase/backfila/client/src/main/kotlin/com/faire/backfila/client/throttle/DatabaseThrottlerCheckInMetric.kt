package com.faire.backfila.client.throttle

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object DatabaseThrottlerCheckInMetric : LongCounterMetric<DatabaseThrottlerCheckInMetric>(
    MetricDefinition(
        name = "faire.database_throttler.check_ins",
        description = "Check-ins to the cooperative database throttler",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.BACKFILA,
        labels = listOf(
            Labels.WORKLOAD,
            Labels.RESOURCE_NAME,
            Labels.RESULT,
        ),
    ),
) {
    enum class Result {
        ADMIT,
        POSTPONE,
    }

    object Labels : MetricLabels<DatabaseThrottlerCheckInMetric>() {
        val WORKLOAD = enumLabel<ThrottleWorkload>("workload")

        val RESOURCE_NAME = stringLabel(
            name = "resource_name",
            description = "Caller that checked in, such as a backfill or job class name",
        )

        val RESULT = enumLabel<Result>("result")
    }
}
