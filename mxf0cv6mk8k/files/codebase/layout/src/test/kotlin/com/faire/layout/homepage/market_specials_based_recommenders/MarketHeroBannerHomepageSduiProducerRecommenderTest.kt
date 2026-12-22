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
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUIBannerComponentConversionHelper
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EVENT_NAME = "Faire Market"
private const val DESCRIPTION_TEXT = "Market description"
private const val RAW_DESCRIPTION_TEXT = "raw description text"
private const val CTA_TEXT = "Shop Faire Market"
private const val DESKTOP_LOGO_URL = "https://cdn.faire.com/logo.png"
private const val FOOTER_ICON_URL = "https://cdn.faire.com/footer.png"
private const val CTA_URL = "https://www.faire.com/suppliers/All%20Brands?filters=maker_special%3Atoggle"

private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class MarketHeroBannerHomepageSduiProducerRecommenderTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val layoutElementTranslator = mockk<LayoutElementTranslator>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val urlFactory = mockk<UrlFactory>()
    private val slateDesignTokenConverter = mockk<SlateDesignTokenConverter>(relaxed = true)
    private val sduiBannerComponentConversionHelper = mockk<SDUIBannerComponentConversionHelper>()
    private val settings = mockk<Settings>()

    private val recommender = MarketHeroBannerHomepageSduiProducerRecommender(
        stringTranslator = stringTranslator,
        layoutElementTranslator = layoutElementTranslator,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        slateDesignTokenConverter = slateDesignTokenConverter,
        sduiBannerComponentConversionHelper = sduiBannerComponentConversionHelper,
        settings = settings,
    )

    private val ctaButton = ButtonElement(
        variant = ButtonElement.ButtonVariant.SECONDARY,
        text = CTA_TEXT,
        onClick = listOf(Action(navigate = NavigateAction(link = CTA_URL))),
    )

    private val skeleton = MarketHeroBannerRecommendationService.Skeleton(
        retailerIdentifier = RETAILER_TOKEN.id,
        primaryMarketLogoImage = Image(url = DESKTOP_LOGO_URL),
        backgroundMarketIconImage = Image(url = FOOTER_ICON_URL),
        mainTextColor = "#111111",
        descriptionTextColor = "#222222",
        backgroundColor = "#333333",
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624) } returns true
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns false
        every {
            stringTranslator.get(MarketHeroBannerHomepageRecommender.CTA_STRING_KEY, EVENT_NAME)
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
            sduiBannerComponentConversionHelper.ctaToButtonElement(
                ctaText = CTA_TEXT,
                ctaLink = any(),
                isMarketBanner = true,
            )
        } returns ctaButton
        every { layoutElementTranslator.translateSingleString(DESCRIPTION_TEXT) } returns DESCRIPTION_TEXT
    }

    @Test
    fun `produces returns null when migration gate is off`() {
        every { settings.get(any<RetailerSessionData>(), MIGRATE_MARKET_HERO_BANNER_HOMEPAGE_RECOMMENDER_260624) } returns false

        val result = recommender.produces(
            MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN),
            payload(),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `produces returns data when migration gate is on and event is active`() {
        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.WEB)
        }
        val result = recommender.produces(context, payload()) as? MarketHeroBannerUpdatedData

        assertThat(result).isNotNull()
        assertThat(result!!.onClickEventName).isEqualTo(OnClickEventNames.MARKET_BANNER_HERO)
        assertThat(result.descriptionText).isEqualTo(DESCRIPTION_TEXT)
        assertThat(result.promotionalEventName).isEqualTo(EVENT_NAME)
        assertThat(result.isApp).isFalse()
    }

    @Test
    fun `produces returns null when there is no market hero`() {
        val result = recommender.produces(
            MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN),
            marketHeroPayload = null,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `convert builds banner with cta button for web platform`() {
        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.WEB)
        }

        val result = recommender.convert(context, webData(), mockk<TileBatch>(relaxed = true))

        assertThat(result).hasSize(1)
        val marketBannerComponent = result.single().marketBannerComponent
        assertThat(marketBannerComponent).isNotNull()
        assertThat(marketBannerComponent!!.description).isNotEmpty()
        with(marketBannerComponent.button!!) {
            assertThat(text).isEqualTo(CTA_TEXT)
            assertThat(variant).isEqualTo(ButtonElement.ButtonVariant.SECONDARY)
            assertThat(onClick.single().navigate?.link).isEqualTo(CTA_URL)
        }
        assertThat(result.single().loggingData?.componentName).isEqualTo(OnClickEventNames.MARKET_BANNER_HERO)
    }

    @Test
    fun `convert renders the description text resolved by the layout element translator, not the raw field`() {
        every { layoutElementTranslator.translateSingleString(RAW_DESCRIPTION_TEXT) } returns DESCRIPTION_TEXT
        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.WEB)
        }

        val result = recommender.convert(
            context,
            webData().copy(descriptionText = RAW_DESCRIPTION_TEXT),
            mockk<TileBatch>(relaxed = true),
        )

        with(result.single().marketBannerComponent!!) {
            assertThat(description.single().mobileAndAbove?.text).isEqualTo(DESCRIPTION_TEXT)
            assertThat(descriptionText).isEmpty()
        }
    }

    @Test
    fun `convert also sends the translated description as ResponsiveSDUIText when sibling dual-write is enabled`() {
        every { settings.get(DUAL_WRITE_SDUI_TEXT_SIBLINGS_261106) } returns true
        every { layoutElementTranslator.translateSingleString(RAW_DESCRIPTION_TEXT) } returns DESCRIPTION_TEXT
        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.WEB)
        }

        val result = recommender.convert(
            context,
            webData().copy(descriptionText = RAW_DESCRIPTION_TEXT),
            mockk<TileBatch>(relaxed = true),
        )

        with(result.single().marketBannerComponent!!) {
            assertThat(description.single().mobileAndAbove?.text).isEqualTo(DESCRIPTION_TEXT)
            assertThat(descriptionText.single().mobileAndAboveContent()).isEqualTo(DESCRIPTION_TEXT)
        }
    }

    @Test
    fun `convert omits cta button for app platform`() {
        val context = MarketHeroBannerTestLayoutCompilerContext(retailerTokenOptional = RETAILER_TOKEN).apply {
            setPlatform(LayoutElement.Platform.APP)
        }

        val result = recommender.convert(context, webData().copy(isApp = true), mockk<TileBatch>(relaxed = true))

        assertThat(result.single().marketBannerComponent?.button).isNull()
    }

    private fun webData(): MarketHeroBannerUpdatedData {
        return MarketHeroBannerUpdatedData(
            onClickEventName = OnClickEventNames.MARKET_BANNER_HERO,
            primaryMarketLogoImage = skeleton.primaryMarketLogoImage,
            backgroundMarketIconImage = skeleton.backgroundMarketIconImage,
            descriptionText = DESCRIPTION_TEXT,
            descriptionTextColor = skeleton.descriptionTextColor,
            backgroundColor = skeleton.backgroundColor,
            promotionalEventName = EVENT_NAME,
            isApp = false,
        )
    }

    private fun payload(): MarketHeroBannerRecommendationService.Payload {
        return MarketHeroBannerRecommendationService.Payload(
            skeleton = skeleton,
            descriptionText = DESCRIPTION_TEXT,
            promotionalEventName = EVENT_NAME,
        )
    }
}
