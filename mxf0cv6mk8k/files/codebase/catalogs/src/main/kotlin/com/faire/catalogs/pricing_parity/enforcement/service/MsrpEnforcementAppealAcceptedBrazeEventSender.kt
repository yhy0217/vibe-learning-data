package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.client_data.MsrpEnforcementAppealAcceptedEmailData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRICING_PARITY)
internal data class MsrpEnforcementAppealAcceptedEventParameters(
    val brandToken: Token<BRAND>,
    val wasFlaggedByMistake: Boolean,
    // Nullable so Gson can deserialize jobs enqueued before this field existed; the default is applied
    // at the use site because Gson ignores Kotlin constructor defaults.
    val restorationExpected: Boolean? = null,
) : BrazeEventParameters

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementAppealAcceptedBrazeEventSender @Inject constructor() :
    BrazeEventSender<MsrpEnforcementAppealAcceptedEventParameters>() {

    override fun compile(eventParameters: MsrpEnforcementAppealAcceptedEventParameters): BrazeCompilationResult {
        return MsrpEnforcementBrazeEventCompilers.compileAppealAccepted(eventParameters.toEmailData())
    }

    private fun MsrpEnforcementAppealAcceptedEventParameters.toEmailData(): MsrpEnforcementAppealAcceptedEmailData {
        return MsrpEnforcementAppealAcceptedEmailData(
            brandToken = brandToken,
            wasFlaggedByMistake = wasFlaggedByMistake,
            restorationExpected = restorationExpected ?: false,
        )
    }
}
