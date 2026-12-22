package com.faire.layout.homepage.relevance_recommenders.jump_back_in_recommenders

import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.layout.BrandForEnrichment
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.OnClickEventNames
import com.faire.layout.recommendations.FromYourMarketListRecommendationService
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.TokenForPromotionalEvent
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.LoopBehavior.DEFAULT_LOOP_BEHAVIOR
import com.faire.proto.data.CarouselStyle.LoopBehavior.NO_LOOP
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ConfigurableLayoutElementColors
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.logging.BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.BrandSurfaceContainer.HOME_MARKET_LIST_CAROUSEL
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAIN_TEXT_STRING_KEY = "layout.market_homepage_from_your_market_list.main"
private const val CTA_TEXT_STRING_KEY = "layout.market_homepage_from_your_market_list.cta"
private const val MULTI_USER_MAIN_TEXT_STRING_KEY =
    "layout.market_homepage_from_your_market_list.multi_users_retailer_main"
private const val CAROUSEL_BUTTON_CONTENT_DESCRIPTION = "CAROUSEL_CTA_BUTTON"

/**
 * Emits the markets-homepage "From Your Market List" carousel as an SDUI [Component] directly.
 * Shares offline fetch with [FromYourMarketListRecommendationService].
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class FromYourMarketListSduiRecommenderV2 @Inject internal constructor(
    private val fromYourMarketListRecommendationService: FromYourMarketListRecommendationService,
    private val promotionalEventsService: PromotionalEventsService,
    private val brandCarouselBuilder: RecommenderBrandCarouselBuilder,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val slateDesignTokenConverter: SlateDesignTokenConverter,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
) : IdentifierBasedComponentRecommender<FromYourMarketListUpdatedData, FromYourMarketListUpdatedData> {

    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<FromYourMarketListUpdatedData>? {
        val retailerToken = context.retailerToken ?: return null
        val carousel = fromYourMarketListRecommendationService.resolveCarousel(context, retailerToken) ?: return null

        return listOf(
            FromYourMarketListUpdatedData(
                onClickEventName = OnClickEventNames.FROM_YOUR_MARKET_LIST,
                identifier = identifier,
                type = ComponentType.SMALL_MAKER_TILE_CAROUSEL,
                recoveryKeys = carousel.brandTokens.map { BrandForEnrichment(token = it) },
                promotionalEventType = carousel.promotionalEventType,
                marketListLayoutElementColors = carousel.marketListLayoutElementColors,
                marketPrefixIconType = carousel.marketPrefixIconType,
                loggingData = carousel.loggingData,
            ),
        )
    }

    override fun update(
        context: LayoutCompilerContext,
        data: FromYourMarketListUpdatedData,
    ): FromYourMarketListUpdatedData? {
        if (RetailerSessionData.fromSessionData(context.sessionData) == null) return null

        // Resolve the market title prefix icon at serve time (matching legacy finalizeSDUIComponent) so
        // it reflects the currently-featured promotional event rather than the value baked at offline
        // generation, which can go stale between the nightly generation and the request.
        val marketPrefixIconType = promotionalEventsService.getFeaturedPromotionalEvent(
            token = TokenForPromotionalEvent.fromNullableRetailerToken(context.retailerTokenOptional),
        )?.promotionalEvent?.style?.componentTitlePrefixIconType

        return data.copy(
            isMultiUserRetailer = context.isMultiUserRetailer,
            marketPrefixIconType = marketPrefixIconType,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: FromYourMarketListUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val title = if (data.isMultiUserRetailer) {
            layoutElementTranslator.get(MULTI_USER_MAIN_TEXT_STRING_KEY)
        } else {
            layoutElementTranslator.get(MAIN_TEXT_STRING_KEY)
        }
        val ctaText = layoutElementTranslator.get(CTA_TEXT_STRING_KEY)
        val ctaLink = "/markets/${data.promotionalEventType}/all-specials/my-market-list"

        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isMobile = requestInformation?.isWebMobile == true || requestInformation?.isMobileApp == true
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val useCondensedResponsiveMobileTiles = retailerSessionData?.let {
            settings.get(it, RESPONSIVE_MOBILE_TILE_WIDTH_260306)
        } ?: false

        val carouselBackgroundHex = data.marketListLayoutElementColors?.backgroundColor
        val carouselBackgroundColor = slateDesignTokenConverter.convertBackgroundColor(carouselBackgroundHex)
        val carouselBackgroundServerColor = slateDesignTokenConverter.convertBackgroundServerColor(carouselBackgroundHex)
        val loopBehavior = if (!isMobileApp) NO_LOOP else DEFAULT_LOOP_BEHAVIOR
        val tileWidth = resolveTileWidth(isMobileApp, useCondensedResponsiveMobileTiles)
        val titlePrefixIcon = data.marketPrefixIconType?.let { iconType ->
            FaireIcon(
                type = iconType,
                iconSize = Sizing.SIZING_M,
                colorToken = ColorTokenKey.CORE_BADGE_ICON_MARKET,
            )
        }

        return brandCarouselBuilder.buildBrandCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = OnClickEventNames.FROM_YOUR_MARKET_LIST,
            componentContainerData = ComponentContainerData.forBrand(
                brandSurfaceContainer = HOME_MARKET_LIST_CAROUSEL,
                brandContainerVariant = BRAND_CONTAINER_VARIANT_EMPTY,
            ),
            carouselStyle = SDUICarouselComponentFactory.StyleSpec(
                tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Unset,
                backgroundColor = carouselBackgroundColor,
                navigationControl = NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL,
                loopBehavior = loopBehavior,
                tileWidth = tileWidth,
            ),
            componentContainerStyle = resolveComponentContainerStyle(
                isMobileApp = isMobileApp,
                backgroundColor = carouselBackgroundServerColor,
            ),
            titlePrefixIcon = titlePrefixIcon,
            legacyCtaButton = buildCtaButton(ctaText = ctaText, ctaLink = ctaLink, isMobile = isMobile),
            onView = listOf(
                Action(assignSetting = AssignSettingAction(settingName = RESPONSIVE_MOBILE_TILE_WIDTH_260306.name)),
            ),
        )
    }

    private fun resolveTileWidth(
        isMobileApp: Boolean,
        useCondensedResponsiveMobileTiles: Boolean,
    ): TileWidth? {
        if (isMobileApp && !useCondensedResponsiveMobileTiles) {
            return null
        }
        return TileWidth(
            fractional = FractionalTileWidth(
                responsiveTilesPerSlide = ResponsiveFloat(
                    mobileAndAbove = if (useCondensedResponsiveMobileTiles) 2.25f else 2f,
                    tabletAndAbove = 4f,
                    desktopAndAbove = 5f,
                    xLargeAndAbove = 6f,
                ),
            ),
        )
    }

    private fun resolveComponentContainerStyle(
        isMobileApp: Boolean,
        backgroundColor: ServerColor?,
    ): SDUIComponentContainerFactory.ComponentContainerStyleSpec {
        return if (isMobileApp) {
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                backgroundColor = backgroundColor,
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
            )
        } else {
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                backgroundColor = backgroundColor,
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    ResponsiveSpacing(tabletAndAbove = Spacing.XXL, desktopAndAbove = Spacing.XXL),
                ),
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(
                        mobileAndAbove = Spacing.L,
                        tabletAndAbove = Spacing.XL,
                    ),
                    responsiveBottomSpacing = ResponsiveSpacing(
                        mobileAndAbove = Spacing.L,
                        tabletAndAbove = Spacing.XL,
                    ),
                ),
            )
        }
    }

    private fun buildCtaButton(
        ctaText: String,
        ctaLink: String,
        isMobile: Boolean,
    ): ButtonElement? {
        if (!isMobile && ctaText.isBlank()) {
            return null
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val resolvedLink = sduiNavigationLinkResolver.resolveLink(urlFactory.ctaLinkedPage(ctaLink))

        return ButtonElement(
            variant = ButtonElement.ButtonVariant.TERTIARY,
            contentDescription = CAROUSEL_BUTTON_CONTENT_DESCRIPTION,
            icon = if (isMobile) FaireIcon(type = FaireIcon.Type.ARROW) else null,
            text = if (isMobile) null else ctaText,
            onClick = listOf(Action(navigate = NavigateAction(link = resolvedLink))),
        )
    }
}

data class FromYourMarketListUpdatedData(
    override val recommenderClassName: String? = null,
    override val onClickEventName: String?,
    override val identifier: String?,
    override val type: ComponentType?,
    override val recoveryKeys: List<BrandForEnrichment>,
    val promotionalEventType: PromotionalEventType,
    val marketListLayoutElementColors: ConfigurableLayoutElementColors?,
    val marketPrefixIconType: FaireIcon.Type?,
    val loggingData: ComponentLoggingData,
    val isMultiUserRetailer: Boolean = false,
) : RecommenderDataWithBrandTiles
