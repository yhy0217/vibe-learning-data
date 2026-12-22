package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toSnakeCaseIdentifier
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ComponentContainerData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.general_components.toAssignSettingActions
import com.faire.layout.generateLayoutID
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.BRANDS_OFF_FAIRE_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.MOBILE_BRAND_SEARCH_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_COMPONENT_TABLET_ABOVE_PREFIX
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SPELLCHECK_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SPELLCHECK_SUBHEADER_COMPONENT
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIBrandTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderCommunityComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIProductTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory.EmphasisTarget.NON_MATCHED_QUERY
import com.faire.layout.server_driven_ui_converters.utils.SDUIQueryHighlightedTextFactory.NoMatchBehavior.EMPHASIZE_ALL
import com.faire.layout.server_driven_ui_converters.utils.SDUISquareImageTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SDUITileWrapperComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.layout.server_driven_ui_converters.utils.toSDUITextSibling
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925
import com.faire.product_tiles.ProductTileSetting.ENABLE_BRAND_REVIEW_COUNT_ON_SEARCH_TILES_261126
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.Action
import com.faire.proto.data.Alignment
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselStyle.ComponentBorder
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.LoopBehavior
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.HeaderCommunityComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.Radius
import com.faire.proto.data.ResponsiveAlignment
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIText
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SEARCH_GRID_END_REFINEMENT_CARDS
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextDecorator.EMPHASIS
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextElement.TextElementStyle
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.slate.foundations.Color
import com.faire.search.producers.SearchRefinementCardsProducer.RefinementCard
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl
import kotlin.reflect.jvm.jvmName

private const val MAX_NUM_BRAND_SEARCH_TILES = 12
private const val MAX_NUM_BRAND_TILES_DESKTOP = 10
private const val MAX_NUM_BRAND_TILES_TABLET = 8
private const val MAX_NUM_BRAND_TILES_MOBILE = 6
private const val NUMBER_OF_TILES_REQUIRED_FOR_INTERACTIVITY_MOBILE = 4
private const val REFINEMENT_CARD_IMAGE_SIZE_PX = 250L

private val GRID_END_REFINEMENT_CARDS_CAROUSEL_VERTICAL_SPACING =
    SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
        responsiveTopSpacing = ResponsiveSpacing(
            mobileAndAbove = Spacing.XXS,
            tabletAndAbove = Spacing.R,
        ),
        responsiveBottomSpacing = ResponsiveSpacing(
            mobileAndAbove = Spacing.XS,
            tabletAndAbove = Spacing.XL,
        ),
    )

private const val GRID_END_REFINEMENT_CARDS_TITLE_KEY = "layout.server_driven_ui.search_grid_end_refinement_cards.title"

private val SEARCH_RESULTS_GRID_CONTAINERS = setOf(
    ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
    ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
    ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS,
)

