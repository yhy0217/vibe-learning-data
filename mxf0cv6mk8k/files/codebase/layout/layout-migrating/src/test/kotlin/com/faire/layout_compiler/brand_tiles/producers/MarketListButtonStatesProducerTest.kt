package com.faire.layout_compiler.brand_tiles.producers

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.enrichment.products.producers.BrowseContext
import com.faire.enrichment.products.producers.RenderingConfigContext
import com.faire.layout.LayoutSetting
import com.faire.layout.MarketSpecialsRecommenderHelper
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.CurrentPromotionalEventResponse
import com.faire.proto.data.MarketListButtonState
import com.faire.proto.data.Retailer
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_TILE)
internal class MarketListButtonStatesProducerTest {

    private val nextOrActivePromotionalEventFetcher = mockk<NextOrActivePromotionalEventFetcher>()
    private val retailerMarketListBrandFetcher = mockk<RetailerMarketListBrandFetcher>()
    private val settings = mockk<Settings>()

    private val producer = MarketListButtonStatesProducer(
        nextOrActivePromotionalEventFetcher = nextOrActivePromotionalEventFetcher,
        retailerMarketListBrandFetcher = retailerMarketListBrandFetcher,
        settings = settings,
    )

    private val retailerToken = "r_test".toToken<RETAILER>()
    private val brandToken1 = "b_brand1".toToken<BRAND>()
    private val brandToken2 = "b_brand2".toToken<BRAND>()
    private val brandTokens = setOf(brandToken1, brandToken2)
    private val retailer = Retailer(token = retailerToken.id)
    private val eventType = PromotionalEventType.FAIRE_MARKET_JANUARY_2026
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private val activeEvent = NullablePromotionalEvent(
        NullablePromotionalEvent.PromotionalEvent(
            isInsiderEarlyAccess = false,
            hasEnded = false,
            response = mockk<CurrentPromotionalEventResponse>(),
            type = eventType,
            eventName = "Test Market",
            insiderEarlyAccessStartAt = null,
            startAt = FAIRE_EPOCH.minusDays(1),
            endAt = FAIRE_EPOCH.plusDays(6),
            isShowtimeForRetailer = true,
            brandPortalLaunchTime = null,
        ),
    )

    @BeforeEach
    fun setUp() {
        every {
            settings.get(any<RetailerSessionData>(), LayoutSetting.ENABLE_MARKET_LIST_BUTTON_260914)
        } returns true
    }

    @Test
    fun `returns all HIDDEN when the setting is off`() {
        every {
            settings.get(any<RetailerSessionData>(), LayoutSetting.ENABLE_MARKET_LIST_BUTTON_260914)
        } returns false
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns activeEvent
        every {
            retailerMarketListBrandFetcher.getBrandTokens(retailerToken, eventType)
        } returns setOf(brandToken1)

        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(
                filterKeys = listOf(MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()),
                isBrandFirstCategory = true,
            ),
            sessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when the session has no retailer`() {
        val loggedOutSessionData = mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(
                filterKeys = listOf(MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()),
                isBrandFirstCategory = true,
            ),
            loggedOutSessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when retailer is null`() {
        val result = producer.produces(
            brandTokens,
            retailer = null,
            renderingConfigContext = null,
            sessionData = sessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when renderingConfigContext is null`() {
        val result = producer.produces(brandTokens, retailer, renderingConfigContext = null, sessionData = sessionData)

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when no browse context`() {
        val result = producer.produces(brandTokens, retailer, RenderingConfigContext(), sessionData)

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when category page has no market filter`() {
        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(filterKeys = listOf(), isBrandFirstCategory = true),
            sessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when category is not brand-first`() {
        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(
                filterKeys = listOf(MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()),
                isBrandFirstCategory = false,
            ),
            sessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns all HIDDEN when no active promotional event`() {
        every {
            nextOrActivePromotionalEventFetcher.getNextOrActive(any())
        } returns NullablePromotionalEvent(null)

        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(
                filterKeys = listOf(MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()),
                isBrandFirstCategory = true,
            ),
            sessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.HIDE_BUTTON }
    }

    @Test
    fun `returns ON_MARKET_LIST for brands on the retailer market list`() {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns activeEvent
        every {
            retailerMarketListBrandFetcher.getBrandTokens(retailerToken, eventType)
        } returns setOf(brandToken1)

        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(
                filterKeys = listOf(MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()),
                isBrandFirstCategory = true,
            ),
            sessionData,
        )

        assertThat(result[brandToken1]).isEqualTo(MarketListButtonState.ON_MARKET_LIST)
        assertThat(result[brandToken2]).isEqualTo(MarketListButtonState.NOT_ON_MARKET_LIST)
    }

    @Test
    fun `returns NOT_ON_MARKET_LIST for all brands when none are on the market list`() {
        every { nextOrActivePromotionalEventFetcher.getNextOrActive(any()) } returns activeEvent
        every {
            retailerMarketListBrandFetcher.getBrandTokens(retailerToken, eventType)
        } returns setOf()

        val result = producer.produces(
            brandTokens,
            retailer,
            buildRenderingConfigContext(
                filterKeys = listOf(MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()),
                isBrandFirstCategory = true,
            ),
            sessionData,
        )

        assertThat(result.values).allMatch { it == MarketListButtonState.NOT_ON_MARKET_LIST }
    }

    private fun buildRenderingConfigContext(filterKeys: List<String>, isBrandFirstCategory: Boolean): RenderingConfigContext =
        RenderingConfigContext(
            browseContext = BrowseContext(
                pathIdentifier = "all_brands",
                filterKeys = filterKeys,
                isBrandFirstCategory = isBrandFirstCategory,
            ),
        )
}
