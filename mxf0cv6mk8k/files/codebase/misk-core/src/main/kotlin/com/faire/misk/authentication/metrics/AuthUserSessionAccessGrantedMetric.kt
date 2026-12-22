package com.faire.misk.authentication.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.proto.observability.MetricUnit

internal object AuthUserSessionAccessGrantedMetric :
    LongCounterMetric<AuthUserSessionAccessGrantedMetric>(
        MetricDefinition(
            name = "faire.auth.user_session.access_granted",
            description = "The number of times a user session access was granted",
            unit = MetricUnit.ITEM,
            productArea = ProductArea.AUTH,
            sharedLabels = labelsOf(
                AuthUserSessionAccessLabelScope.Labels.API,
                AuthUserSessionAccessLabelScope.Labels.AUTHORIZED_WITH,
                AuthUserSessionAccessLabelScope.Labels.USER_TYPE,
                AuthUserSessionAccessLabelScope.Labels.SHADOW_DIRECTION,
            ),
        ),
    ),
    AuthUserSessionAccessLabelScope
