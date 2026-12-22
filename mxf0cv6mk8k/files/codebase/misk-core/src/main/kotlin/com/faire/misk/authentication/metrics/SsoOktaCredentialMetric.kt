package com.faire.misk.authentication.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import com.faire.misk.authentication.SsoOktaCredentialExpiryBucket
import com.faire.misk.authentication.SsoOktaCredentialOutcome
import com.faire.misk.authentication.SsoOktaCredentialReason

internal object SsoOktaCredentialMetric : LongCounterMetric<SsoOktaCredentialMetric>(
    MetricDefinition(
        name = "faire.auth.sso.okta_credential",
        description = "Counts SSO Okta credential observations by outcome, reason, expiry bucket, and audience.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.AUTH,
        labels = listOf(
            Labels.OUTCOME,
            Labels.REASON,
            Labels.EXPIRY_BUCKET,
            Labels.AUDIENCE,
        ),
    ),
) {
    object Labels : MetricLabels<SsoOktaCredentialMetric>() {
        val OUTCOME = enumLabel<SsoOktaCredentialOutcome>("outcome")
        val REASON = enumLabel<SsoOktaCredentialReason>("reason")
        val EXPIRY_BUCKET = enumLabel<SsoOktaCredentialExpiryBucket>("expiry_bucket")
        val AUDIENCE = stringLabel("audience")
    }

    const val NONE_AUDIENCE = "none"
}
