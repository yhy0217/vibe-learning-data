package com.faire.catalogs.pricing_parity.msrp_review.endpoint
import com.faire.api.ApiException.Companion.serviceUnavailable
import com.faire.catalogs.settings.MsrpReviewSettings
import com.faire.core.session.SessionDataProvider
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Enforces the MSRP appeal submit-flow toggle on the consolidated submit-appeal-audit endpoint.
 * When the setting is off for the calling session, requests are rejected with 503.
 */
@Singleton
@OpenForTesting
internal class MsrpAdminQueueAccessGuard @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun requireMsrpAppealSubmitFlowEnabled() {
        if (!settings.get(sessionDataProvider.getOrThrow(), MsrpReviewSettings.ENABLE_MSRP_APPEAL_SUBMIT_FLOW_260728)) {
            throw serviceUnavailable("MSRP appeal submit flow is not enabled.")
        }
    }
}
