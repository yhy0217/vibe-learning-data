package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.MsrpEnforcementAppealAcceptedEmailData
import com.faire.vendor.braze.client_data.MsrpEnforcementAppealRejectedEmailData
import com.faire.vendor.braze.client_data.MsrpEnforcementEmailData
import com.faire.vendor.braze.client_data.MsrpEnforcementRecurringReminderEmailData

/**
 * Builds the [BrazeEventProperties] payloads for the MSRP enforcement Braze emails. Centralizes the
 * mapping from catalogs domain data into the Braze client_data shapes so every sender stays a thin shim.
 */
internal object MsrpEnforcementBrazeEventCompilers {
    /**
     * Payload shared by the outreach, reminder, and downranking emails
     * ([com.faire.vendor.braze.BrazeEventName.MSRP_ENFORCEMENT_OUTREACH],
     * [com.faire.vendor.braze.BrazeEventName.MSRP_ENFORCEMENT_REMINDER_FIRST],
     * [com.faire.vendor.braze.BrazeEventName.MSRP_ENFORCEMENT_PRODUCTS_DOWNRANKED]).
     */
    fun compile(row: MsrpEnforcementBrandEmailData): BrazeCompilationResult {
        return BrazeCompilationResult.Success(
            BrazeEventProperties(
                msrpEnforcementEmailData = MsrpEnforcementEmailData(
                    brandToken = row.brandToken,
                    egregiousPendingIssuesCount = row.egregiousPendingIssuesCount,
                    nonEgregiousPendingIssuesCount = row.nonEgregiousPendingIssuesCount,
                    resolutionDueAt = row.resolutionDueAt,
                    source = row.source.name,
                    reopenedIssuesCount = row.reopenedIssuesCount,
                ),
            ),
        )
    }

    /** Payload for [com.faire.vendor.braze.BrazeEventName.MSRP_ENFORCEMENT_APPEAL_REJECTED]. */
    fun compileAppealRejected(data: MsrpEnforcementAppealRejectedEmailData): BrazeCompilationResult {
        return BrazeCompilationResult.Success(
            BrazeEventProperties(msrpEnforcementAppealRejectedEmailData = data),
        )
    }

    /** Payload for [com.faire.vendor.braze.BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED]. */
    fun compileAppealAccepted(data: MsrpEnforcementAppealAcceptedEmailData): BrazeCompilationResult {
        return BrazeCompilationResult.Success(
            BrazeEventProperties(msrpEnforcementAppealAcceptedEmailData = data),
        )
    }

    /** Payload for [com.faire.vendor.braze.BrazeEventName.MSRP_ENFORCEMENT_RECURRING_REMINDER]. */
    fun compileRecurringReminder(data: MsrpEnforcementRecurringReminderEmailData): BrazeCompilationResult {
        return BrazeCompilationResult.Success(
            BrazeEventProperties(msrpEnforcementRecurringReminderEmailData = data),
        )
    }
}
