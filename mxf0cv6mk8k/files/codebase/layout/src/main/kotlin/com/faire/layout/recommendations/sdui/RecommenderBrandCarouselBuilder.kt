package com.faire.layout.recommendations.sdui

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ComponentContainerData
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselCandidate
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselEligibilityResolver
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.LoopBehavior.DEFAULT_LOOP_BEHAVIOR
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.ImageOrIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds an SDUI brand-tile carousel [Component] for modernized brand-carousel recommenders:
 * recovers and builds tiles via [RecommenderBrandTileResolver], then wraps them in carousel chrome.
 * The brand-carousel analog of [RecommenderProductCarouselBuilder].
 *
 * When [buildBrandCarousel] is called with null styles (the common case), the builder applies the
 * standard platform-appropriate presentation matching the legacy `SDUICarouselComponentConverter`
 * for brand tiles: on web, fractional 2 / 4 / 5 / 6 tile widths with `XXL` horizontal margins; on
 * mobile app, content-sized tiles (no explicit width) rendered edge-to-edge. Callers that genuinely
 * need different chrome pass explicit styles, which are used verbatim — the builder does not apply
 * platform overrides to a caller-supplied style.
 */
@Singleton
class RecommenderBrandCarouselBuilder @Inject internal constructor(
    private val tileResolver: RecommenderBrandTileResolver,
    private val slateEligibilityResolver: SlateCarouselEligibilityResolver,
    private val sessionDataProvider: SessionDataProvider,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) {
    /**
     * Returns a single styled carousel [Component], or an empty list when no tiles are recovered.
     *
     * [carouselStyle] / [componentContainerStyle] default to null, in which case the builder applies
     * the platform-appropriate default (see class docs). Pass explicit styles only to deviate.
     *
     * [prebuiltTiles] replaces the tiles otherwise resolved from [data], for callers that build the tiles themselves.
     */
    fun buildBrandCarousel(
        context: LayoutCompilerContext,
        data: RecommenderDataWithBrandTiles,
        batch: BatchContext,
        title: String,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        variant: Tile.SduiBrandTileVariant = Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE,
        carouselStyle: SDUICarouselComponentFactory.StyleSpec? = null,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec? = null,
        titleType: TextStyleType = TextStyleType.PAGE_HEADER,
        subtitle: String? = null,
        tagline: String? = null,
        ctaButton: SDUIButton? = null,
        titlePrefixIcon: FaireIcon? = null,
        legacyCtaButton: ButtonElement? = null,
        viewOnTheWeb: Boolean = true,
        viewports: List<WebClientSize> = listOf(),
        onView: List<Action> = listOf(),
        prebuiltTiles: List<Tile>? = null,
    ): List<Component> {
        val tiles = prebuiltTiles ?: tileResolver.resolveBrandTiles(
            context = context,
            data = data,
            batch = batch,
            variant = variant,
            viewOnTheWeb = viewOnTheWeb,
        )
        if (tiles.isEmpty()) return listOf()

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = componentName,
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = false,
            requestId = context.requestId,
            componentContainerData = componentContainerData,
        )
        val resolvedContainerStyle = componentContainerStyle ?: defaultContainerStyle(isMobileApp)
        val resolvedCarouselStyle = carouselStyle ?: defaultCarouselStyle(isMobileApp)
        val slateCandidate = SlateCarouselCandidate(
            style = resolvedCarouselStyle,
            title = title,
            ctaButton = ctaButton,
            legacyCtaButton = legacyCtaButton,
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
                    viewports = viewports,
                    onView = onView,
                    settingName = slateConfiguration.settingName,
                ),
            )
        }

        val titlePrefix = titlePrefixIcon?.let { icon ->
            ImageOrIcon(icon = icon, imageOrIconSize = icon.iconSize)
        }
        val component = SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = resolvedContainerStyle,
            carouselStyle = resolvedCarouselStyle,
            tiles = tiles,
            includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
            text = SDUICarouselComponentFactory.TextSpec(
                title = SDUITextFactory.createSDUIText(content = title, type = titleType),
                subTitle = subtitle?.let {
                    SDUITextFactory.createSDUIText(content = it, type = TextStyleType.PARAGRAPH)
                },
                tagline = tagline?.let {
                    SDUITextFactory.createSDUIText(content = it, type = TextStyleType.PARAGRAPH)
                },
            ),
            ctaButton = ctaButton,
            loggingData = loggingData,
            viewports = viewports,
            onView = onView,
            titlePrefix = titlePrefix,
            legacyCtaButton = legacyCtaButton,
            settingName = slateConfiguration.settingName,
        )

        return listOf(component)
    }

    companion object {
        /**
         * Canonical brand-carousel presentation matching `SDUICarouselComponentConversionHelper`
         * for `LayoutElementTokenType.BRAND`: looped, primary navigation control, responsive tile
         * spacing (`XS` mobile / `R` tablet+), and 2 / 4 / 5 / 6 tiles per slide on web. Parity
         * tests allow-list `responsiveTileSpacing` when legacy leaves it unset.
         */
        val STANDARD_BRAND_CAROUSEL_STYLE: SDUICarouselComponentFactory.StyleSpec =
            SDUICarouselComponentFactory.StyleSpec(
                tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Responsive(
                    ResponsiveSpacing(
                        mobileAndAbove = Spacing.XS,
                        tabletAndAbove = Spacing.R,
                    ),
                ),
                navigationControl = NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL,
                loopBehavior = DEFAULT_LOOP_BEHAVIOR,
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(
                        responsiveTilesPerSlide = ResponsiveFloat(
                            mobileAndAbove = 2f,
                            tabletAndAbove = 4f,
                            desktopAndAbove = 5f,
                            xLargeAndAbove = 6f,
                        ),
                    ),
                ),
            )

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

        private fun defaultCarouselStyle(isMobileApp: Boolean): SDUICarouselComponentFactory.StyleSpec =
            if (isMobileApp) STANDARD_BRAND_CAROUSEL_STYLE.copy(tileWidth = null) else STANDARD_BRAND_CAROUSEL_STYLE

        private fun defaultContainerStyle(
            isMobileApp: Boolean,
        ): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
            if (isMobileApp) MOBILE_APP_CONTAINER_STYLE else WEB_CONTAINER_STYLE
    }
}
