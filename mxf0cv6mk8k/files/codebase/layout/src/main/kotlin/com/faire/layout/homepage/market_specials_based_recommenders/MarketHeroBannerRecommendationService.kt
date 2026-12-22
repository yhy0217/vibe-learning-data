package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.getDateTime
import com.faire.core.time.Clock
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.localization.DateFormatter
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.PromotionalEventPhase
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Days

@Singleton
class MarketHeroBannerRecommendationService @Inject internal constructor(
    private val promotionalEventsService: PromotionalEventsService,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val dateFormatter: DateFormatter,
    private val catalogPromoCollectionCache: PromotionalEventCatalogBrandPromoCollectionCache,
    private val clock: Clock,
) {
    data class Skeleton(
        val retailerIdentifier: String?,
        val primaryMarketLogoImage: Image?,
        val backgroundMarketIconImage: Image?,
        val mainTextColor: String?,
        val descriptionTextColor: String?,
        val backgroundColor: String?,
        val onClickEventName: String = OnClickEventNames.MARKET_BANNER_HERO,
    )

    data class Payload(
        val skeleton: Skeleton,
        val descriptionText: String?,
        val promotionalEventName: String,
    )

    fun resolveOfflineSkeleton(retailerToken: Token<RETAILER>?): Skeleton? {
        val promotionalEvent = promotionalEventsService.getFeaturedPromotionalEvent(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken),
        )?.promotionalEvent ?: return null
        val marketColors = promotionalEvent.style?.layoutElementColors

        return Skeleton(
            retailerIdentifier = retailerToken?.id,
            primaryMarketLogoImage = promotionalEvent.images?.desktopHomepageLogoImage,
            backgroundMarketIconImage = promotionalEvent.images?.webHomepageFooterIconImage,
            mainTextColor = marketColors?.mainTextColor,
            descriptionTextColor = marketColors?.descriptionTextColor,
            backgroundColor = marketColors?.backgroundColor,
        )
    }

    fun resolveOnlinePayload(
        retailerToken: Token<RETAILER>?,
        layoutElementRetailerToken: Token<RETAILER>? = retailerToken,
    ): Payload? {
        val featuredPromotionalEvent = promotionalEventsService.getFeaturedPromotionalEvent(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(retailerToken),
        ) ?: return null
        promotionalEventsService.getFeaturedPromotionalEventStyleAndImages(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(layoutElementRetailerToken),
        ) ?: return null

        val descriptionText = when (featuredPromotionalEvent.currentPhase) {
            PromotionalEventPhase.INSIDER_DAY -> getDescriptionText(
                PromotionalEventPhase.INSIDER_DAY,
                featuredPromotionalEvent,
            )
            PromotionalEventPhase.STANDARD_SHOWTIME -> getDescriptionText(
                PromotionalEventPhase.STANDARD_SHOWTIME,
                featuredPromotionalEvent,
            )
            PromotionalEventPhase.PROMOTIONAL_EVENT_PHASE_UNSPECIFIED,
            PromotionalEventPhase.INACTIVE,
            PromotionalEventPhase.BRAND_PORTAL,
            PromotionalEventPhase.MARKET_LIST,
            PromotionalEventPhase.RETAILER_PRE_SHOW,
            PromotionalEventPhase.PRE_COMPUTE_HOMEPAGE,
            null,
            -> return null
        }

        val skeleton = resolveOfflineSkeleton(retailerToken) ?: return null
        val eventName = featuredPromotionalEvent.promotionalEvent?.name ?: return null

        return Payload(
            skeleton = skeleton,
            descriptionText = descriptionText,
            promotionalEventName = eventName,
        )
    }

    fun toOfflineLayoutElement(skeleton: Skeleton): LayoutElement {
        return LayoutElement(
            retailerIdentifier = skeleton.retailerIdentifier,
            onClickEventName = skeleton.onClickEventName,
            type = LayoutElement.Type.FAIRE_MARKETS_HERO_BANNER,
            displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            images = listOfNotNull(
                skeleton.primaryMarketLogoImage,
                skeleton.backgroundMarketIconImage,
            ),
            mainTextColor = skeleton.mainTextColor,
            descriptionTextColor = skeleton.descriptionTextColor,
            backgroundColor = skeleton.backgroundColor,
            taglineTextColor = skeleton.mainTextColor,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(skeleton.onClickEventName),
            ),
        )
    }

    private fun getDescriptionText(
        eventPhase: PromotionalEventPhase,
        featuredPromotionalEvent: FeaturedPromotionalEvent,
    ): String? {
        val eventEnd = featuredPromotionalEvent.promotionalEvent?.endTime?.getDateTime() ?: return null
        val eventStart = featuredPromotionalEvent.promotionalEvent?.startTime?.getDateTime() ?: return null
        val now = clock.currentDateTime()
        val dayOfMarket = Days.daysBetween(eventStart, now).days + 1
        val formattedEventEnd = dateFormatter.formatMarketsLongDate(eventEnd)

        val eventType = featuredPromotionalEvent.promotionalEvent?.key?.let { PromotionalEventType.valueOf(it) }
            ?: return null
        val count = catalogPromoCollectionCache.getAllBrandTokens(eventType)?.size ?: 0

        return when {
            eventPhase == PromotionalEventPhase.INSIDER_DAY -> {
                layoutElementTranslator.get("home.active_faire_market.description.inside_day", count, formattedEventEnd)
            }
            Days.daysBetween(now, eventEnd).days < 1 -> {
                layoutElementTranslator.get("home.active_faire_market.description.last_day", count)
            }
            dayOfMarket > 0 -> {
                layoutElementTranslator.get("home.active_faire_market.description", dayOfMarket, count, formattedEventEnd)
            }
            else -> null
        }
    }
}
