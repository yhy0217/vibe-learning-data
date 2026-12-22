package com.faire.shipments.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import org.joda.time.DateTime

internal object ShipmentTrackerRefreshDecisionMetric : LongCounterMetric<ShipmentTrackerRefreshDecisionMetric>(
    MetricDefinition(
        name = "faire.shipments.shipment_tracker.refresh_decision",
        description = "Counter for how often we decide to update a Shipment's tracking info with a fresh EasyPost " +
            "call. Used to size redundant calls we could skip.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.SHIPPING,
        labels = listOf(
            Labels.STATUS,
            Labels.LAST_UPDATED_AT_BUCKET,
        ),
    ),
) {
    object Labels : MetricLabels<ShipmentTrackerRefreshDecisionMetric>() {
        val STATUS = Labels.stringLabel(
            name = "status",
            description = "Current tracking status of the tracker (or \"NULL\" when unset)",
        )

        val LAST_UPDATED_AT_BUCKET = Labels.enumLabel<LastUpdatedAtBucket>(
            name = "last_updated_at_bucket",
            description = "Age of shipment.updatedAt relative to now, bucketed to keep cardinality bounded.",
        )
    }
}

internal enum class LastUpdatedAtBucket {
    NULL,
    LT_4_HOURS,
    LT_8_HOURS,
    LT_12_HOURS,
    LT_16_HOURS,
    LT_20_HOURS,
    LT_1_DAY,
    LT_2_DAYS,
    LT_7_DAYS,
    LT_30_DAYS,
    GTE_30_DAYS,
    ;

    companion object {
        fun from(lastUpdatedAt: DateTime?, now: DateTime): LastUpdatedAtBucket {
            if (lastUpdatedAt == null) return NULL
            return when {
                lastUpdatedAt.isAfter(now.minusHours(4)) -> LT_4_HOURS
                lastUpdatedAt.isAfter(now.minusHours(8)) -> LT_8_HOURS
                lastUpdatedAt.isAfter(now.minusHours(12)) -> LT_12_HOURS
                lastUpdatedAt.isAfter(now.minusHours(16)) -> LT_16_HOURS
                lastUpdatedAt.isAfter(now.minusHours(20)) -> LT_20_HOURS
                lastUpdatedAt.isAfter(now.minusDays(1)) -> LT_1_DAY
                lastUpdatedAt.isAfter(now.minusDays(2)) -> LT_2_DAYS
                lastUpdatedAt.isAfter(now.minusDays(7)) -> LT_7_DAYS
                lastUpdatedAt.isAfter(now.minusDays(30)) -> LT_30_DAYS
                else -> GTE_30_DAYS
            }
        }
    }
}
