package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.SendMsrpEnforcementEmailJobHandler

/**
 * The kinds of MSRP enforcement Braze emails sent by [SendMsrpEnforcementEmailJobHandler]. Each value carries the
 * [msrpEmailType] the same send is recorded under in `catalogs.msrp_email_sends`, which also gates repeat sends via
 * the email cap.
 */
internal enum class MsrpEnforcementEmailType(
    val msrpEmailType: MsrpEmailType,
) {
    OUTREACH(msrpEmailType = MsrpEmailType.ENFORCEMENT_OUTREACH),
    REMINDER_FIRST(msrpEmailType = MsrpEmailType.ENFORCEMENT_REMINDER_FIRST),
    PRODUCTS_DOWNRANKED(msrpEmailType = MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED),

    // Recurring post-deadline "still downranked" reminder. Unlike the one-shot emails above, this repeats on a
    // freshness window rather than the 2-month cap.
    RECURRING_REMINDER(msrpEmailType = MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER),
}
