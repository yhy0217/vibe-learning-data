package com.faire.catalogs.pricing_parity.mispricing.outreach.service
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.client_data.MsrpMispricingIssueType

@TagProductArea(ProductArea.PRICING_PARITY)
internal data class MsrpMispricingResolutionOutreachEventParameters(
    val brandToken: Token<BRAND>,
    val pendingIssueCount: Long,
    val issueType: MsrpMispricingIssueType? = null,
    val reminder: Boolean = false,
) : BrazeEventParameters
