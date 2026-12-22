package com.faire.misk.authentication.metrics

import com.faire.capabilities.CapabilityShadowEvaluator.ShadowDirection
import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.session.UserType
import com.faire.misk.authentication.UserSessionAuthorizationInterceptor.Companion.AccessCheckType

internal interface AuthUserSessionAccessLabelScope : MetricLabelScope {
    object Labels : MetricLabels<AuthUserSessionAccessLabelScope>() {
        val API = stringLabel("api")
        val AUTHORIZED_WITH = enumLabel<AccessCheckType>("authorizedWith")
        val USER_TYPE = enumLabel<UserType>("userType")
        val SHADOW_DIRECTION = enumLabelOptional<ShadowDirection>("shadowDirection")
    }
}
