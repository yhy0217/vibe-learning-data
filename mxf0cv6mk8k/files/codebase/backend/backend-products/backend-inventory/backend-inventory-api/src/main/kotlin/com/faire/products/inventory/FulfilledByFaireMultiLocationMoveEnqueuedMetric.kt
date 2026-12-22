package com.faire.products.inventory

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

object FulfilledByFaireMultiLocationMoveEnqueuedMetric :
    LongCounterMetric<FulfilledByFaireMultiLocationMoveEnqueuedMetric>(
        MetricDefinition(
            name = "faire.backend.inventory.fbf_multi_location_migration.enqueued",
            description = "Counts Fulfilled by Faire multi-location inventory migration jobs enqueued, by trigger.",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.FULFILLED_BY_FAIRE,
            labels = listOf(Labels.TRIGGERED_BY, Labels.DRY_RUN),
        ),
    ) {
    fun increment(triggeredBy: TriggeredBy, dryRun: Boolean, count: Int = 1) {
        record(
            count,
            Labels.TRIGGERED_BY withValue triggeredBy,
            Labels.DRY_RUN withValue dryRun,
        )
    }

    enum class TriggeredBy {
        STATUS_CHANGED_TO_PRE_ENROLLED,
        STATUS_CHANGED_TO_ENROLLED,
        BACKFILL,
        ADMIN_REQUEST,
    }

    object Labels : MetricLabels<FulfilledByFaireMultiLocationMoveEnqueuedMetric>() {
        val TRIGGERED_BY = enumLabel<TriggeredBy>("triggeredBy")
        val DRY_RUN = booleanLabel("dry_run")
    }
}
