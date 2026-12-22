package com.faire.layout.recommendations.sdui

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ComponentContainerData
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.server_driven_ui_converters.utils.LegacyCarouselStyleSlateConverter
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselCandidate
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselEligibilityResolver
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds an SDUI product-tile carousel [Component] for modernized product-carousel recommenders:
 * recovers and builds tiles via [RecommenderProductTileResolver], then wraps them in carousel chrome.
 *
 * When [buildProductCarousel] is called with null styles (the common case), the builder applies the
 * standard presentation: fractional 2.25 / 4.25 / 5 / 6 tile widths on every platform, with `XXL`
 * horizontal margins on web and edge-to-edge on mobile app. Callers that genuinely need
 * different chrome pass explicit styles, which are used **verbatim** — the builder does not apply
 * platform overrides to a caller-supplied style, so a surface needing per-platform custom styling
 * must branch on the platform itself.
 */
@Singleton
class RecommenderProductCarouselBuilder @Inject internal constructor(
    private val tileResolver: RecommenderProductTileResolver,
    private val slateEligibilityResolver: SlateCarouselEligibilityResolver,
    private val sessionDataProvider: SessionDataProvider,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) {
    /**
     * Returns a single styled carousel [Component], or an empty list when no tiles are recovered.
     *
     * [carouselStyle] / [componentContainerStyle] default to null, in which case the builder applies
     * the platform-appropriate default (see class docs). Pass explicit styles only to deviate; they
     * are used as-is with no platform adjustment.
     *
     * [onView] is attached to the component's container so callers don't post-process the result.
     * [subtitle], when non-null, renders below [title] as a `PARAGRAPH`-styled carousel subtitle,
     * matching the legacy `SDUICarouselComponentConverter` `descriptionText` → subtitle mapping.
     *
     * Set [ProductTileRenderingSpec.includeBrandInfo] to false on [tileRendering] for
     * single-brand surfaces (e.g. PDP mini-shop) where per-tile brand info should be omitted, matching
     * the legacy converter's single-brand handling.
     *
     * [tileRendering] carries the `renderableTileAdaptor` that emits `RenderableProductTile`s. The
     * adaptor is supplied by the caller rather than resolved here because this builder is shared
     * across ~18 carousels, so each surface gates its own adoption.
     *
     * When [SDUI_SLATE_CAROUSEL_261006] is on, carousels with a mappable fractional tiles-per-slide
     * emit Slate V2 fields only (`header` from [title], `itemsPerView` and `peekNextPercent` from
     * [LegacyCarouselStyleSlateConverter]), so 2.25 mobile tiles per slide maps to `itemsPerView` 2 plus a
     * `peekNextPercent` of 0.25.
     * Styles with a tile width but no mobile tiles-per-slide, and blank-titled carousels, stay on gen-1.
     * A header CTA without a visible label (e.g. the mobile arrow icon) keeps its Slate action, labelled with
     * [slateActionFallbackLabel] for accessibility; without that label it is dropped.
     * The setting is only assigned on view for Slate-eligible carousels in a retailer session.
     */
    fun buildProductCarousel(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        title: String,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        carouselStyle: SDUICarouselComponentFactory.StyleSpec? = null,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec? = null,
        titleType: TextStyleType = TextStyleType.PAGE_HEADER,
        subtitle: String? = null,
        viewOnTheWeb: Boolean = true,
        skipTileOnMissingBrand: Boolean = false,
        ctaButton: SDUIButton? = null,
        legacyCtaButton: ButtonElement? = null,
        onView: List<Action> = listOf(),
        slateActionFallbackLabel: String? = null,
        tileRendering: ProductTileRenderingSpec,
        impressionPath: String? = null,
        primaryNavigationContext: SDUIProductTileFactory.PdpReferenceContext? = null,
    ): List<Component> {
        val tiles = tileResolver.resolveProductTiles(
            context = context,
            data = data,
            batch = batch,
            variant = variant,
            viewOnTheWeb = viewOnTheWeb,
            skipTileOnMissingBrand = skipTileOnMissingBrand,
            tileRendering = tileRendering,
            primaryNavigationContext = primaryNavigationContext,
        )
        if (tiles.isEmpty()) return listOf()

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = componentName,
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = false,
            requestId = context.requestId,
            componentContainerData = componentContainerData,
            impressionPath = impressionPath,
        )
        val resolvedContainerStyle = componentContainerStyle ?: defaultContainerStyle(isMobileApp)
        val resolvedCarouselStyle = carouselStyle ?: STANDARD_PRODUCT_CAROUSEL_STYLE
        val slateCandidate = SlateCarouselCandidate(
            style = resolvedCarouselStyle,
            title = title,
            ctaButton = ctaButton,
            legacyCtaButton = legacyCtaButton,
            fallbackActionLabel = slateActionFallbackLabel,
        )
        val slateConfiguration = slateEligibilityResolver.resolve(
            candidate = slateCandidate,
            retailerSession = { RetailerSessionData.fromSessionData(sessionDataProvider.get()) },
            setting = SDUI_SLATE_CAROUSEL_261006,
        )
        val slate = slateConfiguration.slate
        if (slate != null) {
            return listOf(
                SDUICarouselComponentFactory.buildSlateComponent(
                    componentContainerStyle = resolvedContainerStyle,
                    header = SDUICarouselComponentFactory.SlateHeaderSpec(
                        title = title,
                        description = subtitle,
                    ),
                    itemsPerView = slate.sizing.itemsPerView,
                    peekNextPercent = slate.sizing.peekNextPercent,
                    tiles = tiles,
                    loggingData = loggingData,
                    action = slate.action,
                    onView = onView,
                    settingName = slateConfiguration.settingName,
                ),
            )
        }

        val component = SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = resolvedContainerStyle,
            carouselStyle = resolvedCarouselStyle,
            tiles = tiles,
            includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
            text = SDUICarouselComponentFactory.TextSpec(
                title = title.takeIf { it.isNotBlank() }?.let {
                    SDUITextFactory.createSDUIText(content = it, type = titleType)
                },
                subTitle = subtitle?.let {
                    SDUITextFactory.createSDUIText(content = it, type = TextStyleType.PARAGRAPH)
                },
            ),
            ctaButton = ctaButton,
            legacyCtaButton = legacyCtaButton,
            loggingData = loggingData,
            onView = onView,
            settingName = slateConfiguration.settingName,
        )

        return listOf(component)
    }

    companion object {
        val STANDARD_PRODUCT_CAROUSEL_STYLE: SDUICarouselComponentFactory.StyleSpec =
            SDUICarouselComponentFactory.STANDARD_PRODUCT_CAROUSEL_STYLE

        // Default horizontal margins for a standard product carousel: XXL on web (the legacy
        // non-category default), edge-to-edge on mobile app.
        private val WEB_CONTAINER_STYLE = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(tabletAndAbove = Spacing.XXL, desktopAndAbove = Spacing.XXL),
            ),
        )
        private val MOBILE_APP_CONTAINER_STYLE = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
            ),
        )

        fun defaultContainerStyle(
            isMobileApp: Boolean,
        ): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
            if (isMobileApp) MOBILE_APP_CONTAINER_STYLE else WEB_CONTAINER_STYLE
    }
}
