package com.faire.misk.authentication.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object SsoOktaIdentityMetric : LongCounterMetric<SsoOktaIdentityMetric>(
    MetricDefinition(
        name = "faire.auth.sso.okta_identity",
        description = "Counts requests handled by the SSO authenticator by where the caller's identity came from, " +
            "whether the SSO Okta ID token's audience is an accepted client ID, and whether its email matches " +
            "the forwarded email header.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.AUTH,
        labels = listOf(
            Labels.AUDIENCE_ACCEPTED,
            Labels.EMAIL_MATCHES_HEADER,
            Labels.IDENTITY_SOURCE,
        ),
    ),
) {
    enum class AudienceAccepted {
        TRUE,
        FALSE,
        NO_CONFIG,
        NO_TOKEN,
    }

    enum class EmailMatchesHeader {
        TRUE,
        FALSE,
        NO_HEADER,
        NO_TOKEN,
    }

    enum class IdentitySource {
        TOKEN,
        HEADER_FALLBACK,
        NONE,
    }

    object Labels : MetricLabels<SsoOktaIdentityMetric>() {
        val AUDIENCE_ACCEPTED = enumLabel<AudienceAccepted>("audience_accepted")
        val EMAIL_MATCHES_HEADER = enumLabel<EmailMatchesHeader>("email_matches_header")
        val IDENTITY_SOURCE = enumLabel<IdentitySource>("identity_source")
    }
}
