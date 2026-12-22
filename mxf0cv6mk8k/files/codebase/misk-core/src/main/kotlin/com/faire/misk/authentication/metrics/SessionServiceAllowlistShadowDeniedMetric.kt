package com.faire.misk.authentication.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SessionServiceAllowlistShadowDeniedMetric : LongCounterMetric<SessionServiceAllowlistShadowDeniedMetric>(
    MetricDefinition(
        name = "faire.auth.session_service_allowlist.shadow_denied",
        description = "Counts calls to actions that combine @UserSession or @NoSession with a service or capability " +
            "allowlist, where the caller is not on that allowlist. These calls are allowed today.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.AUTH,
        labels = listOf(
            Labels.API,
            Labels.CALLER,
        ),
    ),
) {
    object Labels : MetricLabels<SessionServiceAllowlistShadowDeniedMetric>() {
        val API = stringLabel("api")
        val CALLER = stringLabel("caller")
    }
}
