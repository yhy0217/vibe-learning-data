package com.faire.layout_compiler.product_tiles.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.common.PromotionalEventType.FAIRE_MARKET_JULY_2026
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CurrentPromotionalEventResponse
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.FeaturedPromotionalEvent.RetailerFeatures
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val EVENT_START_AT = DateTime(2026, 7, 1, 0, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.BRAND_TILE)
internal class BrandsHighlightedForEventProducerTest {
    private val brandPromoCollectionCache = mockk<PromotionalEventCatalogBrandPromoCollectionCache>()
    private val promotionalEventsService = mockk<PromotionalEventsService>()
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
    private val producer = BrandsHighlightedForEventProducer(
        promotionalEventCatalogBrandPromoCollectionCache = brandPromoCollectionCache,
        promotionalEventsService = promotionalEventsService,
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
    )

    @Test
    fun `highlights the brands with a promo collection once it is showtime for the retailer`() {
        val highlightedBrandToken = Token.generate<BRAND>()
        stubPromotionalEvent(isShowtimeForRetailer = true)
        stubFeaturedPromotionalEvent(shouldLoadUpcomingPromos = false)
        stubPromoCollectionsFor(highlightedBrandToken)

        val result = producer.produces(
            brandTokens = setOf(highlightedBrandToken, Token.generate()),
            sessionData = sessionDataFor(Token.generate()),
        )

        assertThat(result).containsExactly(highlightedBrandToken)
    }

    @Test
    fun `highlights the brands with a promo collection before showtime when upcoming promos are loaded`() {
        val highlightedBrandToken = Token.generate<BRAND>()
        stubPromotionalEvent(isShowtimeForRetailer = false)
        stubFeaturedPromotionalEvent(shouldLoadUpcomingPromos = true)
        stubPromoCollectionsFor(highlightedBrandToken)

        val result = producer.produces(
            brandTokens = setOf(highlightedBrandToken),
            sessionData = sessionDataFor(Token.generate()),
        )

        assertThat(result).containsExactly(highlightedBrandToken)
    }

    @Test
    fun `highlights the brands with a promo collection for dark reads`() {
        val highlightedBrandToken = Token.generate<BRAND>()
        stubPromotionalEvent(isShowtimeForRetailer = false)
        stubFeaturedPromotionalEvent(shouldLoadUpcomingPromos = false)
        every { nextOrActivePromotionalEventFetcher.isDarkReads() } returns true
        stubPromoCollectionsFor(highlightedBrandToken)

        val result = producer.produces(
            brandTokens = setOf(highlightedBrandToken),
            sessionData = sessionDataFor(retailerToken = null),
        )

        assertThat(result).containsExactly(highlightedBrandToken)
    }

    @Test
    fun `highlights no brands before showtime when upcoming promos are not loaded`() {
        stubPromotionalEvent(isShowtimeForRetailer = false)
        stubFeaturedPromotionalEvent(shouldLoadUpcomingPromos = false)

        val result = producer.produces(
            brandTokens = setOf(Token.generate()),
            sessionData = sessionDataFor(Token.generate()),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `highlights no brands when there is no promotional event`() {
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive()
        } returns NullablePromotionalEvent(promotionalEvent = null)

        val result = producer.produces(
            brandTokens = setOf(Token.generate()),
            sessionData = sessionDataFor(Token.generate()),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `highlights no brands when the promotional event has no type`() {
        stubPromotionalEvent(type = null, isShowtimeForRetailer = true)

        val result = producer.produces(
            brandTokens = setOf(Token.generate()),
            sessionData = sessionDataFor(Token.generate()),
        )

        assertThat(result).isEmpty()
    }

    private fun stubPromotionalEvent(
        type: PromotionalEventType? = FAIRE_MARKET_JULY_2026,
        isShowtimeForRetailer: Boolean,
    ) {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive() } returns NullablePromotionalEvent(
            NullablePromotionalEvent.PromotionalEvent(
                isInsiderEarlyAccess = false,
                hasEnded = false,
                response = CurrentPromotionalEventResponse(),
                type = type,
                eventName = "Faire Market",
                insiderEarlyAccessStartAt = null,
                startAt = EVENT_START_AT,
                endAt = EVENT_START_AT.plusDays(3),
                isShowtimeForRetailer = isShowtimeForRetailer,
                brandPortalLaunchTime = null,
            ),
        )
        every { nextOrActivePromotionalEventFetcher.isDarkReads() } returns false
    }

    private fun stubFeaturedPromotionalEvent(shouldLoadUpcomingPromos: Boolean) {
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns FeaturedPromotionalEvent(
            retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = shouldLoadUpcomingPromos),
        )
    }

    private fun stubPromoCollectionsFor(vararg brandTokens: Token<BRAND>) {
        every { brandPromoCollectionCache.getForBrands(any(), FAIRE_MARKET_JULY_2026) } returns
            brandTokens.associateWith { BrandPromoCollection() }
    }

    private fun sessionDataFor(retailerToken: Token<RETAILER>?): SessionData = mockk {
        every { this@mockk.retailerToken } returns retailerToken
    }
}
