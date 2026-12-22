package com.faire.catalogs.pricing_parity.mispricing.outreach.service

import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.mispricing.outreach.task.MispricingOutreachEligibilityTask
import com.faire.vendor.braze.client_data.MsrpMispricingIssueType

/**
 * The `msrp_mispricing_resolution_outreach` sends made by [MispricingOutreachEligibilityTask]. Each value pairs the
 * [issueType] and [reminder] flag the Braze canvas branches on with the [msrpEmailType] the same send is recorded
 * as in `catalogs.msrp_email_sends`.
 */
internal enum class MispricingOutreachVariant(
    val issueType: MsrpMispricingIssueType,
    val reminder: Boolean,
    val msrpEmailType: MsrpEmailType,
) {
    OVERPRICED(
        issueType = MsrpMispricingIssueType.OVERPRICED,
        reminder = false,
        msrpEmailType = MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED,
    ),
    UNDERPRICED(
        issueType = MsrpMispricingIssueType.UNDERPRICED,
        reminder = false,
        msrpEmailType = MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED,
    ),
    UNDERPRICED_REMINDER(
        issueType = MsrpMispricingIssueType.UNDERPRICED,
        reminder = true,
        msrpEmailType = MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED_REMINDER,
    ),
}
