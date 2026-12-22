package com.faire.faire_source

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.isMarketEvent
import com.faire.category.CategoryPathIdentifiers
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea.FAIRE_SOURCE
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.SDUISectionFactory
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.generateLayoutID
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.ifEnabled
import com.faire.layout.server_driven_ui_converters.utils.withBackgroundColor
import com.faire.localization.IntegerFormatter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ImageOrIcon
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIIcon
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextElement.TextElementStyle
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FILTER_BAR_COMPONENT_CLASS_NAME = "FilterBarComponent"
private const val MAX_FORMATTED_RESULTS_COUNT = 5000L

private val FAIRE_MARKET_TITLE_ICON = FaireIcon(
    type = FaireIcon.Type.FAIRE_SUMMER_MARKET,
    iconSize = Sizing.SIZING_S,
    colorToken = ColorTokenKey.CORE_BADGE_ICON_MARKET,
)

private val logger = Logger.getLogger(FAIRE_SOURCE)

/**
 * Shared page composition logic for the Faire Source Shop page.
 * Handles ViewLayout creation, layout configuration, and common components
 * used by both product and brand views.
 */
@Singleton
class FaireSourceShopPageComposer @Inject internal constructor(
    private val integerFormatter: IntegerFormatter,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val pageTemplateSelector: PageTemplateSelector,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) {
    fun getViewLayout(
        sessionData: RetailerSessionData?,
        displayPageType: DisplayPageType?,
    ): ViewLayout {
        val requestId = ImpressionsRecorder.generateRequestId()
        val viewDisplayPageType = displayPageType ?: DisplayPageType.FAIRE_SOURCE_SHOP_PAGE

        val isGridImmersionEnabled = if (viewDisplayPageType == DisplayPageType.FAIRE_SOURCE_SHOP_BRAND_VIEW) {
            false
        } else {
            sessionData?.let { retailerSessionData ->
                settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
            } ?: false
        }

        val contentSection = Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
                sectionPosition = 1,
            ),
            isRequiredForInteractivity = true,
            style = SectionStyle(
                responsiveHorizontalPadding = ProductListingGridStyleResolver.screenEdgePadding(
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    tabletPageGutter = Spacing.R,
                    desktopPageGutter = Spacing.R,
                ),
            ),
            filterablePaginatedSection = FilterablePaginatedSection(
                interPageSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS),
                filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(
                    loggingData = ComponentLoggingData(
                        componentType = FILTER_BAR_COMPONENT_CLASS_NAME,
                        requestId = requestId,
                        componentName = FILTER_BAR_COMPONENT_CLASS_NAME,
                        componentContainerDefinition = null, // Component doesn't hold brand or product tiles
                    ),
                ),
            ),
        )

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = viewDisplayPageType,
                requestId = requestId,
                containerIdentifier = viewDisplayPageType.name,
            ),
            content = listOf(contentSection),
        )
    }

    /**
     * Returns any components to be displayed above the filter bar on the Faire Source Shop page.
     * Currently, this supports a header for the Faire Market if it is active.
     */
    fun getAboveFilterBarLayoutComponents(
        isMobileApp: Boolean,
        requestId: String,
    ): LayoutComponents? {
        val isMarketActive = nextOrActivePromotionalEventFetcher.getNextOrActive().promotionalEvent?.let {
            it.type.isMarketEvent && it.isShowtimeForRetailer
        } ?: false

        return if (isMarketActive) {
            LayoutComponents(
                components = listOf(getFaireMarketHeaderComponent(isMobileApp, requestId)),
            )
        } else {
            null
        }
    }

    /**
     * Builds LayoutComponents from a list of tiles with the appropriate layout configuration.
     */
    fun buildLayoutComponentsFromTiles(
        tiles: List<Tile>,
        pageNumber: Int,
        requestId: String,
        componentName: String?,
        componentContainerDefinition: ComponentContainerDefinition? = null,
        filterKeys: List<String>,
        query: String?,
        useExpandedTemplate: Boolean,
    ): LayoutComponents {
        // Handle empty results with a dedicated template that supports HeaderComponent
        if (tiles.isEmpty()) {
            return buildEmptyResultsLayoutComponents(
                requestId = requestId,
                pageNumber = pageNumber,
                filterKeys = filterKeys,
                query = query,
            )
        }

        // Build components for non-empty results
        val components = tiles.map { tile ->
            Component(
                id = generateLayoutID(),
                loggingData = ComponentLoggingData(
                    componentType = TileWrapperComponent::class.simpleName,
                    componentName = componentName,
                    requestId = requestId,
                    componentContainerDefinition = componentContainerDefinition,
                ),
                isRequiredForInteractivity = false,
                tileWrapperComponent = TileWrapperComponent(tile = tile),
            )
        }
        val layoutConfig = getLayoutConfig(components, pageNumber, useExpandedTemplate)

        return LayoutComponents(
            components = components,
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = layoutConfig,
            ),
        )
    }

    /**
     * Builds LayoutComponents for empty results with filter and query messaging.
     */
    fun buildEmptyResultsLayoutComponents(
        requestId: String,
        pageNumber: Int,
        filterKeys: List<String>,
        query: String?,
    ): LayoutComponents {
        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionDataProvider.get())
        val noResultsAdjustQueryOrFilterHeader = NoResultsHeaderComponentBuilder.buildNoResultsHeader(
            titleText = stringTranslator.get("layout.faire_source_shop.empty_result.title"),
            subTitleText = stringTranslator.get("layout.faire_source_shop.empty_result.subtitle"),
            requestId = requestId,
            settingsToAssignOnNoResults = setOf(),
            useHeaderCommunityComponent = useHeaderCommunityComponent,
            sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
        )
        val emptyPageComponent = when {
            filterKeys.isNotEmpty() && query?.isNotEmpty() == true -> noResultsAdjustQueryOrFilterHeader
            filterKeys.isNotEmpty() -> NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = stringTranslator.get(
                    "layout.server_driven_ui.empty_filter_component_with_filters.title",
                ),
                subTitleText = stringTranslator.get(
                    "layout.server_driven_ui.empty_filter_component_with_filters.description",
                ),
                subTitleCtaText = stringTranslator.get(
                    "layout.server_driven_ui.empty_filter_component_with_filters.cta",
                ),
                suffixCTAOnClick = listOf(
                    Action(clearFilter = ClearFilterAction()),
                ),
                requestId = requestId,
                settingsToAssignOnNoResults = setOf(),
                useHeaderCommunityComponent = useHeaderCommunityComponent,
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            )
            !query.isNullOrEmpty() -> NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = stringTranslator.get(
                    "layout.server_driven_ui.empty_filter_component_without_filters.title",
                    query,
                ),
                subTitleText = stringTranslator.get(
                    "layout.server_driven_ui.empty_filter_component_without_filters.sub_title",
                ),
                requestId = requestId,
                settingsToAssignOnNoResults = setOf(),
                useHeaderCommunityComponent = useHeaderCommunityComponent,
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            )
            else -> {
                logger.warn("No results found on Faire Source Shop page without filtering")
                noResultsAdjustQueryOrFilterHeader
            }
        }

        // Use the empty page template which defines layout for HeaderComponent
        val emptyPageTemplate = pageTemplateSelector.getEmptyTemplate(pageNumber)
        val pageLayoutConfig = emptyPageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = listOf(emptyPageComponent),
        )

        return LayoutComponents(
            components = listOf(emptyPageComponent),
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = pageLayoutConfig.layoutConfig,
            ),
        )
    }

    private fun getLayoutConfig(
        components: List<Component>,
        pageNumber: Int,
        useExpandedTemplate: Boolean,
    ): ResponsiveComponentLayoutConfigs {
        val pageTemplate = pageTemplateSelector.getTemplate(
            pageNumber = pageNumber,
            categoryPathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE,
            navigationTree = null,
            requestInformation = null,
            useExpandedTemplate = useExpandedTemplate,
        ).template
        return pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        ).layoutConfig
    }

    private fun getFaireMarketHeaderComponent(
        isMobileApp: Boolean,
        requestId: String,
    ): Component {
        val baseTitle = stringTranslator.get("layout.faire_source.market_banner.title_specials")
        val subtitle = stringTranslator.get("layout.faire_source.market_banner.title_vary_by_brand")

        val headerTitleText = if (isMobileApp) {
            "$baseTitle $subtitle"
        } else {
            // Web uses <b> tags to emphasize the first portion of the title
            "<b>$baseTitle</b> $subtitle"
        }
        val titleElement = sduiTextSiblingDualWriter.ifEnabled {
            SDUITextFactory.createFromSegments(
                SDUITextFactory.createSegment(
                    content = baseTitle,
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
                    decorators = if (isMobileApp) listOf() else listOf(TextDecorator.EMPHASIS),
                ),
                SDUITextFactory.createSegment(
                    content = " $subtitle",
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
                ),
                textJustification = TextJustification.CENTER,
            )
        }
        return Component(
            id = generateLayoutID(),
            style = ComponentStyle(
                topSpacing = Spacing.XS,
                bottomSpacing = Spacing.XS,
                horizontalSpacing = Spacing.XS,
            ).withBackgroundColor(ServerColor(slateColor = Color.PROGRAM_SURFACE_MARKET_PRIMARY)),
            loggingData = ComponentLoggingData(
                componentName = "FAIRE_SOURCE_SHOP_PAGE_MARKET_HEADER",
                requestId = requestId,
            ),
            headerComponent = HeaderComponent(
                title = TextElement(
                    prefixElement = ImageOrIcon(icon = FAIRE_MARKET_TITLE_ICON),
                    text = headerTitleText,
                    style = TextElementStyle(
                        type = TextStyleType.PARAGRAPH,
                        color = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
                        textJustification = TextJustification.CENTER,
                    ),
                ),
                titleElement = titleElement,
                titleElementPrefixIcon = titleElement?.let { SDUIIcon(icon = FAIRE_MARKET_TITLE_ICON) },
            ),
        )
    }

    /**
     * Formats a total results count for display on the page.
     * Caps the displayed count at MAX_FORMATTED_RESULTS_COUNT with a "+" suffix.
     */
    fun formatTotalResultsCount(totalCount: Long?): String? {
        return totalCount?.let { count ->
            if (count <= MAX_FORMATTED_RESULTS_COUNT) {
                integerFormatter.format(count)
            } else {
                "${integerFormatter.format(MAX_FORMATTED_RESULTS_COUNT)}+"
            }
        }
    }
}
