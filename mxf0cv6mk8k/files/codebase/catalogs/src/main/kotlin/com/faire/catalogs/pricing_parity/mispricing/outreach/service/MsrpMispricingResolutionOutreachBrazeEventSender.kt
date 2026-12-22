package com.faire.catalogs.pricing_parity.mispricing.outreach.service
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.MsrpMispricingResolutionOutreachData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpMispricingResolutionOutreachBrazeEventSender @Inject constructor() :
    BrazeEventSender<MsrpMispricingResolutionOutreachEventParameters>() {

    override fun compile(
        eventParameters: MsrpMispricingResolutionOutreachEventParameters,
    ): BrazeCompilationResult {
        return BrazeCompilationResult.Success(
            BrazeEventProperties(
                msrpMispricingResolutionOutreachData = MsrpMispricingResolutionOutreachData(
                    brandToken = eventParameters.brandToken,
                    pendingIssueCount = eventParameters.pendingIssueCount,
                    issueType = eventParameters.issueType,
                    reminder = eventParameters.reminder,
                ),
            ),
        )
    }
}
