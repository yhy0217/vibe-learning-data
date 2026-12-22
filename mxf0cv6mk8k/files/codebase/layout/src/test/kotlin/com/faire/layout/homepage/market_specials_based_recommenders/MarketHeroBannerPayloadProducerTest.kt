package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement.DisplayPage
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class MarketHeroBannerPayloadProducerTest {
    private val marketHeroBannerRecommendationService = mockk<MarketHeroBannerRecommendationService>()

    private val producer = MarketHeroBannerPayloadProducer(
        marketHeroBannerRecommendationService = marketHeroBannerRecommendationService,
    )

    private val payload = MarketHeroBannerRecommendationService.Payload(
        skeleton = MarketHeroBannerRecommendationService.Skeleton(
            retailerIdentifier = RETAILER_TOKEN.id,
            primaryMarketLogoImage = null,
            backgroundMarketIconImage = null,
            mainTextColor = null,
            descriptionTextColor = null,
            backgroundColor = "#56160C",
        ),
        descriptionText = null,
        promotionalEventName = "Faire Market",
    )

    @Test
    fun `resolves the market hero on the market home`() {
        every { marketHeroBannerRecommendationService.resolveOnlinePayload(RETAILER_TOKEN) } returns payload

        assertThat(producer.produces(context(DisplayPage.FAIRE_MARKET_HOMEPAGE_V2))).isEqualTo(payload)
    }

    @Test
    fun `produces nothing when the market hero does not resolve`() {
        every { marketHeroBannerRecommendationService.resolveOnlinePayload(RETAILER_TOKEN) } returns null

        assertThat(producer.produces(context(DisplayPage.FAIRE_MARKET_HOMEPAGE_V2))).isNull()
    }

    @Test
    fun `produces nothing when the market hero lookup fails`() {
        every { marketHeroBannerRecommendationService.resolveOnlinePayload(RETAILER_TOKEN) } throws
            IllegalStateException("market hero lookup failed")

        assertThat(producer.produces(context(DisplayPage.FAIRE_MARKET_HOMEPAGE_V2))).isNull()
    }

    @Test
    fun `skips the lookup outside the market home`() {
        assertThat(producer.produces(context(DisplayPage.HOMEPAGE))).isNull()

        verify(exactly = 0) { marketHeroBannerRecommendationService.resolveOnlinePayload(any(), any()) }
    }

    @Test
    fun `skips the lookup without a retailer`() {
        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = null)
            .setDisplayPage(DisplayPage.FAIRE_MARKET_HOMEPAGE_V2)

        assertThat(producer.produces(context)).isNull()

        verify(exactly = 0) { marketHeroBannerRecommendationService.resolveOnlinePayload(any(), any()) }
    }

    private fun context(displayPage: DisplayPage): LayoutCompilerContext =
        MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).setDisplayPage(displayPage)
}
