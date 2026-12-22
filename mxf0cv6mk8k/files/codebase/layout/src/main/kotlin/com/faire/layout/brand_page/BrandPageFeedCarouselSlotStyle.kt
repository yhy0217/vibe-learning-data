package com.faire.layout.brand_page

import com.faire.layout.ResponsiveValue
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIDividerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.withBackgroundColor
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.CarouselStyle.ComponentBorder
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Platform
import com.faire.proto.data.Radius
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color

internal object BrandPageFeedCarouselSlotStyle {
    private const val DIVIDERS_PER_SLOT = 2
    internal const val EXTRA_TILES_PER_SLIDE = 1
    private const val DIVIDER_COMPONENT_NAME = "brand_page_feed_carousel_divider"

    private val MOBILE_VIEWPORTS = listOf(WebClientSize.MOBILE)
    private val WIDER_VIEWPORTS = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
    private val SLOT_PADDING = ResponsiveSpacing(
        mobileAndAbove = Spacing.R,
        tabletAndAbove = Spacing.L,
    )
    private val DIVIDER_OUTER_PADDING = ResponsiveSpacing(mobileAndAbove = Spacing.XXS)
    private val NO_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
    private val OUTLINE = ComponentBorder(
        color = ServerColor(slateColor = Color.BORDER_MUTED),
        viewports = WIDER_VIEWPORTS,
    )

    fun componentsPerCarouselSlot(recommenderCount: Int, isMobileApp: Boolean): ResponsiveValue<Int> {
        val withDividers = recommenderCount * (1 + DIVIDERS_PER_SLOT)
        if (isMobileApp) {
            return ResponsiveValue.uniform(withDividers)
        }
        return ResponsiveValue.responsive(
            mobileAndAbove = withDividers,
            tabletAndAbove = recommenderCount,
            desktopAndAbove = recommenderCount,
            xLargeAndAbove = recommenderCount,
        )
    }

    fun wrap(
        context: LayoutCompilerContext,
        isGridImmersionEnabled: Boolean,
        components: List<Component>,
    ): List<Component> {
        if (components.isEmpty() || components.all { isAssignmentPlaceholder(it) }) {
            return components
        }
        val isSectionPadded = !isGridImmersionEnabled
        val topDivider = buildDivider(context, topSpacing = DIVIDER_OUTER_PADDING, bottomSpacing = NO_SPACING)
        val bottomDivider = buildDivider(context, topSpacing = NO_SPACING, bottomSpacing = DIVIDER_OUTER_PADDING)
        if (context.platform == Platform.APP) {
            return listOf(topDivider) +
                components.map { wrapBetweenDividers(withExtraTiles(it), isSectionPadded) } +
                bottomDivider
        }
        return listOf(topDivider.copy(viewports = MOBILE_VIEWPORTS)) +
            components.flatMap { wrapForWeb(it, isSectionPadded) } +
            bottomDivider.copy(viewports = MOBILE_VIEWPORTS)
    }

    fun collapseStackedDividers(layoutComponents: LayoutComponents?): LayoutComponents? {
        val layout = layoutComponents?.layout ?: return layoutComponents
        val flowLayout = layout.flowLayout ?: return layoutComponents
        val configs = flowLayout.responsiveComponentLayoutConfigs ?: return layoutComponents
        val components = layoutComponents.components
        val collapse = { viewportConfigs: List<ResponsiveComponentLayoutConfig> ->
            var previousIsDivider = false
            viewportConfigs.filter { config ->
                if (isInvisibleAssignmentSpacer(components, config)) return@filter true
                val isDivider = isDivider(components, config)
                val keep = !(isDivider && previousIsDivider)
                previousIsDivider = isDivider
                keep
            }
        }
        return layoutComponents.copy(
            layout = layout.copy(
                flowLayout = flowLayout.copy(
                    responsiveComponentLayoutConfigs = configs.copy(
                        mobileAndAbove = collapse(configs.mobileAndAbove),
                        tabletAndAbove = collapse(configs.tabletAndAbove),
                        desktopAndAbove = collapse(configs.desktopAndAbove),
                        xLargeAndAbove = collapse(configs.xLargeAndAbove),
                    ),
                ),
            ),
        )
    }

    private fun withExtraTiles(component: Component): Component {
        val carousel = component.carouselComponent ?: return component
        if (carousel.hasImmersiveBrandTiles()) return component
        return component.copy(carouselComponent = withExtraTilesPerSlide(carousel))
    }

    private fun CarouselComponent.hasImmersiveBrandTiles(): Boolean =
        tiles.any { it.immersiveBrandTile != null }

    private fun isInvisibleAssignmentSpacer(
        components: List<Component>,
        config: ResponsiveComponentLayoutConfig,
    ): Boolean {
        val component = config.componentIndex?.let { components.getOrNull(it) } ?: return false
        return isInvisibleAssignmentSpacer(component)
    }

    private fun isInvisibleAssignmentSpacer(component: Component): Boolean {
        return component.spacerComponent?.verticalSpacing == Spacing.SPACING_NONE && component.onView.isNotEmpty()
    }

    private fun isAssignmentPlaceholder(component: Component): Boolean {
        return isInvisibleAssignmentSpacer(component) ||
            component.layoutElement?.type == LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
    }

    private fun isDivider(components: List<Component>, config: ResponsiveComponentLayoutConfig): Boolean {
        val index = config.componentIndex ?: return false
        return components.getOrNull(index)?.dividerComponent != null
    }

