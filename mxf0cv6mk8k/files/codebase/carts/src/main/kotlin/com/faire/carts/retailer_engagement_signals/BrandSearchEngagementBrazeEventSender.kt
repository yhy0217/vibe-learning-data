package com.faire.carts.retailer_engagement_signals

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.BrazeEventProperties
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class BrandSearchEngagementEventParameters(
    val brandToken: Token<BRAND>,
    val brandCartProductTokens: List<Token<PRODUCT>> = listOf(),
    val interactionCount: Long,
    val isRepeatInteraction: Boolean,
) : BrazeEventParameters

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class BrandSearchEngagementBrazeEventSender @Inject constructor(
    private val brandEngagementBrazeCompiler: BrandEngagementBrazeCompiler,
) : BrazeEventSender<BrandSearchEngagementEventParameters>() {
    override fun compile(eventParameters: BrandSearchEngagementEventParameters): BrazeCompilationResult =
        brandEngagementBrazeCompiler.compile(
            brandToken = eventParameters.brandToken,
            brandCartProductTokens = eventParameters.brandCartProductTokens,
            interactionCount = eventParameters.interactionCount,
            isRepeatInteraction = eventParameters.isRepeatInteraction,
            toProperties = { BrazeEventProperties(brandSearchEngagementData = it) },
        )
}