@Singleton
class SearchPageSDUIComponentHelpers @Inject internal constructor(
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val stringTranslator: StringTranslator,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val findSimilarTilePostProcessor: FindSimilarTilePostProcessor,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val productTileComponentsBuilder: ProductTileComponentsBuilder,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) {
    fun getRenderableTileAdaptorOrNull(): RenderableProductTileAdaptor? {
        val sessionData = sessionDataProvider.get() ?: return null
        return renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708,
        )
    }

    internal fun isSearchWebAtcButtonEnabled(): Boolean {
        if (requestInformationProvider.getIfInScope()?.isMobileApp == true) return false

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925)
    }

    internal fun shouldUseHeaderCommunityComponent(): Boolean {
        return headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionDataProvider.get())
    }

    private fun isSearchResultsTile(
        renderableTileAdaptor: RenderableProductTileAdaptor?,
        container: ProductSurfaceContainer,
    ): Boolean {
        return renderableTileAdaptor != null && container in SEARCH_RESULTS_GRID_CONTAINERS
    }

    private fun shouldEnableSearchWebAtcButton(
        renderableTileAdaptor: RenderableProductTileAdaptor?,
        container: ProductSurfaceContainer,
    ): Boolean {
        if (!isSearchResultsTile(renderableTileAdaptor, container)) return false
        return isSearchWebAtcButtonEnabled()
    }

    private fun shouldIncludeBrandReviewCount(
        renderableTileAdaptor: RenderableProductTileAdaptor?,
        container: ProductSurfaceContainer,
    ): Boolean {
        if (!isSearchResultsTile(renderableTileAdaptor, container)) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, ENABLE_BRAND_REVIEW_COUNT_ON_SEARCH_TILES_261126)
    }

    fun buildCategoryRecommendationLinkComponent(
        categoryName: String,
        requestId: String,
        httpUrl: HttpUrl,
    ): Component {
        val useHeaderCommunityComponent = shouldUseHeaderCommunityComponent()

        val titleText = stringTranslator.get("layout.server_driven_ui.category_recommendation.text", categoryName)
        val suffixCtaText = stringTranslator.get("layout.server_driven_ui.category_recommendation.suffix_cta")
        val suffixCtaOnClick = listOf(
            Action(
                navigate = NavigateAction(
                    link = sduiNavigationLinkResolver.resolveLink(
                        httpUrl = httpUrl,
                    ),
                ),
            ),
        )

        val title = TextElement(
            style = TextElementStyle(
                type = TextStyleType.PARAGRAPH,
                decorator = TextElement.TextDecorator.EMPHASIS,
            ),
            text = titleText,
            suffixCTA = suffixCtaText,
            suffixCTAOnClick = suffixCtaOnClick,
        )
        val titleElement = sduiTextSiblingDualWriter.ifEnabled {
            title.toSDUITextSibling(TEXT_ACCESSIBILITY_ATTRIBUTE_H1)
        }

        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                bottomSpacing = Spacing.SPACING_NONE,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = Spacing.L,
            ),
            isRequiredForInteractivity = false,
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                HeaderComponent(
                    // TODO: Remove the legacy title at SDUIText dual-write cleanup.
                    title = title,
                    titleElement = titleElement,
                )
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = titleText,
                        type = TextStyleType.PARAGRAPH,
                        decorators = listOf(EMPHASIS),
                    ),
                    subtitleAction = SDUIHeaderCommunityComponentFactory.SubtitleActionSpec(
                        label = suffixCtaText,
                        onClick = suffixCtaOnClick,
                    ),
                )
            } else {
                null
            },
            loggingData = ComponentLoggingData(
                componentName = CATEGORY_RECOMMENDATION_LINK_HEADER_COMPONENT,
                componentPosition = 1,
                requestId = requestId,
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    fun buildBrandsOffFaireHeaderComponent(
        escapeHatchPrefix: String,
        rawQuery: String,
        urlFactory: UrlFactory,
        requestId: String,
        isGridImmersionEnabled: Boolean,
    ): Component {
        val useHeaderCommunityComponent = shouldUseHeaderCommunityComponent()

        val suffixCtaText = "\"$rawQuery\""
        val suffixCtaOnClick = listOf(
            Action(
                navigate = NavigateAction(
                    link = sduiNavigationLinkResolver.resolveLink(
                        httpUrl = urlFactory.searchPageUrl(
                            query = rawQuery,
                            disableSpellCheck = true,
                            noBrandsOffFaireQuery = true,
                        ),
                    ),
                ),
            ),
        )

        val title = TextElement(
            style = TextElementStyle(
                type = TextStyleType.PAGE_HEADER,
            ),
            text = escapeHatchPrefix,
            suffixCTA = suffixCtaText,
            suffixCTAOnClick = suffixCtaOnClick,
        )
        val titleElement = sduiTextSiblingDualWriter.ifEnabled {
            title.toSDUITextSibling(TEXT_ACCESSIBILITY_ATTRIBUTE_H1)
        }

        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                bottomSpacing = Spacing.SPACING_NONE,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = Spacing.R,
                horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
            ),
            isRequiredForInteractivity = false,
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                HeaderComponent(
                    // TODO: Remove the legacy title at SDUIText dual-write cleanup.
                    title = title,
                    titleElement = titleElement,
                )
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = escapeHatchPrefix,
                        type = TextStyleType.PAGE_HEADER,
                    ),
                    subtitleAction = SDUIHeaderCommunityComponentFactory.SubtitleActionSpec(
                        label = suffixCtaText,
                        onClick = suffixCtaOnClick,
                    ),
                )
            } else {
                null
            },
            loggingData = ComponentLoggingData(
                componentName = BRANDS_OFF_FAIRE_HEADER_COMPONENT,
                componentType = BRANDS_OFF_FAIRE_HEADER_COMPONENT,
                componentPosition = 1,
                requestId = requestId,
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    fun buildSpellcheckHeaderComponent(
        spellCorrectedQuery: String,
        requestId: String,
        textStyleType: TextStyleType,
        viewports: List<WebClientSize>,
        isGridImmersionEnabled: Boolean,
        query: String,
        escapeHatchPrefix: String,
        httpUrl: HttpUrl,
        correctionSource: String = "SPELL_CHECK",
    ): Component {
        val useHeaderCommunityComponent = shouldUseHeaderCommunityComponent()

        val titleText = stringTranslator.get("layout.server_driven_ui.spell_check.text", spellCorrectedQuery)
        val escapeHatchText = "$escapeHatchPrefix$query"
        val onClick = buildSpellcheckEscapeHatchOnClick(
            query = query,
            spellCorrectedQuery = spellCorrectedQuery,
            requestId = requestId,
            httpUrl = httpUrl,
            correctionSource = correctionSource,
        )

        return Component(
            id = generateLayoutID(),
            onView = if (useHeaderCommunityComponent) {
                buildSpellcheckEscapeHatchOnView(
                    query = query,
                    spellCorrectedQuery = spellCorrectedQuery,
                    requestId = requestId,
                    correctionSource = correctionSource,
                )
            } else {
                listOf()
            },
            style = ComponentStyle(
                bottomSpacing = Spacing.SPACING_NONE,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                topSpacing = Spacing.R,
                horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
            ),
            viewports = viewports,
            isRequiredForInteractivity = false,
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                HeaderComponent(
                    // TODO: Remove the legacy title at SDUIText dual-write cleanup.
                    title = TextElement(
                        style = TextElementStyle(
                            type = textStyleType,
                        ),
                        text = titleText,
                    ),
                    titleElement = sduiTextSiblingDualWriter.ifEnabled {
                        SDUITextFactory.createSDUIText(
                            content = titleText,
                            type = textStyleType,
                            textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                        )
                    },
                )
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = titleText,
                        type = textStyleType,
                    ),
                    subtitleAction = SDUIHeaderCommunityComponentFactory.SubtitleActionSpec(
                        label = escapeHatchText,
                        onClick = onClick,
                    ),
                )
            } else {
                null
            },
            loggingData = ComponentLoggingData(
                componentName = SPELLCHECK_HEADER_COMPONENT,
                componentPosition = 1,
                requestId = requestId,
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    fun buildSpellcheckSubheaderComponent(
        query: String,
        spellCorrectedQuery: String,
        requestId: String,
        escapeHatchPrefix: String,
        httpUrl: HttpUrl,
        isGridImmersionEnabled: Boolean,
        correctionSource: String = "SPELL_CHECK",
    ): Component {
        val titleText = "$escapeHatchPrefix$query"
        val onClick = buildSpellcheckEscapeHatchOnClick(
            query = query,
            spellCorrectedQuery = spellCorrectedQuery,
            requestId = requestId,
            httpUrl = httpUrl,
            correctionSource = correctionSource,
        )

        return Component(
            id = generateLayoutID(),
            onView = buildSpellcheckEscapeHatchOnView(
                query = query,
                spellCorrectedQuery = spellCorrectedQuery,
                requestId = requestId,
                correctionSource = correctionSource,
            ),
            style = ComponentStyle(
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
            ),
            isRequiredForInteractivity = false,
            headerComponent = HeaderComponent(
                // TODO: Remove the legacy title at SDUIText dual-write cleanup.
                title = TextElement(
                    style = TextElementStyle(
                        type = TextStyleType.PARAGRAPH,
                        decorator = TextElement.TextDecorator.UNDERLINE,
                    ),
                    text = titleText,
                ),
                titleElement = sduiTextSiblingDualWriter.ifEnabled {
                    SDUITextFactory.createSDUIText(
                        content = titleText,
                        type = TextStyleType.PARAGRAPH,
                        decorators = listOf(TextDecorator.UNDERLINE),
                        textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                    )
                },
                onClick = onClick,
            ),
            loggingData = ComponentLoggingData(
                componentName = SPELLCHECK_SUBHEADER_COMPONENT,
                componentPosition = 1,
                requestId = requestId,
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    private fun buildSpellcheckEscapeHatchOnClick(
        query: String,
        spellCorrectedQuery: String,
        requestId: String,
        httpUrl: HttpUrl,
        correctionSource: String,
    ): List<Action> {
        return listOf(
            Action(
                navigate = NavigateAction(
                    link = sduiNavigationLinkResolver.resolveLink(
                        httpUrl = httpUrl,
                    ),
                ),
            ),
            Action(
                logEvent = LoggingAction(
                    eventName = "search-spellcheckqueryclick-click",
                    parameters = listOf(spellCorrectedQuery, query, requestId, correctionSource),
                ),
            ),
        )
    }

    private fun buildSpellcheckEscapeHatchOnView(
        query: String,
        spellCorrectedQuery: String,
        requestId: String,
        correctionSource: String,
    ): List<Action> {
        return listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = "search-spellcheckqueryview-view",
                    parameters = listOf(spellCorrectedQuery, query, requestId, correctionSource),
                ),
            ),
        )
    }

    fun buildPerViewportTiles(
        leanProductTiles: List<LeanProductTile>,
        suggestedBrandInfo: LeanProductTile.Brand,
        settingsToAssignOnFirstProductView: Set<String>,
        requestId: String,
        urlFactory: UrlFactory,
    ): List<Component> {
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp ?: false

        val tiles = SDUIProductTileFactory.buildTiles(
            leanProductTiles = leanProductTiles.take(MAX_NUM_BRAND_SEARCH_TILES),
            isMobileApp = isMobileApp,
            variant = ProductTileVariant.EVALUATE_TILE,
            brandSource = SDUIProductTileFactory.TileBrandSource.SingleBrand(suggestedBrandInfo),
            urlFactory = urlFactory,
            navigationResolver = sduiNavigationLinkResolver,
            onClickProvider = { productToken, _ ->
                if (isMobileApp) {
                    val requestInformation = requestInformationProvider.getIfInScope()
                    val prefix = if (requestInformation?.isAndroidApp == true) "android" else "ios"
                    val containerName = "${prefix}_brand_search_carousel"
                    listOf(
                        Action(
                            logEvent = LoggingAction(
                                eventName = "search-product_carousel-click",
                                parameters = listOf(containerName, requestId, productToken),
                            ),
                        ),
                    )
                } else {
                    listOf()
                }
            },
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = getRenderableTileAdaptorOrNull(),
            ),
        )

        val pageLevelSettings = settingsToAssignOnFirstProductView.toAssignSettingActions()

        return tiles.mapIndexed { index, tile ->
            Component(
                loggingData = ComponentLoggingData(
                    componentName = SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS,
                    requestId = requestId,
                    componentType = "TILE_WRAPPER_COMPONENT",
                    componentContainerDefinition = ComponentContainerDefinition(
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_SUGGESTED_BRAND_PRODUCTS,
                            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                    ),
                ),
                style = ComponentStyle(
                    bottomSpacing = Spacing.R,
                    topSpacing = Spacing.SPACING_NONE,
                    horizontalSpacing = Spacing.SPACING_NONE,
                ),
                viewports = listOfNotNull(
                    if (index < MAX_NUM_BRAND_TILES_MOBILE) WebClientSize.MOBILE else null,
                    if (index < MAX_NUM_BRAND_TILES_TABLET) WebClientSize.TABLET else null,
                    if (index < MAX_NUM_BRAND_TILES_DESKTOP) WebClientSize.DESKTOP else null,
                    WebClientSize.XLARGE_DESKTOP,
                ),
                id = generateLayoutID(),
                isRequiredForInteractivity = if (isMobileApp) {
                    // First 4 product tiles on mobile
                    index < NUMBER_OF_TILES_REQUIRED_FOR_INTERACTIVITY_MOBILE
                } else {
                    // All product tiles on web
                    true
                },
                tileWrapperComponent = TileWrapperComponent(
                    tile = tile,
                ),
                // Page-level settings only on first component; per-tile settings are already on the tile's onView
                onView = if (index == 0) pageLevelSettings else listOf(),
            )
        }
    }

    fun buildBrandSearchDividerComponent(
        requestId: String,
    ): Component {
        return buildDividerComponent(
            componentName = SEARCH_PRODUCT_COMPONENT_TABLET_ABOVE_PREFIX,
            requestId = requestId,
            style = ComponentStyle(
                bottomSpacing = Spacing.L,
                topSpacing = Spacing.L,
            ),
            viewports = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
            componentContainerDefinition = null, // Doesn't contain product or brand tiles
        )
    }

    /**
     * Shared skeleton for every divider on the search page; callers supply only what differs.
     * Pass a null [componentContainerDefinition] for dividers that hold no product or brand tiles.
     */
    private fun buildDividerComponent(
        componentName: String,
        requestId: String,
        style: ComponentStyle,
        viewports: List<WebClientSize> = listOf(),
        componentContainerDefinition: ComponentContainerDefinition? =
            ComponentContainerDefinitionConverter.getComponentContainerDefinition(componentName),
    ): Component {
        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = componentName,
                requestId = requestId,
                componentContainerDefinition = componentContainerDefinition,
            ),
            style = style,
            viewports = viewports,
            dividerComponent = DividerComponent(),
        )
    }

    /**
     * Builds a header component to be displayed above the filter section on the search page.
     */
    fun buildAboveFilterSectionHeaderComponent(
        requestId: String,
        componentName: String,
        titleText: String,
        subTitleText: String? = null,
        isGridImmersionEnabled: Boolean,
    ): Component {
        val useHeaderCommunityComponent = shouldUseHeaderCommunityComponent()

        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = componentName,
                requestId = requestId,
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    componentName,
                ),
            ),
            style = ComponentStyle(
                bottomSpacing = Spacing.SPACING_NONE,
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                responsiveTopSpacing = ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.L,
                ),
                horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
            ),
            isRequiredForInteractivity = false,
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                HeaderComponent(
                    // TODO: Remove the legacy title and subTitle at SDUIText dual-write cleanup.
                    title = TextElement(
                        style = TextElementStyle(
                            type = TextStyleType.PAGE_HEADER,
                        ),
                        text = titleText,
                    ),
                    titleElement = sduiTextSiblingDualWriter.ifEnabled {
                        SDUITextFactory.createSDUIText(
                            content = titleText,
                            type = TextStyleType.PAGE_HEADER,
                            textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                        )
                    },
                    subTitle = subTitleText?.let { text ->
                        TextElement(
                            style = TextElementStyle(
                                type = TextStyleType.PARAGRAPH,
                                color = ColorTokenKey.CORE_TEXT_SECONDARY,
                            ),
                            text = text,
                        )
                    },
                    subTitleElement = subTitleText?.let { text ->
                        sduiTextSiblingDualWriter.ifEnabled {
                            SDUITextFactory.createSDUIText(
                                content = text,
                                type = TextStyleType.PARAGRAPH,
                                color = ColorTokenKey.CORE_TEXT_SECONDARY,
                                textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                            )
                        }
                    },
                )
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = titleText,
                        type = TextStyleType.PAGE_HEADER,
                    ),
                    subtitle = subTitleText?.takeIf { it.isNotBlank() },
                )
            } else {
                null
            },
        )
    }

    fun buildProductTileComponents(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        numTilesRequiredForInteractivity: Int,
        settingsToAssignOnFirstProductView: Set<String>,
        requestId: String,
        urlFactory: UrlFactory,
        container: ProductSurfaceContainer,
        startIndex: Int,
        isFirstPage: Boolean,
        isImageCarouselEnabled: Boolean = false,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        componentName: String = container.name,
        productBatchViewEventName: String = "search-product_batch-view",
        renderableTileAdaptor: RenderableProductTileAdaptor?,
    ): List<Component> {
        return productTileComponentsBuilder.buildProductTileComponents(
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
                enableSearchWebAtcButton = shouldEnableSearchWebAtcButton(renderableTileAdaptor, container),
                includeBrandReviewCount = shouldIncludeBrandReviewCount(renderableTileAdaptor, container),
            ),
            leanProductTiles = leanProductTiles,
            brandsByToken = brandsByToken,
            numTilesRequiredForInteractivity = numTilesRequiredForInteractivity,
            settingsToAssignOnFirstProductView = settingsToAssignOnFirstProductView,
            requestId = requestId,
            urlFactory = urlFactory,
            container = container,
            startIndex = startIndex,
            isFirstPage = isFirstPage,
            isImageCarouselEnabled = isImageCarouselEnabled,
            variant = variant,
            componentName = componentName,
            productBatchViewEventName = productBatchViewEventName,
        )
    }

    fun buildBrandTileComponents(
        brandTiles: List<BrandTile>,
        numTilesRequiredForInteractivity: Int,
        settingsToAssignOnFirstBrandView: Set<String>,
        requestId: String,
        urlFactory: UrlFactory,
        navigationResolver: SDUINavigationLinkResolver,
    ): List<Component> {
        val sduiTiles = SDUIBrandTileFactory.buildBrandTiles(
            brandTiles,
            isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp ?: false,
            urlFactory = urlFactory,
            navigationResolver = navigationResolver,
            brandTileVariant = Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE,
        )

        return sduiTiles.mapIndexed { index, tile ->
            val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = "SEARCH_BRAND_RESULTS_PRIMARY_RESULTS",
                componentInstanceIdentifier = tile.brandTile?.brand?.token,
                requiredForPageLoadAnalytics = index < numTilesRequiredForInteractivity,
                requestId = requestId,
                componentContainerData = ComponentContainerData.forBrand(
                    brandSurfaceContainer = BrandSurfaceContainer.SEARCH_BRAND_RESULTS_PRIMARY_RESULTS,
                    brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
                ),
            )

            SDUITileWrapperComponentFactory.buildComponent(
                // No special styling needed
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                tile = tile,
                loggingData = loggingData,
                viewports = listOf(),
                onView = if (index == 0) {
                    settingsToAssignOnFirstBrandView.toAssignSettingActions()
                } else {
                    listOf()
                },
            )
        }
    }

    fun buildCarouselHorizontalLineComponent(
        position: String,
        requestId: String,
        componentName: String,
        viewports: List<WebClientSize> = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
        useTreatmentSpacing: Boolean = false,
    ): Component {
        return buildDividerComponent(
            componentName = "search_horizontal_line_${position}_$componentName",
            requestId = requestId,
            style = horizontalLineStyle(
                position = position,
                contentAdjacentSpacing = if (useTreatmentSpacing) Spacing.SPACING_NONE else Spacing.R,
            ),
            viewports = viewports,
        )
    }

    /** Carousel divider named for its grid-end template slot, on every viewport. */
    fun buildGridEndRefinementCardsDividerComponent(
        position: String,
        requestId: String,
    ): Component {
        return buildDividerComponent(
            componentName = when (position) {
                TOP -> SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP
                else -> SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM
            },
            requestId = requestId,
            style = horizontalLineStyle(position = position, contentAdjacentSpacing = Spacing.R),
        )
    }

    private fun horizontalLineStyle(position: String, contentAdjacentSpacing: Spacing): ComponentStyle {
        return ComponentStyle(
            contentWidth = ContentWidth.DESKTOP_XLARGE,
            responsiveTopSpacing = when (position) {
                TOP -> ResponsiveSpacing(desktopAndAbove = Spacing.XL, mobileAndAbove = Spacing.R)
                BOTTOM -> ResponsiveSpacing(
                    desktopAndAbove = Spacing.L,
                    mobileAndAbove = contentAdjacentSpacing,
                )
                else -> null
            },
            responsiveBottomSpacing = when (position) {
                TOP -> ResponsiveSpacing(
                    desktopAndAbove = Spacing.L,
                    mobileAndAbove = contentAdjacentSpacing,
                )
                BOTTOM -> ResponsiveSpacing(desktopAndAbove = Spacing.XL, mobileAndAbove = Spacing.R)
                else -> null
            },
        )
    }

    fun buildIrrelevantProductCarouselComponent(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        urlFactory: UrlFactory,
        requestId: String,
        useTreatmentStyling: Boolean = false,
        hideFindSimilarActions: Boolean = false,
        carouselImpressionEvent: SearchCarouselImpressionEvent? = null,
        postSlottingCandidateSetId: String? = null,
    ): Component {
        return buildIrrelevantProductCarousel(
            leanProductTiles = leanProductTiles,
            brandsByToken = brandsByToken,
            urlFactory = urlFactory,
            requestId = requestId,
            hideFindSimilarActions = hideFindSimilarActions,
            useTreatmentStyling = useTreatmentStyling,
            carouselImpressionEvent = carouselImpressionEvent,
            postSlottingCandidateSetId = postSlottingCandidateSetId,
        )
    }

    private fun buildIrrelevantProductCarousel(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        urlFactory: UrlFactory,
        requestId: String,
        hideFindSimilarActions: Boolean,
        useTreatmentStyling: Boolean,
        carouselImpressionEvent: SearchCarouselImpressionEvent?,
        postSlottingCandidateSetId: String?,
    ): Component {
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp ?: false

        val builtTiles = SDUIProductTileFactory.buildTiles(
            leanProductTiles = leanProductTiles,
            isMobileApp = isMobileApp,
            variant = ProductTileVariant.CONDENSED,
            brandSource = SDUIProductTileFactory.TileBrandSource.MultipleBrands(brandsByToken),
            urlFactory = urlFactory,
            navigationResolver = sduiNavigationLinkResolver,
            onClickProvider = { productToken, tilePosition ->
                listOf(
                    Action(
                        logEvent = LoggingAction(
                            eventName = "search-irrelevance_carousel-action_category_click",
                            parameters = listOf(requestId, productToken, tilePosition.toString()),
                        ),
                    ),
                )
            },
            skipTileOnMissingBrand = true,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = getRenderableTileAdaptorOrNull(),
                showFindSimilarCta = !hideFindSimilarActions,
            ),
        )

        val tilesWithEducation = if (hideFindSimilarActions) {
            builtTiles
        } else {
            applyFindSimilarEducation(builtTiles, isMobileApp)
        }
        val carouselTilesPerSlide = ResponsiveFloat(
            mobileAndAbove = 2.1f,
            tabletAndAbove = 5.1f,
            desktopAndAbove = 6f,
            xLargeAndAbove = 8f,
        )

        val componentName = ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name
        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = componentName,
                componentType = "PRODUCT_TILE_CAROUSEL",
                requestId = requestId,
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    componentName,
                ),
            ),
            style = ComponentStyle(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                responsiveTopSpacing = ResponsiveSpacing(
                    mobileAndAbove = if (useTreatmentStyling) Spacing.S else Spacing.L,
                    tabletAndAbove = if (useTreatmentStyling) Spacing.S else Spacing.L,
                    desktopAndAbove = if (useTreatmentStyling) Spacing.S else Spacing.SPACING_NONE,
                ),
                responsiveBottomSpacing = ResponsiveSpacing(
                    mobileAndAbove = if (useTreatmentStyling) Spacing.S else Spacing.L,
                    tabletAndAbove = if (useTreatmentStyling) Spacing.S else Spacing.L,
                    desktopAndAbove = if (useTreatmentStyling) Spacing.L else Spacing.SPACING_NONE,
                ),
                responsiveHorizontalSpacing = ResponsiveSpacing(
                    desktopAndAbove = Spacing.SPACING_NONE,
                    tabletAndAbove = Spacing.SPACING_NONE,
                    mobileAndAbove = Spacing.SPACING_NONE,
                ),
            ),
            isRequiredForInteractivity = false,
            carouselComponent = SDUICarouselComponentFactory.buildCarousel(
                style = SDUICarouselComponentFactory.StyleSpec(
                    tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Simple(Spacing.R),
                    navigationControl = NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL,
                    loopBehavior = LoopBehavior.NO_LOOP,
                    backgroundColor = ColorTokenKey.CORE_BACKGROUND_PRIMARY,
                    tileWidth = TileWidth(
                        fractional = FractionalTileWidth(
                            responsiveTilesPerSlide = carouselTilesPerSlide,
                        ),
                    ),
                    border = if (useTreatmentStyling) {
                        ComponentBorder(
                            color = ServerColor(slateColor = Color.BORDER_MUTED),
                            viewports = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
                        )
                    } else {
                        null
                    },
                    cornerRadius = if (useTreatmentStyling) Radius.RADIUS_M else null,
                ),
                tiles = tilesWithEducation,
                includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
                text = SDUICarouselComponentFactory.TextSpec(
                    title = SDUITextFactory.createSDUIText(
                        content = stringTranslator.get("layout.server_driven_ui.irrelevant_products_carousel.title.v3"),
                        type = TextStyleType.PAGE_HEADER,
                    ),
                ),
                logImpressionEvent = carouselImpressionEvent?.let { impressionEvent ->
                    SearchCarouselImpressionEventFactory.buildLogImpressionEvent(
                        requestId = requestId,
                        containerName = componentName,
                        impressionEvent = impressionEvent,
                        carouselTilesPerSlide = carouselTilesPerSlide,
                        carouselTileCount = tilesWithEducation.size,
                        postSlottingCandidateSetId = postSlottingCandidateSetId,
                    )
                },
            ),
        )
    }

    private fun applyFindSimilarEducation(tiles: List<Tile>, isMobileApp: Boolean): List<Tile> {
        return findSimilarTilePostProcessor.applyToSduiTiles(
            tiles = tiles,
            isFirstPage = true,
            isMobileApp = isMobileApp,
        )
    }

    /**
     * Builds the title component for the continued product grid.
     * Used to differentiate products shown after another distinct section.
     *
     * @param isGridImmersionEnabled When true and on mobile, adds horizontal padding to align
     *        with the grid immersion layout.
     */
    fun buildContinuedProductGridTitleComponent(
        requestId: String,
        componentName: String,
        text: String,
        isGridImmersionEnabled: Boolean,
    ): Component {
        val useHeaderCommunityComponent = shouldUseHeaderCommunityComponent()

        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                contentWidth = ContentWidth.DESKTOP_XLARGE,
                responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                responsiveHorizontalSpacing = if (isGridImmersionEnabled) {
                    ResponsiveSpacing(mobileAndAbove = Spacing.R)
                } else {
                    null
                },
            ),
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                HeaderComponent(
                    // TODO: Remove the legacy title at SDUIText dual-write cleanup.
                    title = TextElement(
                        style = TextElementStyle(type = TextStyleType.PAGE_HEADER),
                        text = text,
                    ),
                    titleElement = sduiTextSiblingDualWriter.ifEnabled {
                        SDUITextFactory.createSDUIText(
                            content = text,
                            type = TextStyleType.PAGE_HEADER,
                            textAccessibilityAttribute = TEXT_ACCESSIBILITY_ATTRIBUTE_H1,
                        )
                    },
                )
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = text,
                        type = TextStyleType.PAGE_HEADER,
                    ),
                )
            } else {
                null
            },
            loggingData = ComponentLoggingData(
                componentName = componentName,
                requestId = requestId,
                componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                    componentName,
                ),
            ),
        )
    }

    /**
     * Grid-end section title, mobile only.
     */
    fun buildGridEndRefinementCardsTitleComponentMobileOnly(
        requestId: String,
        isGridImmersionEnabled: Boolean,
    ): Component {
        return buildSearchRefinementCardsTitleComponent(
            componentName = "${SEARCH_GRID_END_REFINEMENT_CARDS_MOBILE_PREFIX}title",
            titleText = stringTranslator.get(GRID_END_REFINEMENT_CARDS_TITLE_KEY),
            viewports = listOf(WebClientSize.MOBILE),
            textJustification = TextJustification.START,
            requestId = requestId,
            isGridImmersionEnabled = isGridImmersionEnabled,
            titleType = TextStyleType.SUBHEADING,
            titleDecorators = listOf(EMPHASIS),
        )
    }

    /**
     * Title component for the grid-end refinement cards section, tablet viewports and above.
     */
    fun buildGridEndRefinementCardsTitleComponentTabletAbove(
        requestId: String,
        isGridImmersionEnabled: Boolean,
        isFramedByDividers: Boolean,
    ): Component {
        return buildSearchRefinementCardsTitleComponent(
            componentName = "${SEARCH_GRID_END_REFINEMENT_CARDS_DESKTOP_PREFIX}title",
            titleText = stringTranslator.get(GRID_END_REFINEMENT_CARDS_TITLE_KEY),
            viewports = listOf(WebClientSize.TABLET, WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
            textJustification = TextJustification.CENTER,
            requestId = requestId,
            isGridImmersionEnabled = isGridImmersionEnabled,
            titleType = TextStyleType.SUBHEADING,
            titleDecorators = listOf(EMPHASIS),
            topSpacing = if (isFramedByDividers) Spacing.R else Spacing.XXL,
        )
    }

    private fun buildSearchRefinementCardsTitleComponent(
        componentName: String,
        titleText: String,
        viewports: List<WebClientSize>,
        textJustification: TextJustification,
        requestId: String,
        isGridImmersionEnabled: Boolean,
        titleType: TextStyleType,
        titleDecorators: List<TextDecorator>,
        topSpacing: Spacing = Spacing.R,
    ): Component {
        if (shouldUseHeaderCommunityComponent()) {
            return Component(
                id = generateLayoutID(),
                style = ComponentStyle(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = topSpacing),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                    horizontalSpacing = if (isGridImmersionEnabled) null else Spacing.SPACING_NONE,
                    responsiveHorizontalSpacing = if (isGridImmersionEnabled) {
                        ResponsiveSpacing(
                            mobileAndAbove = Spacing.R,
                            tabletAndAbove = Spacing.SPACING_NONE,
                        )
                    } else {
                        null
                    },
                ),
                viewports = viewports,
                isRequiredForInteractivity = false,
                headerCommunityComponent = SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(
                    title = SDUITextFactory.createSDUIText(
                        content = titleText,
                        type = titleType,
                        decorators = titleDecorators,
                    ),
                    textJustification = textJustification,
                ),
                loggingData = ComponentLoggingData(
                    componentType = HeaderCommunityComponent::class.jvmName,
                    componentName = componentName,
                    requestId = requestId,
                    componentContainerDefinition = ComponentContainerDefinitionConverter.getComponentContainerDefinition(
                        componentName,
                    ),
                ),
            )
        }

        val horizontalSpacing = if (isGridImmersionEnabled) {
            SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                responsiveHorizontalSpacing = ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.SPACING_NONE,
                ),
            )
        } else {
            SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.SPACING_NONE)
        }
        return SDUIHeaderComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = topSpacing),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
                horizontalSpacing = horizontalSpacing,
            ),
            titleElement = SDUITextFactory.createSDUIText(
                content = titleText,
                type = titleType,
                decorators = titleDecorators,
                textJustification = textJustification,
            ),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = ComponentContainerDefinitionConverter.getProductComponentContainerData(componentName),
            ),
            viewports = viewports,
        )
    }

    internal fun buildGridEndRefinementCardsCarouselComponent(
        refinementCards: List<RefinementCard>,
        urlFactory: UrlFactory,
        requestId: String,
        query: String,
        isFramedByDividers: Boolean,
    ): Component {
        return buildRefinementCardsCarouselComponent(
            refinementCards = refinementCards,
            urlFactory = urlFactory,
            requestId = requestId,
            query = query,
            componentName = "${SEARCH_GRID_END_REFINEMENT_CARDS_PREFIX}carousel",
            refType = SEARCH_GRID_END_REFINEMENT_CARDS,
            // Sits flush when dividers frame the section; keeps the standard spacing without them.
            verticalSpacing = if (isFramedByDividers) {
                SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                )
            } else {
                GRID_END_REFINEMENT_CARDS_CAROUSEL_VERTICAL_SPACING
            },
            useGridEndAnalyticsEvents = true,
        )
    }

    private fun buildRefinementCardsCarouselComponent(
        refinementCards: List<RefinementCard>,
        urlFactory: UrlFactory,
        requestId: String,
        query: String,
        componentName: String,
        refType: SearchRequestReferrerType,
        verticalSpacing: SDUIComponentContainerFactory.VerticalSpacing,
        useGridEndAnalyticsEvents: Boolean = false,
    ): Component {
        val tiles = refinementCards.mapIndexed { index, card ->
            buildRefinementCardTile(
                card = card,
                index = index,
                query = query,
                urlFactory = urlFactory,
                requestId = requestId,
                componentName = componentName,
                refType = refType,
                useGridEndAnalyticsEvents = useGridEndAnalyticsEvents,
            )
        }
        return SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = verticalSpacing,
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(
                    Spacing.SPACING_NONE,
                ),
            ),
            carouselStyle = SDUICarouselComponentFactory.StyleSpec(
                tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Responsive(
                    ResponsiveSpacing(
                        mobileAndAbove = Spacing.S,
                        tabletAndAbove = Spacing.R,
                    ),
                ),
                loopBehavior = LoopBehavior.NO_LOOP,
                tileWidth = TileWidth(
                    fractional = FractionalTileWidth(
                        responsiveTilesPerSlide = ResponsiveFloat(
                            mobileAndAbove = 4.1f,
                            tabletAndAbove = 6f,
                            desktopAndAbove = 8f,
                            xLargeAndAbove = 9f,
                        ),
                        responsiveTileAlignment = ResponsiveAlignment(
                            mobileAndAbove = Alignment.ALIGNMENT_START,
                            tabletAndAbove = Alignment.ALIGNMENT_CENTER,
                            desktopAndAbove = Alignment.ALIGNMENT_CENTER,
                            xLargeAndAbove = Alignment.ALIGNMENT_CENTER,
                        ),
                    ),
                ),
            ),
            tiles = tiles,
            text = SDUICarouselComponentFactory.TextSpec(),
            includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = true,
                requestId = requestId,
                componentContainerData = ComponentContainerDefinitionConverter.getProductComponentContainerData(componentName),
            ),
            viewports = listOf(),
        )
    }

    private fun buildRefinementCardTile(
        card: RefinementCard,
        index: Int,
        query: String,
        urlFactory: UrlFactory,
        requestId: String,
        componentName: String,
        refType: SearchRequestReferrerType,
        useGridEndAnalyticsEvents: Boolean,
    ): Tile {
        val instanceIdentifier = "${card.displayText.toSnakeCaseIdentifier()}|$index"
        val navigateAction = Action(
            navigate = NavigateAction(
                link = urlFactory.searchPageUrl(
                    query = card.refinementQuery,
                    disableSpellCheck = true,
                    refType = refType,
                ).getRelative(),
            ),
        )
        val onClick: List<Action>
        val onView: List<Action>
        if (useGridEndAnalyticsEvents) {
            val parameters = listOf(
                requestId,
                componentName,
                instanceIdentifier,
                card.refinementQuery.toSnakeCaseIdentifier(),
                card.kind.name.lowercase(),
            )
            onClick = listOf(
                navigateAction,
                Action(
                    logEvent = LoggingAction(
                        eventName = "search-grid_end_refinement_cards-action_category_click",
                        parameters = parameters,
                    ),
                ),
            )
            onView = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = "search-grid_end_refinement_cards-action_category_impression",
                        parameters = parameters,
                    ),
                ),
            )
        } else {
            onClick = listOf(navigateAction)
            onView = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = "search-refinement_cards_view-action_category_search",
                        parameters = listOf(
                            componentName,
                            requestId,
                            instanceIdentifier,
                            card.refinementQuery.toSnakeCaseIdentifier(),
                            card.image.token ?: "",
                            card.kind.name.lowercase(),
                        ),
                    ),
                ),
            )
        }

        val image = card.image.copy(width = REFINEMENT_CARD_IMAGE_SIZE_PX, height = REFINEMENT_CARD_IMAGE_SIZE_PX)
        return Tile(
            squareImageTile = SDUISquareImageTileFactory.buildSquareImageTile(
                label = card.displayText,
                image = image,
                aspectRatio = SquareImageTile.AspectRatio.SQUARE,
                textLabel = buildSquareImageTileCaption(card.displayText, query),
            ),
            onClick = onClick,
            onView = onView,
            loggingData = TileLoggingData(
                tilePosition = index,
                instanceIdentifier = "${card.displayText.toSnakeCaseIdentifier()}|${card.image.token ?: ""}",
            ),
        )
    }

    private fun buildSquareImageTileCaption(displayText: String, query: String): SDUIText {
        return SDUIQueryHighlightedTextFactory.createSegmentedSuggestionText(
            suggestionText = displayText,
            query = query,
            emphasisTarget = NON_MATCHED_QUERY,
            multiTokenMatchingEnabled = false,
            noMatchBehavior = EMPHASIZE_ALL,
            maxLines = 2,
            textJustification = TextJustification.CENTER,
            type = squareImageTileCaptionType(),
        )
    }

    private fun squareImageTileCaptionType(): TextStyleType {
        return if (requestInformationProvider.getIfInScope()?.isMobileApp == true) {
            TextStyleType.LABEL
        } else {
            TextStyleType.PARAGRAPH
        }
    }

    fun buildNoResultsHeaderComponent(
        query: String,
        filterKeys: List<String>,
        requestId: String,
        settingsToAssignOnNoResults: Set<String>,
    ): Component {
        return if (filterKeys.isEmpty()) {
            NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = stringTranslator.get(
                    key = "layout.server_driven_ui.empty_filter_component_without_filters.title",
                    query,
                ),
                subTitleText = stringTranslator.get(
                    key = "layout.server_driven_ui.empty_filter_component_without_filters.sub_title",
                ),
                requestId = requestId,
                settingsToAssignOnNoResults = settingsToAssignOnNoResults,
                useHeaderCommunityComponent = shouldUseHeaderCommunityComponent(),
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            )
        } else {
            NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title"),
                subTitleText = stringTranslator.get(
                    key = "layout.server_driven_ui.empty_filter_component_with_filters.description",
                ),
                subTitleCtaText = stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.cta"),
                suffixCTAOnClick = listOf(
                    Action(clearFilter = ClearFilterAction()),
                    Action(
                        logEvent = LoggingAction(
                            eventName = "retailers-filter_clear-click",
                            parameters = listOf("Search", "no_results_clear_all", ""),
                        ),
                    ),
                ),
                requestId = requestId,
                settingsToAssignOnNoResults = settingsToAssignOnNoResults,
                useHeaderCommunityComponent = shouldUseHeaderCommunityComponent(),
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            )
        }
    }

    /**
     * Builds a mobile-only header component for brand search results.
     */
    fun buildMobileBrandSearchHeaderComponent(
        requestId: String,
        isGridImmersionEnabled: Boolean,
    ): Component {
        val useHeaderCommunityComponent = shouldUseHeaderCommunityComponent()
        val title = SDUITextFactory.createSDUIText(
            content = stringTranslator.get("layout.server_driven_ui.brand_search.brands_related_to_search.text"),
            type = TextStyleType.SUBHEADING,
            decorators = listOf(EMPHASIS),
        )
        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                topSpacing = Spacing.XS,
                bottomSpacing = Spacing.XS,
                horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else null,
            ),
            viewports = listOf(
                WebClientSize.MOBILE,
                WebClientSize.TABLET, // will be on iPad only - not web tablet
            ),
            isRequiredForInteractivity = false,
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                SDUIHeaderComponentFactory.createHeaderComponent(titleElement = title)
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                SDUIHeaderCommunityComponentFactory.buildHeaderCommunityComponent(title = title)
            } else {
                null
            },
            loggingData = ComponentLoggingData(
                componentType = if (useHeaderCommunityComponent) {
                    HeaderCommunityComponent::class.jvmName
                } else {
                    HeaderComponent::class.jvmName
                },
                componentName = MOBILE_BRAND_SEARCH_HEADER_COMPONENT,
                requestId = requestId,
            ),
        )
    }

    fun getNumTilesRequiredForInteractivity(
        requestInformation: RequestInformation,
        isBrandSearchPresent: Boolean,
    ): Int {
        return if (isBrandSearchPresent) {
            0
        } else {
            productTileComponentsBuilder.getNumTilesRequiredForInteractivity(requestInformation)
        }
    }

    companion object {
        const val TOP = "top"
        const val BOTTOM = "bottom"
        const val IRRELEVANCE_CAROUSEL_COMPONENT_NAME = "relevance_carousel_web"
    }
}
