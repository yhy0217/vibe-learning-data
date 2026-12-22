package com.faire.brand.header

import com.faire.brand.promos.NextOrActiveEventBrandPromoCollectionResolver
import com.faire.brand.promos.isMarketEvent
import com.faire.common.DateTimes.EASTERN_TIMEZONE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.getDateTime
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.LayoutSetting
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.MarketListBanner
import com.faire.proto.data.Retailer
import com.faire.proto.data.ServerColor
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import com.faire.settings.Settings
import faire.promotional_events.PromotionalEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class MarketListBannerProducer @Inject internal constructor(
    private val promotionalEventsService: PromotionalEventsService,
    private val nextOrActiveEventBrandPromoCollectionResolver: NextOrActiveEventBrandPromoCollectionResolver,
    private val retailerMarketListBrandFetcher: RetailerMarketListBrandFetcher,
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        retailer: Retailer?,
        sessionData: SessionData,
    ): MarketListBanner? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (!settings.get(retailerSessionData, LayoutSetting.ENABLE_MARKET_LIST_BUTTON_260914)) return null

        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        val featuredPromotionalEvent = promotionalEventsService.getFeaturedPromotionalEvent(
            TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken),
        ) ?: return null
        if (featuredPromotionalEvent.retailerFeatures?.isMarketListEnabled != true) return null

        val promotionalEvent = featuredPromotionalEvent.promotionalEvent ?: return null
        val eventType = promotionalEvent.marketEventType() ?: return null

        nextOrActiveEventBrandPromoCollectionResolver
            .getEligiblePromoCollectionOfBrandForNextOrActivePromotionalEventFromCache(brandToken, retailerToken)
            ?: return null

        val marketEventName = promotionalEvent.name ?: return null
        val startTime = promotionalEvent.startTime?.getDateTime()?.toDateTime(EASTERN_TIMEZONE) ?: return null
        val endTime = promotionalEvent.endTime?.getDateTime()?.toDateTime(EASTERN_TIMEZONE) ?: return null

        val brandsOnMarketList = retailerMarketListBrandFetcher.getBrandTokens(retailerToken, eventType)

        return MarketListBanner(
            title = stringTranslator.get(TITLE_KEY, mapOf("marketEventName" to marketEventName)),
            subtitle = dateFormatter.formatDateRangeWithoutYear(startTime, endTime),
            isOnMarketList = brandToken in brandsOnMarketList,
            backgroundColor = BACKGROUND_COLOR,
            titleColor = TEXT_COLOR,
            subtitleColor = TEXT_COLOR,
        )
    }

    private fun PromotionalEvent.marketEventType(): PromotionalEventType? {
        val eventType = key?.let { eventKey -> PromotionalEventType.entries.find { it.name == eventKey } }
        return eventType.takeIf { it.isMarketEvent }
    }
}

private const val TITLE_KEY = "brand_view.market_list_banner.title"
private val BACKGROUND_COLOR = ServerColor(slateColor = Color.PROGRAM_SURFACE_MARKET_PRIMARY_INVERSE)
private val TEXT_COLOR = ServerColor(slateColor = Color.TEXT_PRIMARY)
