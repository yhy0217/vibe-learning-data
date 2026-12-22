package com.faire.product_detail_page.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.FeaturedPromotionalEvent.RetailerFeatures
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val MARKET_EVENT_TYPE = PromotionalEventType.FAIRE_MARKET_JANUARY_2027
private val BRAND_TOKEN = "b_highlighted".toToken<BRAND>()
private val IMMEDIATE_OPTION_TOKEN = "po_immediate".toToken<PRODUCT_OPTION>()
private val PREORDER_OPTION_TOKEN = "po_preorder".toToken<PRODUCT_OPTION>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class IsHighlightedProductForPromotionalEventProducerTest {
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
    private val promotionalEventCatalogBrandPromoCollectionCache =
        mockk<PromotionalEventCatalogBrandPromoCollectionCache>()

    private val producer = IsHighlightedProductForPromotionalEventProducer(
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        promotionalEventCatalogBrandPromoCollectionCache = promotionalEventCatalogBrandPromoCollectionCache,
    )

    private val showtimeMarketEvent = NullablePromotionalEvent.PromotionalEvent(
        isInsiderEarlyAccess = false,
        hasEnded = false,
        response = mockk<CurrentPromotionalEventResponse>(),
        type = MARKET_EVENT_TYPE,
        eventName = "Market",
        insiderEarlyAccessStartAt = null,
        startAt = DateTime(2027, 1, 5, 0, 0),
        endAt = DateTime(2027, 1, 12, 0, 0),
        isShowtimeForRetailer = true,
        brandPortalLaunchTime = null,
    )
    private val upcomingMarketEvent = showtimeMarketEvent.copy(isShowtimeForRetailer = false)

    private val preMarketFeaturedEvent = FeaturedPromotionalEvent(
        retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = true),
    )
    private val notPreMarketFeaturedEvent = FeaturedPromotionalEvent(
        retailerFeatures = RetailerFeatures(shouldLoadUpcomingPromos = false),
    )

    private val marketPromoCollection = BrandPromoCollection(
        brandToken = BRAND_TOKEN.id,
        promotionalEventType = MARKET_EVENT_TYPE,
        productShipAvailability = ProductShipAvailability.ALL_PRODUCTS,
    )
    private val preorderExcludingMarketPromoCollection = marketPromoCollection.copy(
        productShipAvailability = ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED,
    )

    private val immediateOptions = mapOf(
        IMMEDIATE_OPTION_TOKEN to ProductOption(
            token = IMMEDIATE_OPTION_TOKEN.id,
            orderabilityType = OrderabilityType.IMMEDIATE,
        ),
    )
    private val mixedOptions = immediateOptions + mapOf(
        PREORDER_OPTION_TOKEN to ProductOption(
            token = PREORDER_OPTION_TOKEN.id,
            orderabilityType = OrderabilityType.PREORDER,
        ),
    )

    @Test
    fun `returns true during showtime when the brand has a market promo collection`() {
        stubEvent(showtimeMarketEvent)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent)).isTrue()
    }

    @Test
    fun `returns true during pre-market when the brand has a market promo collection`() {
        stubEvent(upcomingMarketEvent)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent)).isTrue()
    }

    @Test
    fun `returns true during insider early access for a retailer the event treats as in showtime`() {
        stubEvent(showtimeMarketEvent.copy(isInsiderEarlyAccess = true, isShowtimeForRetailer = true))
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent)).isTrue()
    }

    @Test
    fun `returns false during insider early access for a retailer the event does not treat as in showtime`() {
        stubEvent(showtimeMarketEvent.copy(isInsiderEarlyAccess = true, isShowtimeForRetailer = false))
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent)).isFalse()
    }

    @Test
    fun `returns false when there is no next or active promotional event`() {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive() } returns NullablePromotionalEvent(null)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent)).isFalse()
        verify(exactly = 0) { promotionalEventCatalogBrandPromoCollectionCache.getForBrand(any(), any()) }
    }

    @Test
    fun `returns false when the promotional event has no type`() {
        stubEvent(showtimeMarketEvent.copy(type = null))

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent)).isFalse()
        verify(exactly = 0) { promotionalEventCatalogBrandPromoCollectionCache.getForBrand(any(), any()) }
    }

    @Test
    fun `returns false when the promotional event is not a market event`() {
        stubEvent(showtimeMarketEvent.copy(type = PromotionalEventType.FAIRE_FASHION_WEEK_V3), isDarkReads = true)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent)).isFalse()
        verify(exactly = 0) { promotionalEventCatalogBrandPromoCollectionCache.getForBrand(any(), any()) }
    }

    @Test
    fun `returns true for dark reads outside pre-market and showtime when the brand has a market promo collection`() {
        stubEvent(upcomingMarketEvent, isDarkReads = true)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent)).isTrue()
    }

    @Test
    fun `returns false for dark reads when the brand has no market promo collection`() {
        stubEvent(upcomingMarketEvent, isDarkReads = true)
        stubPromoCollection(null)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent)).isFalse()
    }

    @Test
    fun `returns false for dark reads when the collection excludes preorders and the product has a preorder option`() {
        stubEvent(upcomingMarketEvent, isDarkReads = true)
        stubPromoCollection(preorderExcludingMarketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent, productOptions = mixedOptions)).isFalse()
    }

    @Test
    fun `returns false outside pre-market and showtime when dark reads are disabled`() {
        stubEvent(upcomingMarketEvent, isDarkReads = false)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = notPreMarketFeaturedEvent)).isFalse()
        verify(exactly = 0) { promotionalEventCatalogBrandPromoCollectionCache.getForBrand(any(), any()) }
    }

    @Test
    fun `returns false when the featured event has no retailer features outside showtime`() {
        stubEvent(upcomingMarketEvent)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = FeaturedPromotionalEvent(retailerFeatures = null))).isFalse()
    }

    @Test
    fun `returns false when the brand has no market promo collection`() {
        stubEvent(showtimeMarketEvent)
        stubPromoCollection(null)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent)).isFalse()
    }

    @Test
    fun `returns false when the promo collection excludes preorders and the product has a preorder option`() {
        stubEvent(showtimeMarketEvent)
        stubPromoCollection(preorderExcludingMarketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent, productOptions = mixedOptions)).isFalse()
    }

    @Test
    fun `returns true when the promo collection excludes preorders but the product has no preorder option`() {
        stubEvent(showtimeMarketEvent)
        stubPromoCollection(preorderExcludingMarketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent, productOptions = immediateOptions))
            .isTrue()
    }

    @Test
    fun `returns true when the product has a preorder option but the promo collection does not exclude preorders`() {
        stubEvent(showtimeMarketEvent)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = preMarketFeaturedEvent, productOptions = mixedOptions)).isTrue()
    }

    @Test
    fun `returns true for a logged-out viewer during showtime`() {
        stubEvent(showtimeMarketEvent)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = null)).isTrue()
    }

    @Test
    fun `returns true for a logged-out dark read outside showtime when the brand has a market promo collection`() {
        stubEvent(upcomingMarketEvent, isDarkReads = true)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = null)).isTrue()
    }

    @Test
    fun `returns false for a logged-out viewer outside showtime`() {
        stubEvent(upcomingMarketEvent)
        stubPromoCollection(marketPromoCollection)

        assertThat(produce(featuredPromotionalEvent = null)).isFalse()
    }

    private fun stubEvent(
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent,
        isDarkReads: Boolean = false,
    ) {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive() } returns NullablePromotionalEvent(
            promotionalEvent,
        )
        every { nextOrActivePromotionalEventFetcher.isDarkReads() } returns isDarkReads
    }

    private fun stubPromoCollection(promoCollection: BrandPromoCollection?) {
        every {
            promotionalEventCatalogBrandPromoCollectionCache.getForBrand(BRAND_TOKEN, MARKET_EVENT_TYPE)
        } returns promoCollection
    }

    private fun produce(
        featuredPromotionalEvent: FeaturedPromotionalEvent?,
        productOptions: Map<Token<PRODUCT_OPTION>, ProductOption> = immediateOptions,
    ): Boolean {
        return producer.produces(
            brandToken = BRAND_TOKEN,
            featuredPromotionalEvent = featuredPromotionalEvent,
            productOptions = productOptions,
        )
    }
}
