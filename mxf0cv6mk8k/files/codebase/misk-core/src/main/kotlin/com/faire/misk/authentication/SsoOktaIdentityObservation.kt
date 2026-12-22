package com.faire.misk.authentication

import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.AudienceAccepted
import com.faire.misk.authentication.metrics.SsoOktaIdentityMetric.EmailMatchesHeader

internal data class SsoOktaIdentityObservation(
    val trustedTokenUser: String?,
    val audienceAccepted: AudienceAccepted,
    val emailMatchesHeader: EmailMatchesHeader,
) {
    companion object {
        val NO_TOKEN = SsoOktaIdentityObservation(
            trustedTokenUser = null,
            audienceAccepted = AudienceAccepted.NO_TOKEN,
            emailMatchesHeader = EmailMatchesHeader.NO_TOKEN,
        )
    }
}
