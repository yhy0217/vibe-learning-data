package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.category.CategoryNames
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.CoreLayoutSetting.DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106
import com.faire.layout.LayoutServiceSetting.MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.MarketBannerComponent
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EVENT_NAME = "Faire Market"
private const val DESCRIPTION_TEXT = "Market description"
private const val CTA_TEXT = "Shop Faire Market"
private const val DESKTOP_LOGO_URL = "https://cdn.faire.com/logo.png"
private const val FOOTER_ICON_URL = "https://cdn.faire.com/footer.png"
private const val CTA_URL = "https://www.faire.com/suppliers/All%20Brands?filters=maker_special%3Atoggle"
private const val MAIN_TEXT_COLOR = "#111111"
private const val DESCRIPTION_TEXT_COLOR = "#222222"
private const val BACKGROUND_COLOR = "#333333"

private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class MarketHeroBannerHomepageRecommenderTest {
    private val marketHeroBannerRecommendationService = mockk<MarketHeroBannerRecommendationService>()
    private val layoutElementTranslator = mockk<LayoutElementTranslator>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val slateDesignTokenConverter = mockk<SlateDesignTokenConverter>(relaxed = true)
    private val sduiBannerComponentConversionHelper = mockk<com.faire.layout.server_driven_ui_converters.utils.SDUIBannerComponentConversionHelper>(relaxed = true)
    private val settings = mockk<Settings>()

    private val recommender = MarketHeroBannerHomepageRecommender(
        marketHeroBannerRecommendationService = marketHeroBannerRecommendationService,
        layoutElementTranslator = layoutElementTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        slateDesignTokenConverter = slateDesignTokenConverter,
        sduiBannerComponentConversionHelper = sduiBannerComponentConversionHelper,
        settings = settings,
    )

    private val skeleton = MarketHeroBannerRecommendationService.Skeleton(
        retailerIdentifier = RETAILER_TOKEN.id,
        primaryMarketLogoImage = Image(url = DESKTOP_LOGO_URL),
        backgroundMarketIconImage = Image(url = FOOTER_ICON_URL),
        mainTextColor = MAIN_TEXT_COLOR,
        descriptionTextColor = DESCRIPTION_TEXT_COLOR,
        backgroundColor = BACKGROUND_COLOR,
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624) } returns false
        every {
            layoutElementTranslator.get(MarketHeroBannerHomepageRecommender.CTA_STRING_KEY, EVENT_NAME)
        } returns CTA_TEXT
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every {
            urlFactory.categoryPageWithFilterQueryParams(
                categoryUrlId = CategoryNames.ALL_BRANDS,
                filterQueryParams = "filters=maker_special%3Atoggle",
                isSuppliersPage = true,
            )
        } returns CTA_URL.toHttpUrl()
        every {
            marketHeroBannerRecommendationService.toOfflineLayoutElement(skeleton)
        } returns LayoutElement(
            retailerIdentifier = RETAILER_TOKEN.id,
            onClickEventName = OnClickEventNames.MARKET_BANNER_HERO,
            type = LayoutElement.Type.FAIRE_MARKETS_HERO_BANNER,
            displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            images = listOf(Image(url = DESKTOP_LOGO_URL), Image(url = FOOTER_ICON_URL)),
            mainTextColor = MAIN_TEXT_COLOR,
            descriptionTextColor = DESCRIPTION_TEXT_COLOR,
            backgroundColor = BACKGROUND_COLOR,
        )
    }

    @Test
    fun `recommend returns market hero banner layout element for market homepage v2`() {
        every { marketHeroBannerRecommendationService.resolveOfflineSkeleton(RETAILER_TOKEN) } returns skeleton

        val result = recommender.recommend(
            context = MarketHeroBannerTestLayoutCalculatorContext(retailerToken = RETAILER_TOKEN),
            identifier = RETAILER_TOKEN.id,
        )

        assertThat(result).hasSize(1)
        with(result.single()) {
            assertThat(onClickEventName).isEqualTo(OnClickEventNames.MARKET_BANNER_HERO)
            assertThat(type).isEqualTo(LayoutElement.Type.FAIRE_MARKETS_HERO_BANNER)
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2)
            assertThat(retailerIdentifier).isEqualTo(RETAILER_TOKEN.id)
            assertThat(images!!.mapNotNull { it.url }).containsExactly(DESKTOP_LOGO_URL, FOOTER_ICON_URL)
            assertThat(mainTextColor).isEqualTo(MAIN_TEXT_COLOR)
            assertThat(descriptionTextColor).isEqualTo(DESCRIPTION_TEXT_COLOR)
            assertThat(backgroundColor).isEqualTo(BACKGROUND_COLOR)
        }
    }

    @Test
    fun `recommend returns empty when promotional event is missing`() {
        every { marketHeroBannerRecommendationService.resolveOfflineSkeleton(RETAILER_TOKEN) } returns null

        val result = recommender.recommend(
            context = MarketHeroBannerTestLayoutCalculatorContext(retailerToken = RETAILER_TOKEN),
            identifier = RETAILER_TOKEN.id,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `updateOrRemoveElement sets cta for web platform during standard showtime`() {
        every {
            marketHeroBannerRecommendationService.resolveOnlinePayload(
                retailerToken = RETAILER_TOKEN,
                layoutElementRetailerToken = RETAILER_TOKEN,
            )
        } returns payload()

        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.WEB)
        }
        val result = recommender.updateOrRemoveElement(
            context = context,
            layoutElement = LayoutElement(retailerIdentifier = RETAILER_TOKEN.id),
        )

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(descriptionText).isEqualTo(DESCRIPTION_TEXT)
            assertThat(ctaText).isEqualTo(CTA_TEXT)
            assertThat(ctaLink).contains("/suppliers/All%20Brands?filters=maker_special%3Atoggle")
        }
    }

    @Test
    fun `updateOrRemoveElement does not set cta for app platform`() {
        every {
            marketHeroBannerRecommendationService.resolveOnlinePayload(
                retailerToken = RETAILER_TOKEN,
                layoutElementRetailerToken = RETAILER_TOKEN,
            )
        } returns payload()

        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.APP)
        }
        val result = recommender.updateOrRemoveElement(
            context = context,
            layoutElement = LayoutElement(retailerIdentifier = RETAILER_TOKEN.id),
        )

        assertThat(result).isNotNull()
        with(result!!) {
            assertThat(descriptionText).isEqualTo(DESCRIPTION_TEXT)
            assertThat(ctaText).isNull()
            assertThat(ctaLink).isNull()
        }
    }

    @Test
    fun `updateOrRemoveElement returns null when event phase is inactive`() {
        every {
            marketHeroBannerRecommendationService.resolveOnlinePayload(
                retailerToken = RETAILER_TOKEN,
                layoutElementRetailerToken = RETAILER_TOKEN,
            )
        } returns null

        val result = recommender.updateOrRemoveElement(
            context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
                setPlatform(LayoutElement.Platform.WEB)
            },
            layoutElement = LayoutElement(retailerIdentifier = RETAILER_TOKEN.id),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when migration gate is on`() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624) } returns true

        val result = recommender.updateOrRemoveElement(
            context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
                setPlatform(LayoutElement.Platform.WEB)
            },
            layoutElement = LayoutElement(retailerIdentifier = RETAILER_TOKEN.id),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `finalizeSDUIComponent sends only the legacy description when sibling dual-write is disabled`() {
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns false

        val marketBanner = finalizeShowtimeBanner()

        with(marketBanner) {
            assertThat(description.single().mobileAndAbove?.text).isEqualTo(DESCRIPTION_TEXT)
            assertThat(descriptionText).isEmpty()
        }
    }

    @Test
    fun `finalizeSDUIComponent also sends the description as ResponsiveSDUIText when sibling dual-write is enabled`() {
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns true

        val marketBanner = finalizeShowtimeBanner()

        with(marketBanner) {
            assertThat(description.single().mobileAndAbove?.text).isEqualTo(DESCRIPTION_TEXT)
            assertThat(descriptionText.single().mobileAndAboveContent()).isEqualTo(DESCRIPTION_TEXT)
        }
    }

    private fun finalizeShowtimeBanner(): MarketBannerComponent {
        every {
            sduiBannerComponentConversionHelper.bannerCtaToButtonElement(layoutElement = any(), isMarketBanner = true)
        } returns null

        val component = recommender.finalizeSDUIComponent(
            conversionInput = LayoutElementConversionInput(
                layoutElement = LayoutElement(
                    onClickEventName = OnClickEventNames.MARKET_BANNER_HERO,
                    type = LayoutElement.Type.FAIRE_MARKETS_HERO_BANNER,
                    images = listOf(Image(url = DESKTOP_LOGO_URL), Image(url = FOOTER_ICON_URL)),
                    descriptionText = DESCRIPTION_TEXT,
                    descriptionTextColor = DESCRIPTION_TEXT_COLOR,
                    backgroundColor = BACKGROUND_COLOR,
                ),
            ),
            baseComponent = Component(),
        )
        return component!!.marketBannerComponent!!
    }

    private fun payload(): MarketHeroBannerRecommendationService.Payload {
        return MarketHeroBannerRecommendationService.Payload(
            skeleton = skeleton,
            descriptionText = DESCRIPTION_TEXT,
            promotionalEventName = EVENT_NAME,
        )
    }
}
