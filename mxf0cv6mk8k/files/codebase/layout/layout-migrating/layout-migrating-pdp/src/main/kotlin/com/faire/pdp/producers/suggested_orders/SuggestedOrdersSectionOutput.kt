package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.proto.data.SuggestedOrdersSection
import com.faire.settings.definitions.ExperimentSetting

data class SuggestedOrdersSectionOutput(
    val section: SuggestedOrdersSection?,
    val settingToAssign: ExperimentSetting<Boolean, RetailerSessionData>?,
    val variantUpsellEligibility: VariantUpsellEligibility? = null,
) {
    data class VariantUpsellEligibility(
        val productToken: Token<PRODUCT>,
        val isShown: Boolean,
    )

    companion object {
        val NONE = SuggestedOrdersSectionOutput(section = null, settingToAssign = null)
    }
}
