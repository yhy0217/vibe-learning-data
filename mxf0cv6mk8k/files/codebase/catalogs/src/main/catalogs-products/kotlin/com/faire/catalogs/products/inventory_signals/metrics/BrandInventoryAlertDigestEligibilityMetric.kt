package com.faire.catalogs.products.inventory_signals.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object BrandInventoryAlertDigestEligibilityMetric :
    LongCounterMetric<BrandInventoryAlertDigestEligibilityMetric>(
        MetricDefinition(
            name = "faire.catalogs.inventory_alerts.digest.eligibility",
            description = "Eligible brand inventory alert digests evaluated for experiment assignment.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.INVENTORY,
            labels = listOf(Labels.ARM, Labels.PRIOR_EXPOSED, Labels.DELIVERY_ACTION),
        ),
    ) {
    fun record(arm: ExperimentArm, priorExposed: Boolean, deliveryAction: DeliveryAction) {
        increment(
            Labels.ARM withValue arm,
            Labels.PRIOR_EXPOSED withValue priorExposed,
            Labels.DELIVERY_ACTION withValue deliveryAction,
        )
    }

    enum class ExperimentArm {
        TREATMENT,
        CONTROL,
    }

    enum class DeliveryAction {
        SENT,
        CONTROL_SUPPRESSED,
        KILL_SWITCH_SUPPRESSED,
    }

    object Labels : MetricLabels<BrandInventoryAlertDigestEligibilityMetric>() {
        val ARM = enumLabel<ExperimentArm>(
            name = "arm",
            description = "Assigned experiment arm for the brand.",
        )
        val PRIOR_EXPOSED = booleanLabel(
            name = "prior_exposed",
            description = "Whether the brand received an unconditional inventory alert push before cutover.",
        )
        val DELIVERY_ACTION = enumLabel<DeliveryAction>(
            name = "delivery_action",
            description = "Whether the eligible digest published a push or was suppressed.",
        )
    }
}
