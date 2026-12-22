package com.faire.misk.portkey.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object PortkeyUserGroupsLookupMetric : LongCounterMetric<PortkeyUserGroupsLookupMetric>(
    MetricDefinition(
        name = "faire.auth.portkey.okta_groups_lookup",
        description = "Counts Okta group lookups for verified Portkey callers by resolution outcome.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.AUTH,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    enum class Outcome {
        ACTIVE,
        INACTIVE,
        RATE_LIMITED,
        ERROR,
    }

    object Labels : MetricLabels<PortkeyUserGroupsLookupMetric>() {
        val OUTCOME = enumLabel<Outcome>("outcome")
    }
}
