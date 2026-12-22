package com.faire.layout.recommendations

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.layout.LayoutRetailer
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.PromotionalEvent
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class FromYourMarketListRecommendationServiceTest {
    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
    private val promotionalEventsService = mockk<PromotionalEventsService>()
    private val retailerMarketListBrandFetcher = mockk<RetailerMarketListBrandFetcher>()

    private val service = FromYourMarketListRecommendationService(
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        promotionalEventsService = promotionalEventsService,
        retailerMarketListBrandFetcher = retailerMarketListBrandFetcher,
    )

    @BeforeEach
    fun setUp() {
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns null
    }

    @Test
    fun `resolveCarousel returns null for non-market homepage display page`() {
        val result = service.resolveCarousel(
            context = TestLayoutCalculatorContext(
                displayPage = LayoutElement.DisplayPage.HOMEPAGE,
            ),
            retailerToken = Token.generate(),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveCarousel returns null when no active promotional event`() {
        val retailerToken = Token.generate<RETAILER>()
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive(
                identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken),
            )
        } returns NullablePromotionalEvent(promotionalEvent = null)

        val result = service.resolveCarousel(
            context = TestLayoutCalculatorContext(
                displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            ),
            retailerToken = retailerToken,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveCarousel returns null when market list has fewer than minimum brands`() {
        val retailerToken = Token.generate<RETAILER>()
        val eventType = PromotionalEventType.FAIRE_MARKET_JULY_2025
        stubActivePromotionalEvent(retailerToken = retailerToken, eventType = eventType)
        every {
            retailerMarketListBrandFetcher.getBrandTokens(retailerToken = retailerToken, eventType = eventType)
        } returns setOf(Token.generate(), Token.generate(), Token.generate(), Token.generate())

        val result = service.resolveCarousel(
            context = TestLayoutCalculatorContext(
                displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            ),
            retailerToken = retailerToken,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveCarousel returns carousel payload when enough brands are present`() {
        val retailerToken = Token.generate<RETAILER>()
        val eventType = PromotionalEventType.FAIRE_MARKET_JULY_2025
        val marketColors = ConfigurableLayoutElementColors(
            mainTextColor = "#111111",
            descriptionTextColor = "#222222",
            backgroundColor = "#333333",
        )
        val brandTokens = (1..10).mapToSet { Token.generate<BRAND>() }
        stubActivePromotionalEvent(retailerToken = retailerToken, eventType = eventType)
        every {
            retailerMarketListBrandFetcher.getBrandTokens(retailerToken = retailerToken, eventType = eventType)
        } returns brandTokens
        every {
            promotionalEventsService.getFeaturedPromotionalEvent(any())
        } returns FeaturedPromotionalEvent(
            promotionalEvent = PromotionalEvent(
                style = PromotionalEvent.Style(
                    marketListlayoutElementColors = marketColors,
                ),
            ),
        )

        val result = service.resolveCarousel(
            context = TestLayoutCalculatorContext(
                displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            ),
            retailerToken = retailerToken,
        )

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(this.brandTokens).containsExactlyElementsOf(brandTokens.toList())
            assertThat(promotionalEventType).isEqualTo(eventType)
            assertThat(marketListLayoutElementColors).isEqualTo(marketColors)
        }
    }

    @Test
    fun `resolveCarousel truncates market list brands to max count`() {
        val retailerToken = Token.generate<RETAILER>()
        val eventType = PromotionalEventType.FAIRE_MARKET_JULY_2025
        stubActivePromotionalEvent(retailerToken = retailerToken, eventType = eventType)
        every {
            retailerMarketListBrandFetcher.getBrandTokens(retailerToken = retailerToken, eventType = eventType)
        } returns (1..40).mapToSet { Token.generate<BRAND>() }

        val result = service.resolveCarousel(
            context = TestLayoutCalculatorContext(
                displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            ),
            retailerToken = retailerToken,
        )

        assertThat(result?.brandTokens).hasSize(20)
    }

    private fun stubActivePromotionalEvent(
        retailerToken: Token<RETAILER>,
        eventType: PromotionalEventType,
    ) {
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive(
                identifier = RetailerOrBrandOrSessionIdentifier.FromRetailer(retailerToken),
            )
        } returns NullablePromotionalEvent(
            promotionalEvent = NullablePromotionalEvent.PromotionalEvent(
                isInsiderEarlyAccess = false,
                hasEnded = false,
                response = CurrentPromotionalEventResponse(),
                type = eventType,
                eventName = "Faire Market",
                insiderEarlyAccessStartAt = null,
                startAt = DateTime(2026, 1, 1, 0, 0),
                endAt = DateTime(2026, 1, 2, 0, 0),
                isShowtimeForRetailer = true,
                brandPortalLaunchTime = null,
            ),
        )
    }
}

private class TestLayoutCalculatorContext(
    displayPage: LayoutElement.DisplayPage,
) : LayoutCalculatorContext() {
    override val retailer: LayoutRetailer = LayoutRetailer()
    override val isApparelRetailer: Boolean = false
    override val daysFromRetailerSignUp: Int = 0
    override val retailerPreSignUpActivity: RetailerPreSignUpActivity? = null

    init {
        setDisplayPage(displayPage)
    }
}
