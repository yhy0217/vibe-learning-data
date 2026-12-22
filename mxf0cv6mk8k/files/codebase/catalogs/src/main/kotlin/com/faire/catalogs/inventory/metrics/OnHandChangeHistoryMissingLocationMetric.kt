package com.faire.catalogs.inventory.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.proto.observability.MetricUnit

/**
 * Location on-hand changes whose inventory location could not be loaded, so their change history was not recorded.
 */
internal object OnHandChangeHistoryMissingLocationMetric :
    LongCounterMetric<OnHandChangeHistoryMissingLocationMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory.on_hand_change_history.missing_location",
            description = "Location on-hand changes skipped by change history because the inventory location " +
                "could not be found.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.INVENTORY,
        ),
    )