    private fun buildDivider(
        context: LayoutCompilerContext,
        topSpacing: ResponsiveSpacing,
        bottomSpacing: ResponsiveSpacing,
    ): Component {
        return SDUIDividerComponentFactory.buildComponent(
            verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                responsiveTopSpacing = topSpacing,
                responsiveBottomSpacing = bottomSpacing,
            ),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = DIVIDER_COMPONENT_NAME,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
        )
    }

    private fun withExtraTilesPerSlide(carousel: CarouselComponent): CarouselComponent {
        val tileWidth = carousel.style?.tileWidth
        val fractional = tileWidth?.fractional
        val tilesPerSlide = fractional?.responsiveTilesPerSlide
        return SDUICarouselComponentFactory.replaceSizing(
            carouselComponent = carousel,
            tileWidth = if (tilesPerSlide == null) {
                tileWidth
            } else {
                tileWidth.copy(fractional = fractional.copy(responsiveTilesPerSlide = withExtraTiles(tilesPerSlide)))
            },
            itemsPerView = carousel.itemsPerView?.let { withExtraTiles(it) },
        )
    }

    private fun withExtraTiles(tilesPerSlide: ResponsiveFloat): ResponsiveFloat {
        val extra = EXTRA_TILES_PER_SLIDE.toFloat()
        return tilesPerSlide.copy(
            tabletAndAbove = (tilesPerSlide.tabletAndAbove ?: tilesPerSlide.mobileAndAbove)?.plus(extra),
            desktopAndAbove = tilesPerSlide.desktopAndAbove?.plus(extra),
            xLargeAndAbove = tilesPerSlide.xLargeAndAbove?.plus(extra),
            xxLargeAndAbove = tilesPerSlide.xxLargeAndAbove?.plus(extra),
        )
    }

    private fun withExtraTiles(itemsPerView: ResponsiveInt): ResponsiveInt = itemsPerView.copy(
        tabletAndAbove = (itemsPerView.tabletAndAbove ?: itemsPerView.mobileAndAbove)?.plus(EXTRA_TILES_PER_SLIDE),
        desktopAndAbove = itemsPerView.desktopAndAbove?.plus(EXTRA_TILES_PER_SLIDE),
        xLargeAndAbove = itemsPerView.xLargeAndAbove?.plus(EXTRA_TILES_PER_SLIDE),
    )

    private fun wrapForWeb(component: Component, isSectionPadded: Boolean): List<Component> {
        val sized = withExtraTiles(component)
        if (sized.carouselComponent != null) {
            return listOf(wrapInOutline(sized, webCarouselHorizontalSpacing(sized, isSectionPadded)))
        }
        return listOf(
            wrapBetweenDividers(sized, isSectionPadded).copy(viewports = MOBILE_VIEWPORTS),
            wrapInBand(sized).copy(viewports = WIDER_VIEWPORTS),
        )
    }

    private fun webCarouselHorizontalSpacing(component: Component, isSectionPadded: Boolean): ResponsiveSpacing {
        if (isSectionPadded) {
            return NO_SPACING
        }
        val style = component.style
        val mobileSpacing = style?.responsiveHorizontalSpacing?.mobileAndAbove
            ?: style?.horizontalSpacing
            ?: Spacing.SPACING_NONE
        return ResponsiveSpacing(mobileAndAbove = mobileSpacing, tabletAndAbove = Spacing.SPACING_NONE)
    }

    private fun wrapBetweenDividers(component: Component, isSectionPadded: Boolean): Component {
        val style = component.style ?: Component.ComponentStyle()
        return component.copy(
            style = style.withBackgroundColor(null).copy(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = null,
                responsiveTopSpacing = NO_SPACING,
                bottomSpacing = null,
                responsiveBottomSpacing = NO_SPACING,
                horizontalSpacing = if (isSectionPadded) null else style.horizontalSpacing,
                responsiveHorizontalSpacing = if (isSectionPadded) NO_SPACING else style.responsiveHorizontalSpacing,
            ),
        )
    }

    private fun wrapInBand(component: Component): Component {
        val style = component.style ?: Component.ComponentStyle()
        return component.copy(
            style = style.withBackgroundColor(ServerColor(slateColor = Color.SURFACE_SECONDARY)).copy(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = null,
                responsiveTopSpacing = SLOT_PADDING,
                bottomSpacing = null,
                responsiveBottomSpacing = SLOT_PADDING,
                horizontalSpacing = null,
                responsiveHorizontalSpacing = SLOT_PADDING,
            ),
        )
    }

    private fun wrapInOutline(component: Component, responsiveHorizontalSpacing: ResponsiveSpacing): Component {
        val style = component.style ?: Component.ComponentStyle()
        val carousel = component.carouselComponent
        val carouselStyle = carousel?.style ?: CarouselStyle()
        return component.copy(
            style = style.withBackgroundColor(null).copy(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = null,
                responsiveTopSpacing = NO_SPACING,
                bottomSpacing = null,
                responsiveBottomSpacing = NO_SPACING,
                horizontalSpacing = null,
                responsiveHorizontalSpacing = responsiveHorizontalSpacing,
            ),
            carouselComponent = carousel?.copy(
                style = carouselStyle.copy(
                    border = OUTLINE,
                    cornerRadius = Radius.RADIUS_M,
                ),
            ),
        )
    }
}
