package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.BrandForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.carouselBrandTokens
import com.faire.layout.carouselCopy
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedBrandTile
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Action
import com.faire.proto.data.BrandTile
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.LoopBehavior.DEFAULT_LOOP_BEHAVIOR
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

private const val TITLE = "Brands you may like"
private const val SUBTITLE = "Picked for your store"
private const val TAGLINE = "New this week"
private const val COMPONENT_NAME = "test_brand_carousel"
private const val CTA_LABEL = "Shop all"
private const val CTA_LINK = "https://www.faire.com/shop-all"
private const val PEEK_TOLERANCE = 0.001f

/**
 * Validates that [RecommenderBrandCarouselBuilder] renders carousel chrome per platform the same way
 * the legacy `SDUICarouselComponentConverter` does for brand tiles.
 */
@TagProductArea(ProductArea.SDUI)
internal class RecommenderBrandCarouselBuilderTest {
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSession = mockk<RetailerSessionData>(relaxed = true)

    private val carouselBuilder = buildCarouselBuilder()

    private val brandTokens = List(3) { Token.generate<BRAND>() }

    init {
        every { sessionDataProvider.get() } returns retailerSession
        stubSlateCarouselSetting(enabled = false)
    }

    @Test
    fun `web default keeps fractional tile width, XXL margins, and looped primary navigation`() {
        setUpUrlFactory()
        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()
        val carousel = component.carouselComponent!!

        assertThat(component.carouselBrandTokens()).containsExactlyElementsOf(brandTokens.map { it.id })
        assertThat(component.carouselCopy()["title"]).isEqualTo(TITLE)
        assertThat(carousel.style?.navigationControl).isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(carousel.style?.loopBehavior).isEqualTo(DEFAULT_LOOP_BEHAVIOR)
        assertThat(carousel.style?.tileSpacing).isNull()
        assertThat(carousel.style?.responsiveTileSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(carousel.style?.responsiveTileSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)

        val responsiveTilesPerSlide = carousel.style?.tileWidth?.fractional?.responsiveTilesPerSlide!!
        assertThat(responsiveTilesPerSlide.mobileAndAbove).isEqualTo(2f)
        assertThat(responsiveTilesPerSlide.tabletAndAbove).isEqualTo(4f)
        assertThat(responsiveTilesPerSlide.desktopAndAbove).isEqualTo(5f)
        assertThat(responsiveTilesPerSlide.xLargeAndAbove).isEqualTo(6f)
    }

    @Test
    fun `mobile app default drops the tile width and renders edge-to-edge`() {
        setUpUrlFactory()
        setUpMobileAppRequest()

        val carousel = buildCarousel(compilerContext(LayoutElement.Platform.APP)).single().carouselComponent!!

        assertThat(carousel.style?.tileWidth).isNull()
        assertThat(
            buildCarousel(compilerContext(LayoutElement.Platform.APP)).single()
                .style?.responsiveHorizontalSpacing?.mobileAndAbove,
        ).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `an explicit caller style is used verbatim, not overridden, on mobile app`() {
        setUpUrlFactory()
        setUpMobileAppRequest()

        val explicitMargins = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(mobileAndAbove = Spacing.XXL),
            ),
        )

        val component = carouselBuilder.buildBrandCarousel(
            context = compilerContext(LayoutElement.Platform.APP),
            data = brandData(brandTokens),
            batch = batchReturning(brandTokens),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            componentContainerStyle = explicitMargins,
        ).single()

        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.XXL)
    }

    @Test
    fun `returns empty when no tiles are recovered`() {
        setUpUrlFactory()
        val components = carouselBuilder.buildBrandCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = brandData(brandTokens),
            batch = TileBatch.EMPTY,
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
        )

        assertThat(components).isEmpty()
    }

    @Test
    fun `setting off emits gen-1 fields only and assigns the setting on view`() {
        setUpUrlFactory()

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        with(component.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(action).isNull()
            assertThat(title!!.text).isEqualTo(TITLE)
            assertThat(style).isNotNull()
            assertThat(variant).isNotNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `setting on maps web default tiles-per-slide to itemsPerView and assigns the setting on view`() {
        setUpUrlFactory()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(itemsPerView).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6),
            )
            assertThat(peekNextPercent).isEqualTo(0f)
            assertThat(tiles).hasSize(brandTokens.size)
            assertThat(title).isNull()
            assertThat(subTitle).isNull()
            assertThat(ctaButton).isNull()
            assertThat(style).isNull()
            assertThat(variant).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `setting on maps subtitle and CTA to the Slate header and action and drops tagline, prefix icon, and background`() {
        setUpUrlFactory()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            carouselStyle = RecommenderBrandCarouselBuilder.STANDARD_BRAND_CAROUSEL_STYLE.copy(
                backgroundColor = ColorTokenKey.CORE_BACKGROUND_PRIMARY_MARKET,
            ),
            subtitle = SUBTITLE,
            tagline = TAGLINE,
            titlePrefixIcon = FaireIcon(type = FaireIcon.Type.ARROW),
            legacyCtaButton = ButtonElement(text = CTA_LABEL, onClick = listOf(navigateAction())),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(header_!!.description).isEqualTo(SUBTITLE)
            assertThat(action!!.label).isEqualTo(CTA_LABEL)
            assertThat(action!!.onClick).containsExactly(navigateAction())
            assertThat(title).isNull()
            assertThat(subTitle).isNull()
            assertThat(tagline).isNull()
            assertThat(ctaButton).isNull()
            assertThat(style).isNull()
        }
    }

    @Test
    fun `setting on maps condensed 2_25 tiles-per-slide to itemsPerView 2 with a quarter-item peek`() {
        setUpUrlFactory()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            carouselStyle = RecommenderBrandCarouselBuilder.STANDARD_BRAND_CAROUSEL_STYLE.copy(
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(
                        responsiveTilesPerSlide = ResponsiveFloat(
                            mobileAndAbove = 2.25f,
                            tabletAndAbove = 4f,
                            desktopAndAbove = 5f,
                            xLargeAndAbove = 6f,
                        ),
                    ),
                ),
            ),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(itemsPerView).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6),
            )
            assertThat(peekNextPercent!!).isCloseTo(0.25f, within(PEEK_TOLERANCE))
            assertThat(title).isNull()
            assertThat(style).isNull()
        }
    }

    @Test
    fun `content-sized mobile style stays gen-1 when the setting is on and does not assign on view`() {
        setUpUrlFactory()
        setUpMobileAppRequest()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(compilerContext(LayoutElement.Platform.APP)).single()

        with(component.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(style?.tileWidth).isNull()
            assertThat(title!!.text).isEqualTo(TITLE)
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).isEmpty()
    }

    @Test
    fun `blank title stays gen-1 and does not assign on view when the setting is on`() {
        setUpUrlFactory()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB), title = "").single()

        with(component.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).isEmpty()
    }

    @Test
    fun `when using Slate builder, mobile icon-only CTA has no action and no trailing tile`() {
        setUpUrlFactory()
        setUpMobileAppRequest()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.APP),
            carouselStyle = RecommenderBrandCarouselBuilder.STANDARD_BRAND_CAROUSEL_STYLE,
            legacyCtaButton = ButtonElement(
                icon = FaireIcon(type = FaireIcon.Type.ARROW),
                onClick = listOf(navigateAction()),
            ),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(itemsPerView!!.mobileAndAbove).isEqualTo(2)
            assertThat(action).isNull()
            assertThat(tiles).hasSize(brandTokens.size)
            assertThat(ctaButton).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `web icon-only CTA is Slate with no action when the setting is on`() {
        setUpUrlFactory()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            legacyCtaButton = ButtonElement(
                icon = FaireIcon(type = FaireIcon.Type.ARROW),
                onClick = listOf(navigateAction()),
            ),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(action).isNull()
            assertThat(ctaButton).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `non-retailer session stays gen-1 and does not assign on view`() {
        setUpUrlFactory()
        every { sessionDataProvider.get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        with(component.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(title!!.text).isEqualTo(TITLE)
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).isEmpty()
    }

    @Test
    fun `gen-1 mobile carousel with a header CTA has no trailing CTA tile`() {
        setUpUrlFactory()
        setUpMobileAppRequest()

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.APP),
            legacyCtaButton = ButtonElement(text = CTA_LABEL, onClick = listOf(navigateAction())),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(tiles).hasSize(brandTokens.size)
            assertThat(tiles.mapNotNull { it.buttonTile }).isEmpty()
            assertThat(ctaButton!!.text).isEqualTo(CTA_LABEL)
        }
    }

    private fun buildCarouselBuilder(): RecommenderBrandCarouselBuilder {
        return RecommenderBrandCarouselBuilder(
            tileResolver = RecommenderBrandTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
            ),
            slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
            sessionDataProvider = sessionDataProvider,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    private fun buildCarousel(
        context: UnimplementedLayoutCompilerContext,
        title: String = TITLE,
        carouselStyle: SDUICarouselComponentFactory.StyleSpec? = null,
        subtitle: String? = null,
        tagline: String? = null,
        titlePrefixIcon: FaireIcon? = null,
        legacyCtaButton: ButtonElement? = null,
    ): List<Component> =
        carouselBuilder.buildBrandCarousel(
            context = context,
            data = brandData(brandTokens),
            batch = batchReturning(brandTokens),
            title = title,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            carouselStyle = carouselStyle,
            subtitle = subtitle,
            tagline = tagline,
            titlePrefixIcon = titlePrefixIcon,
            legacyCtaButton = legacyCtaButton,
        )

    private fun navigateAction(): Action = Action(navigate = NavigateAction(link = CTA_LINK))

    private fun stubSlateCarouselSetting(enabled: Boolean) {
        every { settings.get(retailerSession, SDUI_SLATE_CAROUSEL_261006) } returns enabled
    }

    private fun batchReturning(tokens: List<Token<BRAND>>): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverBrandTiles(tokens) } returns tokens.associateWith { token ->
            EnrichedBrandTile(
                brandTile = BrandTile(token = token.id),
                layoutBrand = null,
                reviewSummary = null,
            )
        }
        return batch
    }

    private fun setUpUrlFactory() {
        every { requestInformationProvider.getIfInScope() } returns null
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.brandPage(any<String>()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun setUpMobileAppRequest() {
        val requestInformation = mockk<RequestInformation>(relaxed = true)
        every { requestInformation.isMobileApp } returns true
        every { requestInformationProvider.getIfInScope() } returns requestInformation
    }

    private fun brandData(recoveryKeys: List<Token<BRAND>>): RecommenderDataWithBrandTiles =
        TestBrandCarouselData(recoveryKeys = recoveryKeys.map { BrandForEnrichment(token = it) })

    private fun compilerContext(platform: LayoutElement.Platform): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = mockk(relaxed = true)
        }.apply {
            setRequestId("test-request")
            setPlatform(platform)
        }
    }

    private data class TestBrandCarouselData(
        override val recoveryKeys: List<BrandForEnrichment>,
    ) : RecommenderDataWithBrandTiles {
        override val recommenderClassName: String = "RecommenderBrandCarouselBuilderTest"
        override val onClickEventName: String = COMPONENT_NAME
        override val identifier: String? = null
        override val type: ComponentType = ComponentType.SMALL_MAKER_TILE_CAROUSEL
    }
}
