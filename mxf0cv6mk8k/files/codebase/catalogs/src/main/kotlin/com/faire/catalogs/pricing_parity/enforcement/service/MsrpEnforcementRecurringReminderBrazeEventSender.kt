package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.client_data.MsrpEnforcementRecurringReminderEmailData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRICING_PARITY)
internal data class MsrpEnforcementRecurringReminderEventParameters(
    val brandToken: Token<BRAND>,
    val affectedProductCount: Long,
) : BrazeEventParameters

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementRecurringReminderBrazeEventSender @Inject constructor() :
    BrazeEventSender<MsrpEnforcementRecurringReminderEventParameters>() {

    override fun compile(eventParameters: MsrpEnforcementRecurringReminderEventParameters): BrazeCompilationResult {
        return MsrpEnforcementBrazeEventCompilers.compileRecurringReminder(
            MsrpEnforcementRecurringReminderEmailData(
                brandToken = eventParameters.brandToken,
                affectedProductCount = eventParameters.affectedProductCount,
            ),
        )
    }
}
