package com.faire.layout.recommendations.sdui

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ProductForEnrichment
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorContext
import com.faire.layout.products.testFindSimilarTilePostProcessor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test

private const val TITLE = "Recommended for you"
private const val SUBTITLE = "Get 20% off your next order"
private const val COMPONENT_NAME = "test_product_carousel"
private const val CTA_LABEL = "Shop all"
private const val CTA_LINK = "https://www.faire.com/shop-all"
private const val SLATE_ACTION_FALLBACK_LABEL = "See all"
private const val PEEK_TOLERANCE = 0.001f

/**
 * Validates that [RecommenderProductCarouselBuilder] applies the standard fractional tile width on every
 * platform, with the surface's horizontal margins on web and edge-to-edge on mobile app.
 */
@TagProductArea(ProductArea.SDUI)
internal class RecommenderProductCarouselBuilderTest {
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>(relaxed = true)
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSession = mockk<RetailerSessionData>(relaxed = true)

    private val carouselBuilder = buildCarouselBuilder()

    private val productTokens = List(3) { Token.generate<PRODUCT>() }

    init {
        every { sessionDataProvider.get() } returns retailerSession
        stubSlateCarouselSetting(enabled = false)
    }

    @Test
    fun `web default keeps fractional tile width, XXL margins, and responsive tile spacing`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        assertThat(component.carouselComponent!!.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.mobileAndAbove)
            .isEqualTo(2.25f)
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.XXL)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.XXL)

        // Responsive tile spacing (8px mobile / 16px tablet+); the simple tileSpacing field stays null
        // so the frontend applies its own default gap (matching the legacy converter).
        assertThat(component.carouselComponent!!.style?.tileSpacing).isNull()
        assertThat(component.carouselComponent!!.style?.responsiveTileSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)
        assertThat(component.carouselComponent!!.style?.responsiveTileSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
    }

    @Test
    fun `mobile app default keeps the standard tile width and renders edge-to-edge`() {
        setUpMobileAppRequest()

        val component = buildCarousel(compilerContext(LayoutElement.Platform.APP)).single()

        assertThat(component.carouselComponent!!.style?.tileWidth)
            .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    fun `subtitle populates the paragraph carousel subtitle field when provided`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            subtitle = SUBTITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single()

        assertThat(component.carouselComponent!!.subTitle?.text).isEqualTo(SUBTITLE)
    }

    @Test
    fun `subtitle is omitted when not provided`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        assertThat(component.carouselComponent!!.subTitle).isNull()
    }

    @Test
    fun `blank title omits the carousel header text`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = "",
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single()

        assertThat(component.carouselComponent!!.title).isNull()
    }

    @Test
    fun `an explicit caller style is used verbatim, not overridden, on mobile app`() {
        setUpMobileAppRequest()

        val explicitMargins = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(mobileAndAbove = Spacing.XXL),
            ),
        )

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.APP),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            componentContainerStyle = explicitMargins,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single()

        // The builder must not apply platform overrides to a caller-supplied style.
        assertThat(component.style?.responsiveHorizontalSpacing?.mobileAndAbove).isEqualTo(Spacing.XXL)
    }

    @Test
    fun `web default emits legacy tiles`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNotNull()
        }
    }

    @Test
    fun `a tile rendering spec with an adaptor emits renderable tiles in order and forwards the variant`() {
        every { requestInformationProvider.getIfInScope() } returns null
        val capturedContexts = mutableListOf<RenderableProductTileAdaptorContext>()
        val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { renderableTileAdaptor.adapt(any(), capture(capturedContexts)) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
            )
        }

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            variant = ProductTileVariant.CONDENSED,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        ).single()

        assertThat(component.carouselComponent!!.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyElementsOf(productTokens.map { it.id })
        assertThat(capturedContexts).hasSize(productTokens.size)
        assertThat(capturedContexts).allSatisfy { adaptorContext ->
            assertThat(adaptorContext.variant).isEqualTo(ProductTileVariant.CONDENSED)
        }
    }

    @Test
    fun `includeBrandInfo false clears the brand info section on renderable tiles`() {
        every { requestInformationProvider.getIfInScope() } returns null
        val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { renderableTileAdaptor.adapt(any(), any()) } answers {
            RenderableProductTile(
                metadata = RenderableProductTileMetadata(productToken = firstArg<ProductTileData>().product?.token),
                brandInfo = RenderableProductTileBrandInfoSection(brandToken = "b_1"),
            )
        }

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
                includeBrandInfo = false,
            ),
        ).single()

        assertThat(component.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
            assertThat(tile.renderableProductTile!!.metadata?.productToken).isNotNull()
        }
    }

    @Test
    fun `visual overwhelm hide strips find similar before adapting and records decluttered seen on the first tile`() {
        every { requestInformationProvider.getIfInScope() } returns null
        val adaptedTileData = mutableListOf<ProductTileData>()
        val renderableTileAdaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { renderableTileAdaptor.adapt(capture(adaptedTileData), any()) } returns RenderableProductTile()
        val hidingCarouselBuilder = RecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
                requestInformationProvider = requestInformationProvider,
                urlFactoryBuilderProvider = urlFactoryBuilderProvider,
                navigationResolver = sduiNavigationLinkResolver,
                findSimilarTilePostProcessor = testFindSimilarTilePostProcessor(hideFindSimilar = true),
            ),
            slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
            sessionDataProvider = sessionDataProvider,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )

        val component = hidingCarouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = carouselData(sampleProducts()),
            batch = batchReturning(
                products = sampleProducts(),
                findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(),
            ),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableTileAdaptor),
        ).single()

        assertThat(adaptedTileData).hasSize(productTokens.size)
        assertThat(adaptedTileData.map { it.findSimilarProductsMetadata }).containsOnly(null)
        val milestonesByTile = component.carouselComponent!!.tiles.map { tile ->
            tile.onView.mapNotNull { it.recordMilestone?.milestone }
        }
        assertThat(milestonesByTile).containsExactly(listOf(SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN), listOf(), listOf())
    }

    @Test
    fun `setting off emits gen-1 fields only and assigns the setting on view`() {
        every { requestInformationProvider.getIfInScope() } returns null

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        val carousel = component.carouselComponent!!
        with(carousel) {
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
        every { requestInformationProvider.getIfInScope() } returns null
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(compilerContext(LayoutElement.Platform.WEB)).single()

        val carousel = component.carouselComponent!!
        with(carousel) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(itemsPerView).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6),
            )
            assertThat(peekNextPercent).isEqualTo(0.25f)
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
    fun `setting on maps cart-list 2 3 5 tiles-per-slide to itemsPerView with an explicit zero peek`() {
        every { requestInformationProvider.getIfInScope() } returns null
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(
                        responsiveTilesPerSlide = ResponsiveFloat(
                            mobileAndAbove = 2f,
                            tabletAndAbove = 3f,
                            desktopAndAbove = 5f,
                        ),
                    ),
                ),
            ),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(itemsPerView!!.mobileAndAbove).isEqualTo(2)
            assertThat(itemsPerView!!.tabletAndAbove).isEqualTo(3)
            assertThat(itemsPerView!!.desktopAndAbove).isEqualTo(5)
            assertThat(itemsPerView!!.xLargeAndAbove).isNull()
            assertThat(peekNextPercent).isEqualTo(0f)
            assertThat(title).isNull()
            assertThat(style).isNull()
            assertThat(variant).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `setting on maps homepage condensed 2_25 tiles-per-slide to itemsPerView 2 with a quarter-item peek`() {
        every { requestInformationProvider.getIfInScope() } returns null
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(
                        responsiveTilesPerSlide = ResponsiveFloat(
                            mobileAndAbove = 2.25f,
                            tabletAndAbove = 3.25f,
                            desktopAndAbove = 5.25f,
                        ),
                    ),
                ),
            ),
        ).single()

        with(component.carouselComponent!!.itemsPerView!!) {
            assertThat(mobileAndAbove).isEqualTo(2)
            assertThat(tabletAndAbove).isEqualTo(3)
            assertThat(desktopAndAbove).isEqualTo(5)
        }
        with(component.carouselComponent!!) {
            assertThat(peekNextPercent!!).isCloseTo(0.25f, within(PEEK_TOLERANCE))
            assertThat(title).isNull()
            assertThat(style).isNull()
            assertThat(variant).isNull()
        }
    }

    @Test
    fun `style without a mobile tiles-per-slide stays gen-1 and does not assign on view when the setting is on`() {
        every { requestInformationProvider.getIfInScope() } returns null
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(
                        responsiveTilesPerSlide = ResponsiveFloat(tabletAndAbove = 3f, desktopAndAbove = 5f),
                    ),
                ),
            ),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(peekNextPercent).isNull()
            assertThat(title!!.text).isEqualTo(TITLE)
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).isEmpty()
    }

    @Test
    fun `default style maps to the standard peeking Slate sizing on mobile app when the setting is on`() {
        setUpMobileAppRequest()
        stubSlateCarouselSetting(enabled = true)

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.APP),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(itemsPerView)
                .isEqualTo(ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6))
            assertThat(peekNextPercent).isEqualTo(0.25f)
            assertThat(title).isNull()
            assertThat(style).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `default style keeps the standard gen-1 tile widths on mobile app when the setting is off`() {
        setUpMobileAppRequest()

        val component = buildCarousel(compilerContext(LayoutElement.Platform.APP)).single()

        with(component.carouselComponent!!) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(peekNextPercent).isNull()
            assertThat(style!!.tileWidth)
                .isEqualTo(RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.tileWidth)
            assertThat(title!!.text).isEqualTo(TITLE)
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `blank title stays gen-1 and does not assign on view when the setting is on`() {
        every { requestInformationProvider.getIfInScope() } returns null
        stubSlateCarouselSetting(enabled = true)

        val component = carouselBuilder.buildProductCarousel(
            context = compilerContext(LayoutElement.Platform.WEB),
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = "",
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        ).single()

        val carousel = component.carouselComponent!!
        with(carousel) {
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(title).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName }).isEmpty()
    }

    @Test
    fun `mobile carousel with a header CTA is Slate with the header action`() {
        setUpMobileAppRequest()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.APP),
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE,
            legacyCtaButton = ButtonElement(text = CTA_LABEL, onClick = listOf(navigateAction())),
            slateActionFallbackLabel = SLATE_ACTION_FALLBACK_LABEL,
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(action!!.label).isEqualTo(CTA_LABEL)
            assertThat(tiles).hasSize(productTokens.size)
            assertThat(ctaButton).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `mobile icon-only CTA keeps its Slate action labelled with the fallback label`() {
        setUpMobileAppRequest()
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.APP),
            carouselStyle = RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE,
            ctaButton = SDUIButton(
                button = ButtonUIElement(label = "", icon = FaireIcon(type = FaireIcon.Type.ARROW)),
                onClick = listOf(navigateAction()),
            ),
            slateActionFallbackLabel = SLATE_ACTION_FALLBACK_LABEL,
        ).single()

        with(component.carouselComponent!!) {
            assertThat(header_!!.title).isEqualTo(TITLE)
            assertThat(action!!.label).isEqualTo(SLATE_ACTION_FALLBACK_LABEL)
            assertThat(action!!.onClick).containsExactly(navigateAction())
            assertThat(tiles).hasSize(productTokens.size)
            assertThat(ctaButton).isNull()
        }
        assertThat(component.onView.mapNotNull { it.assignSetting?.settingName })
            .containsExactly(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `icon-only CTA is Slate with no action when the setting is on`() {
        every { requestInformationProvider.getIfInScope() } returns null
        stubSlateCarouselSetting(enabled = true)

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.WEB),
            legacyCtaButton = ButtonElement(text = "", onClick = listOf(navigateAction())),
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
        every { requestInformationProvider.getIfInScope() } returns null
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
        setUpMobileAppRequest()

        val component = buildCarousel(
            compilerContext(LayoutElement.Platform.APP),
            legacyCtaButton = ButtonElement(text = CTA_LABEL, onClick = listOf(navigateAction())),
            slateActionFallbackLabel = SLATE_ACTION_FALLBACK_LABEL,
        ).single()

        with(component.carouselComponent!!) {
            assertThat(tiles).hasSize(productTokens.size)
            assertThat(tiles.mapNotNull { it.buttonTile }).isEmpty()
            assertThat(ctaButton!!.text).isEqualTo(CTA_LABEL)
        }
    }

    private fun buildCarouselBuilder(): RecommenderProductCarouselBuilder {
        return RecommenderProductCarouselBuilder(
            tileResolver = testRecommenderProductTileResolver(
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
        carouselStyle: SDUICarouselComponentFactory.StyleSpec? = null,
        ctaButton: SDUIButton? = null,
        legacyCtaButton: ButtonElement? = null,
        slateActionFallbackLabel: String? = null,
    ): List<Component> =
        carouselBuilder.buildProductCarousel(
            context = context,
            data = carouselData(sampleProducts()),
            batch = batchReturning(sampleProducts()),
            title = TITLE,
            componentName = COMPONENT_NAME,
            componentContainerData = null,
            carouselStyle = carouselStyle,
            ctaButton = ctaButton,
            legacyCtaButton = legacyCtaButton,
            slateActionFallbackLabel = slateActionFallbackLabel,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = null),
        )

    private fun navigateAction(): Action = Action(navigate = NavigateAction(link = CTA_LINK))

    private fun stubSlateCarouselSetting(enabled: Boolean) {
        every { settings.get(retailerSession, SDUI_SLATE_CAROUSEL_261006) } returns enabled
    }

    private fun sampleProducts(): List<ProductForEnrichment> =
        productTokens.map { ProductForEnrichment(token = it, impressionId = "imp-${it.id}") }

    private fun batchReturning(
        products: List<ProductForEnrichment>,
        findSimilarProductsMetadata: ProductTileData.FindSimilarProductsMetadata? = null,
    ): TileBatch {
        val batch = mockk<TileBatch>()
        every { batch.isEmpty() } returns false
        every { batch.recoverProductTiles(products) } returns products.associateWith { product ->
            EnrichedProductTile(
                productTile = ProductTileData(
                    product = ProductTileData.Product(token = product.token.id),
                    findSimilarProductsMetadata = findSimilarProductsMetadata,
                ),
                brand = null,
                quickAddProductTile = null,
            )
        }
        return batch
    }

    private fun setUpMobileAppRequest() {
        val requestInformation = mockk<RequestInformation>(relaxed = true)
        every { requestInformation.isMobileApp } returns true
        every { requestInformationProvider.getIfInScope() } returns requestInformation
        val urlFactoryBuilder = mockk<UrlFactory.Builder>(relaxed = true)
        val urlFactory = mockk<UrlFactory>(relaxed = true)
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = any()) } returns urlFactory
        every { urlFactory.productPage(any(), any()) } returns
            HttpUrl.Builder().scheme("https").host("faire.com").build()
    }

    private fun carouselData(recoveryKeys: List<ProductForEnrichment>): RecommenderDataWithProductTiles =
        TestProductCarouselData(recoveryKeys = recoveryKeys)

    private fun compilerContext(platform: LayoutElement.Platform): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = mockk(relaxed = true)
        }.apply {
            setRequestId("test-request")
            setPlatform(platform)
        }
    }

    private data class TestProductCarouselData(
        override val recoveryKeys: List<ProductForEnrichment>,
    ) : RecommenderDataWithProductTiles {
        override val recommenderClassName: String = "RecommenderProductCarouselBuilderTest"
        override val onClickEventName: String = COMPONENT_NAME
        override val identifier: String? = null
        override val type: ComponentType = ComponentType.PRODUCT_TILE_CAROUSEL
        override val showVerticalImagery: Boolean? = null
    }
}
