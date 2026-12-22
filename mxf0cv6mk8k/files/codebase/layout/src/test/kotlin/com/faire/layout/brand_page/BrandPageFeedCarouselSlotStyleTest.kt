package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ResponsiveValue
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImmersiveBrandTileFactory
import com.faire.layout.server_driven_ui_converters.utils.withBackgroundColor
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CarouselStyle.ComponentBorder
import com.faire.proto.data.CarouselStyle.ContentTileWidth
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.FlowLayout
import com.faire.proto.data.Image
import com.faire.proto.data.Layout
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.Radius
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.ServerColor
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.slate.foundations.Color
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val TILE = 0
private const val DIVIDER = 1
private const val CAROUSEL = 2
private const val ASSIGNMENT_CARRIER = 3

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedCarouselSlotStyleTest {
    @Test
    @Requirement("BPIS-34")
    fun `wrap shows one more whole tile per slide above mobile on a fractional carousel`() {
        val wrapped = wrapFeedCarousel(
            context = webFeedContext(),
            component = Component(
                carouselComponent = CarouselComponent(
                    style = CarouselStyle(
                        tileWidth = TileWidth(
                            fractional = FractionalTileWidth(
                                responsiveTilesPerSlide = ResponsiveFloat(
                                    mobileAndAbove = 2.25f,
                                    tabletAndAbove = 4.25f,
                                    desktopAndAbove = 5f,
                                    xLargeAndAbove = 6f,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThat(wrapped.carouselComponent!!.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide).isEqualTo(
            ResponsiveFloat(
                mobileAndAbove = 2.25f,
                tabletAndAbove = 5.25f,
                desktopAndAbove = 6f,
                xLargeAndAbove = 7f,
            ),
        )
    }

    @Test
    @Requirement("BPIS-34")
    fun `wrap shows one more item per view above mobile on a Slate carousel and keeps its peek`() {
        val wrapped = wrapFeedCarousel(
            context = appFeedContext(),
            component = Component(
                carouselComponent = CarouselComponent(
                    itemsPerView = ResponsiveInt(
                        mobileAndAbove = 2,
                        tabletAndAbove = 4,
                        desktopAndAbove = 5,
                        xLargeAndAbove = 6,
                    ),
                    peekNextPercent = 0.25f,
                ),
            ),
        )

        with(wrapped.carouselComponent!!) {
            assertThat(itemsPerView).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 5, desktopAndAbove = 6, xLargeAndAbove = 7),
            )
            assertThat(peekNextPercent).isEqualTo(0.25f)
        }
    }

    @Test
    @Requirement("BPIS-34")
    fun `wrap widens the tablet slide from the mobile count when the carousel sets only mobile`() {
        val wrapped = wrapFeedCarousel(
            context = appFeedContext(),
            component = Component(
                carouselComponent = CarouselComponent(itemsPerView = ResponsiveInt(mobileAndAbove = 2)),
            ),
        )

        assertThat(wrapped.carouselComponent!!.itemsPerView)
            .isEqualTo(ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 3))
    }

    @Test
    @Requirement("BPIS-34")
    fun `wrap keeps tile sizing unchanged for immersive brand tile carousels while keeping feed framing`() {
        val tilesPerSlide = ResponsiveFloat(
            mobileAndAbove = 1.3f,
            tabletAndAbove = 3.3f,
            desktopAndAbove = 5f,
            xLargeAndAbove = 5f,
        )
        val itemsPerView = ResponsiveInt(
            mobileAndAbove = 1,
            tabletAndAbove = 3,
            desktopAndAbove = 5,
            xLargeAndAbove = 5,
        )
        val immersiveTiles = listOf(
            SDUIImmersiveBrandTileFactory.buildTile(
                brandTile = BrandTile(),
                brandToken = "b_test",
                mainImage = Image(),
                brandImpressionId = "impression-b_test",
                insiderLabelTexts = listOf(),
                productImages = listOf(),
                productContainerDefinition = ProductContainerDefinition(),
                tilePosition = 0,
                onView = listOf(),
                onClick = listOf(),
            ),
        )
        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = "test_carousel",
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = false,
            requestId = "test-request",
        )
        val fractionalCarousel = SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            carouselStyle = SDUICarouselComponentFactory.StyleSpec(
                tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(responsiveTilesPerSlide = tilesPerSlide),
                ),
            ),
            tiles = immersiveTiles,
            text = SDUICarouselComponentFactory.TextSpec(),
            includeSDUITextSiblings = false,
            loggingData = loggingData,
        )
        val slateCarousel = SDUICarouselComponentFactory.buildSlateComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            itemsPerView = itemsPerView,
            tiles = immersiveTiles,
            loggingData = loggingData,
        )

        val wrappedWeb = BrandPageFeedCarouselSlotStyle.wrap(
            context = webFeedContext(),
            isGridImmersionEnabled = false,
            components = listOf(fractionalCarousel),
        )
        val wrappedApp = BrandPageFeedCarouselSlotStyle.wrap(
            context = appFeedContext(),
            isGridImmersionEnabled = false,
            components = listOf(slateCarousel),
        )

        assertThat(wrappedWeb).hasSize(3)
        assertTopFeedDivider(wrappedWeb.first(), viewports = mobileViewports)
        assertBottomFeedDivider(wrappedWeb.last(), viewports = mobileViewports)
        with(wrappedWeb[1].carouselComponent!!) {
            assertThat(style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide).isEqualTo(tilesPerSlide)
            assertThat(style!!.border).isEqualTo(outline)
        }
        assertThat(wrappedApp).hasSize(3)
        assertThat(wrappedApp[1].carouselComponent!!.itemsPerView).isEqualTo(itemsPerView)
    }

    @Test
    @Requirement("BPIS-34")
    fun `wrap leaves a content-width carousel's tile sizing to the client`() {
        val contentWidth = TileWidth(content = ContentTileWidth())

        val wrapped = wrapFeedCarousel(
            context = webFeedContext(),
            component = Component(
                carouselComponent = CarouselComponent(style = CarouselStyle(tileWidth = contentWidth)),
            ),
        )

        with(wrapped.carouselComponent!!) {
            assertThat(style!!.tileWidth).isEqualTo(contentWidth)
            assertThat(itemsPerView).isNull()
        }
    }

    @Test
    @Requirement("BPIS-27")
    fun `wrap leaves assignment placeholders unstyled`() {
        val spacer = Component(
            spacerComponent = SpacerComponent(verticalSpacing = Spacing.SPACING_NONE),
            onView = listOf(Action(assignSetting = AssignSettingAction(settingName = "test_setting"))),
        )
        val legacyNoOp = Component(layoutElement = LayoutElement(type = LayoutElement.Type.NO_OP_LAYOUT_ELEMENT))

        assertThat(
            BrandPageFeedCarouselSlotStyle.wrap(
                context = webFeedContext(),
                isGridImmersionEnabled = false,
                components = listOf(spacer),
            ),
        ).containsExactly(spacer)
        assertThat(
            BrandPageFeedCarouselSlotStyle.wrap(
                context = appFeedContext(),
                isGridImmersionEnabled = false,
                components = listOf(legacyNoOp),
            ),
        ).containsExactly(legacyNoOp)
    }

    @Test
    @Requirement("BPIS-27")
    fun `wrap outlines the web carousel on wider viewports and brackets it with mobile-only dividers`() {
        val carousel = Component(
            style = Component.ComponentStyle(
                topSpacing = ownTopSpacing,
                bottomSpacing = ownBottomSpacing,
                responsiveHorizontalSpacing = ownHorizontalSpacing,
            ).withBackgroundColor(ServerColor(slateColor = Color.SURFACE_SECONDARY)),
            carouselComponent = CarouselComponent(style = CarouselStyle(tileSpacing = Spacing.R)),
        )

        val wrapped = BrandPageFeedCarouselSlotStyle.wrap(
            context = webFeedContext(),
            isGridImmersionEnabled = false,
            components = listOf(carousel),
        )

        assertThat(wrapped).hasSize(3)
        assertTopFeedDivider(wrapped.first(), viewports = mobileViewports)
        val slot = wrapped[1]
        assertThat(slot.viewports).isEmpty()
        with(slot.style!!) {
            assertThat(backgroundColor).isNull()
            assertThat(backgroundServerColor).isNull()
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(topSpacing).isNull()
            assertThat(bottomSpacing).isNull()
            assertThat(responsiveTopSpacing).isEqualTo(noSpacing)
            assertThat(responsiveBottomSpacing).isEqualTo(noSpacing)
            assertThat(responsiveHorizontalSpacing).isEqualTo(noSpacing)
        }
        with(slot.carouselComponent!!.style!!) {
            assertThat(border).isEqualTo(outline)
            assertThat(cornerRadius).isEqualTo(Radius.RADIUS_M)
            assertThat(tileSpacing).isEqualTo(Spacing.R)
        }
        assertBottomFeedDivider(wrapped.last(), viewports = mobileViewports)
    }

    @Test
    @Requirement("BPIS-27")
    fun `wrap keeps the web carousel's mobile horizontal spacing under grid immersion`() {
        val carousel = Component(
            style = Component.ComponentStyle(responsiveHorizontalSpacing = immersedHorizontalSpacing),
            carouselComponent = CarouselComponent(),
        )

        val wrapped = BrandPageFeedCarouselSlotStyle.wrap(
            context = webFeedContext(),
            isGridImmersionEnabled = true,
            components = listOf(carousel),
        )

        assertThat(wrapped[1].style!!.responsiveHorizontalSpacing).isEqualTo(
            ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.SPACING_NONE),
        )
    }

    @Test
    @Requirement("BPIS-27")
    fun `wrap shows a non-carousel web slot flush on mobile and in the secondary band on wider viewports`() {
        val component = Component(
            style = Component.ComponentStyle(responsiveHorizontalSpacing = ownHorizontalSpacing)
                .withBackgroundColor(ServerColor(slateColor = Color.SURFACE_PRIMARY)),
        )

        val wrapped = BrandPageFeedCarouselSlotStyle.wrap(
            context = webFeedContext(),
            isGridImmersionEnabled = false,
            components = listOf(component),
        )

        assertThat(wrapped).hasSize(4)
        assertTopFeedDivider(wrapped.first(), viewports = mobileViewports)
        with(wrapped[1]) {
            assertThat(viewports).isEqualTo(mobileViewports)
            assertThat(style!!.backgroundColor).isNull()
            assertThat(style!!.backgroundServerColor).isNull()
            assertThat(style!!.responsiveTopSpacing).isEqualTo(noSpacing)
            assertThat(style!!.responsiveBottomSpacing).isEqualTo(noSpacing)
            assertThat(style!!.responsiveHorizontalSpacing).isEqualTo(noSpacing)
        }
        val widerSlot = wrapped[2]
        assertThat(widerSlot.viewports).isEqualTo(widerViewports)
        with(widerSlot.style!!) {
            assertThat(backgroundColor).isEqualTo(ColorTokenKey.CORE_BACKGROUND_SECONDARY)
            assertThat(backgroundServerColor).isEqualTo(ServerColor(slateColor = Color.SURFACE_SECONDARY))
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(responsiveTopSpacing).isEqualTo(slotPadding)
            assertThat(responsiveBottomSpacing).isEqualTo(slotPadding)
            assertThat(responsiveHorizontalSpacing).isEqualTo(slotPadding)
        }
        assertBottomFeedDivider(wrapped.last(), viewports = mobileViewports)
    }

    @Test
    @Requirement("BPIS-27")
    fun `wrap puts ungated dividers above and below the slot on the mobile app feed`() {
        val carousel = Component(
            style = Component.ComponentStyle(responsiveHorizontalSpacing = immersedHorizontalSpacing)
                .withBackgroundColor(ServerColor(slateColor = Color.SURFACE_PRIMARY)),
            carouselComponent = CarouselComponent(),
        )

        val wrapped = BrandPageFeedCarouselSlotStyle.wrap(
            context = appFeedContext(),
            isGridImmersionEnabled = false,
            components = listOf(carousel),
        )

        assertThat(wrapped).hasSize(3)
        assertTopFeedDivider(wrapped.first(), viewports = listOf())
        val slot = wrapped[1]
        assertThat(slot.viewports).isEmpty()
        assertThat(slot.carouselComponent!!.style).isNull()
        with(slot.style!!) {
            assertThat(backgroundColor).isNull()
            assertThat(backgroundServerColor).isNull()
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(responsiveTopSpacing).isEqualTo(noSpacing)
            assertThat(responsiveBottomSpacing).isEqualTo(noSpacing)
            assertThat(responsiveHorizontalSpacing).isEqualTo(noSpacing)
        }
        assertBottomFeedDivider(wrapped.last(), viewports = listOf())
    }

    @Test
    @Requirement("BPIS-27")
    fun `componentsPerCarouselSlot reserves dividers on every app viewport and only on mobile web`() {
        assertThat(BrandPageFeedCarouselSlotStyle.componentsPerCarouselSlot(recommenderCount = 2, isMobileApp = true))
            .isEqualTo(ResponsiveValue.uniform(6))
        assertThat(BrandPageFeedCarouselSlotStyle.componentsPerCarouselSlot(recommenderCount = 2, isMobileApp = false))
            .isEqualTo(
                ResponsiveValue.responsive(
                    mobileAndAbove = 6,
                    tabletAndAbove = 2,
                    desktopAndAbove = 2,
                    xLargeAndAbove = 2,
                ),
            )
    }

    @Test
    @Requirement("BPIS-27")
    fun `collapseStackedDividers keeps one divider between stacked carousels in each viewport`() {
        val layoutComponents = layoutComponents(
            mobileIndexes = listOf(TILE, DIVIDER, CAROUSEL, DIVIDER, DIVIDER, CAROUSEL, DIVIDER),
            tabletIndexes = listOf(DIVIDER, CAROUSEL, DIVIDER, DIVIDER, TILE, DIVIDER, CAROUSEL, DIVIDER),
            desktopIndexes = listOf(TILE, DIVIDER, DIVIDER, CAROUSEL, DIVIDER, CAROUSEL, DIVIDER),
            xLargeIndexes = listOf(DIVIDER, DIVIDER, CAROUSEL, TILE, CAROUSEL, DIVIDER, DIVIDER),
        )

        val configs = BrandPageFeedCarouselSlotStyle.collapseStackedDividers(layoutComponents)!!
            .layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!

        with(configs) {
            assertViewportIndexes(mobileAndAbove, TILE, DIVIDER, CAROUSEL, DIVIDER, CAROUSEL, DIVIDER)
            assertViewportIndexes(tabletAndAbove, DIVIDER, CAROUSEL, DIVIDER, TILE, DIVIDER, CAROUSEL, DIVIDER)
            assertViewportIndexes(desktopAndAbove, TILE, DIVIDER, CAROUSEL, DIVIDER, CAROUSEL, DIVIDER)
            assertViewportIndexes(xLargeAndAbove, DIVIDER, CAROUSEL, TILE, CAROUSEL, DIVIDER)
        }
    }

    @Test
    @Requirement("BPIS-27")
    fun `collapseStackedDividers collapses dividers around an invisible assignment spacer`() {
        val layoutComponents = layoutComponents(
            mobileIndexes = listOf(CAROUSEL, DIVIDER, ASSIGNMENT_CARRIER, DIVIDER, CAROUSEL, DIVIDER),
            tabletIndexes = listOf(TILE, ASSIGNMENT_CARRIER, DIVIDER, CAROUSEL),
        )

        val configs = BrandPageFeedCarouselSlotStyle.collapseStackedDividers(layoutComponents)!!
            .layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!

        with(configs) {
            assertViewportIndexes(mobileAndAbove, CAROUSEL, DIVIDER, ASSIGNMENT_CARRIER, CAROUSEL, DIVIDER)
            assertViewportIndexes(tabletAndAbove, TILE, ASSIGNMENT_CARRIER, DIVIDER, CAROUSEL)
        }
    }

    @Test
    @Requirement("BPIS-27")
    fun `collapseStackedDividers leaves a layout without dividers unchanged`() {
        val layoutComponents = layoutComponents(
            mobileIndexes = listOf(TILE, CAROUSEL, CAROUSEL, TILE),
            tabletIndexes = listOf(TILE, CAROUSEL, TILE),
        )

        assertThat(BrandPageFeedCarouselSlotStyle.collapseStackedDividers(layoutComponents))
            .isEqualTo(layoutComponents)
    }

    @Test
    @Requirement("BPIS-27")
    fun `wrap adds no dividers for an empty slot`() {
        assertThat(
            BrandPageFeedCarouselSlotStyle.wrap(
                context = appFeedContext(),
                isGridImmersionEnabled = false,
                components = listOf(),
            ),
        ).isEmpty()
        assertThat(
            BrandPageFeedCarouselSlotStyle.wrap(
                context = webFeedContext(),
                isGridImmersionEnabled = false,
                components = listOf(),
            ),
        ).isEmpty()
    }

    private fun wrapFeedCarousel(context: LayoutCompilerContext, component: Component): Component =
        BrandPageFeedCarouselSlotStyle.wrap(
            context = context,
            isGridImmersionEnabled = false,
            components = listOf(component),
        ).single { it.carouselComponent != null }

    private fun appFeedContext(): LayoutCompilerContext = webFeedContext().setPlatform(Platform.APP)

    private fun webFeedContext(): LayoutCompilerContext = UnimplementedLayoutCompilerContext()

    private fun assertTopFeedDivider(component: Component, viewports: List<WebClientSize>) =
        assertFeedDivider(component, viewports, topSpacing = dividerOuterPadding, bottomSpacing = noSpacing)

    private fun assertBottomFeedDivider(component: Component, viewports: List<WebClientSize>) =
        assertFeedDivider(component, viewports, topSpacing = noSpacing, bottomSpacing = dividerOuterPadding)

    private fun assertFeedDivider(
        component: Component,
        viewports: List<WebClientSize>,
        topSpacing: ResponsiveSpacing,
        bottomSpacing: ResponsiveSpacing,
    ) {
        with(component) {
            assertThat(dividerComponent).isNotNull()
            assertThat(this.viewports).isEqualTo(viewports)
            assertThat(style!!.responsiveTopSpacing).isEqualTo(topSpacing)
            assertThat(style!!.responsiveBottomSpacing).isEqualTo(bottomSpacing)
        }
    }

    private fun assertViewportIndexes(viewportConfigs: List<ResponsiveComponentLayoutConfig>, vararg expected: Int) {
        assertThat(viewportConfigs.map { it.componentIndex }).containsExactly(*expected.toTypedArray())
    }

    private fun layoutComponents(
        mobileIndexes: List<Int>,
        tabletIndexes: List<Int>,
        desktopIndexes: List<Int> = listOf(),
        xLargeIndexes: List<Int> = listOf(),
    ): LayoutComponents {
        val configs = { indexes: List<Int> -> indexes.map { ResponsiveComponentLayoutConfig(componentIndex = it) } }
        return LayoutComponents(
            components = listOf(
                Component(),
                Component(dividerComponent = DividerComponent()),
                Component(carouselComponent = CarouselComponent()),
                Component(
                    spacerComponent = SpacerComponent(verticalSpacing = Spacing.SPACING_NONE),
                    onView = listOf(Action(assignSetting = AssignSettingAction(settingName = "test_setting"))),
                ),
            ),
            layout = Layout(
                flowLayout = FlowLayout(
                    responsiveComponentLayoutConfigs = ResponsiveComponentLayoutConfigs(
                        mobileAndAbove = configs(mobileIndexes),
                        tabletAndAbove = configs(tabletIndexes),
                        desktopAndAbove = configs(desktopIndexes),
                        xLargeAndAbove = configs(xLargeIndexes),
                    ),
                ),
            ),
        )
    }

    private val slotPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)
    private val dividerOuterPadding = ResponsiveSpacing(mobileAndAbove = Spacing.XXS)
    private val mobileViewports = listOf(WebClientSize.MOBILE)
    private val widerViewports = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
    private val noSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
    private val outline = ComponentBorder(
        color = ServerColor(slateColor = Color.BORDER_MUTED),
        viewports = widerViewports,
    )
    private val immersedHorizontalSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.R)
    private val ownTopSpacing = Spacing.XS
    private val ownBottomSpacing = Spacing.XL
    private val ownHorizontalSpacing = ResponsiveSpacing(tabletAndAbove = Spacing.XXL)
}
