package com.faire.layout.product_page

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.Clock
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MIN_ACCOUNT_AGE_DAYS = 30
private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)

internal sealed interface BuyModePdpTreatment {
    data object Ineligible : BuyModePdpTreatment
    data class Control(val journey: BuyModeJourney) : BuyModePdpTreatment
    data class Treatment(val journey: BuyModeJourney) : BuyModePdpTreatment
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class BuyModePdpTreatmentProducer @Inject constructor(
    private val settings: Settings,
    private val clock: Clock,
    private val journeyResolver: BuyModeJourneyResolver,
    private val journeyLogger: BuyModePdpJourneyLogger,
) : Producer {
    private val slowLogger = SlowLogger(logger)

    @Produces
    fun produces(context: LayoutCompilerContext): BuyModePdpTreatment? {
        return try {
            val session = RetailerSessionData.fromSessionData(context.sessionData) ?: return BuyModePdpTreatment.Ineligible
            val createdAt = context.retailer?.createdAtMillis ?: return BuyModePdpTreatment.Ineligible
            if (createdAt > clock.currentDateTime().minusDays(MIN_ACCOUNT_AGE_DAYS).millis) return BuyModePdpTreatment.Ineligible

            val brand = context.brand?.token?.toToken<BRAND>() ?: return BuyModePdpTreatment.Ineligible
            val treatment = settings.get(session, PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106)
            val journey = journeyResolver.resolve(session.retailerToken, brand)
            val bucket = if (treatment) BuyModePdpBucket.TREATMENT else BuyModePdpBucket.CONTROL
            journeyLogger.resolved(bucket = bucket, journey = journey)
            if (treatment) BuyModePdpTreatment.Treatment(journey) else BuyModePdpTreatment.Control(journey)
        } catch (e: Exception) {
            slowLogger.warn(
                key = "buy-mode-treatment-failed",
                throwable = e,
                messageSupplier = { "Buy Mode treatment resolution failed" },
            )
            null
        }
    }
}
