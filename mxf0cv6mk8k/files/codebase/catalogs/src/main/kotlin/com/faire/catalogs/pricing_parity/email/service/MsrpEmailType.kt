package com.faire.catalogs.pricing_parity.email.service

/** The MSRP emails whose sends are recorded in `catalogs.msrp_email_sends`, one [attributeName] per type. */
internal enum class MsrpEmailType(val attributeName: String) {
    MISPRICING_OUTREACH_OVERPRICED("mispricing_outreach_overpriced_sent_at"),
    MISPRICING_OUTREACH_UNDERPRICED("mispricing_outreach_underpriced_sent_at"),
    MISPRICING_OUTREACH_UNDERPRICED_REMINDER("mispricing_outreach_underpriced_reminder_sent_at"),
    ENFORCEMENT_OUTREACH("enforcement_outreach_sent_at"),
    ENFORCEMENT_REMINDER_FIRST("enforcement_reminder_first_sent_at"),
    ENFORCEMENT_PRODUCTS_DOWNRANKED("enforcement_products_downranked_sent_at"),
    ENFORCEMENT_RECURRING_REMINDER("enforcement_recurring_reminder_sent_at"),
}
