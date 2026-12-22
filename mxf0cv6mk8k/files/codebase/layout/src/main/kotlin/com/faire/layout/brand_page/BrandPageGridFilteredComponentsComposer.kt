package com.faire.layout.brand_page

import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.SDUISectionFactory
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.Component
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.FlowLayout
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.RetrievalQuery
import com.faire.proto.data.Spacing

private const val FULL_WIDTH = 100f

internal object BrandPageGridFilteredComponentsComposer {
    fun compose(
        pageTemplates: BrandPageGridPageTemplates,
        pageNumber: Long,
        tileComponents: List<Component>,
        paginationData: PaginationData,
        requestId: String,
        filterKeys: List<String>,
        productTokens: List<String>,
        retrievalDebugInfoQueries: List<RetrievalQuery>,
        isGridImmersionEnabled: Boolean,
        query: String?,
        stringTranslator: StringTranslator,
        useHeaderCommunityComponent: Boolean,
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
        resultsHeader: Component? = null,
        navCarousel: Component? = null,
        pageFetchMode: FilterablePaginatedSection.PageFetchMode? = null,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        val totalResults = paginationData.totalResults ?: 0L
        val layoutComponents = if (totalResults == 0L) {
            buildNoResultsLayoutComponents(
                pageTemplates = pageTemplates,
                pageNumber = pageNumber,
                requestId = requestId,
                filterKeys = filterKeys,
                query = query,
                stringTranslator = stringTranslator,
                useHeaderCommunityComponent = useHeaderCommunityComponent,
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                isGridImmersionEnabled = isGridImmersionEnabled,
                navCarousel = navCarousel,
            )
        } else {
            buildTileLayoutComponents(
                pageTemplates = pageTemplates,
                pageNumber = pageNumber,
                tileComponents = tileComponents,
                isGridImmersionEnabled = isGridImmersionEnabled,
                resultsHeader = resultsHeader,
                navCarousel = navCarousel,
            )
        }

        return GetBrandPageSDUIFilteredComponentsResponse(
            layoutComponents = layoutComponents,
            paginationData = paginationData,
            requestId = requestId,
            retrievalDebugInfoQueries = retrievalDebugInfoQueries,
            showFilters = BrandPageShowFiltersResolver.shouldShowFilters(
                filterKeys = filterKeys,
                totalResults = totalResults,
                isNavUxTreatment = pageTemplates.isNavUxTreatment,
            ),
            productTokens = productTokens,
            pageFetchMode = pageFetchMode,
        )
    }

    fun composeFeed(
        feedLayoutComponents: LayoutComponents?,
        pageTemplates: BrandPageGridPageTemplates,
        pageNumber: Long,
        paginationData: PaginationData,
        requestId: String,
        filterKeys: List<String>,
        productTokens: List<String>,
        retrievalDebugInfoQueries: List<RetrievalQuery>,
        query: String?,
        stringTranslator: StringTranslator,
        useHeaderCommunityComponent: Boolean,
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
        isGridImmersionEnabled: Boolean,
        pageFetchMode: FilterablePaginatedSection.PageFetchMode? = null,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        val totalResults = paginationData.totalResults ?: 0L
        val feedComponents = feedLayoutComponents?.components.orEmpty()
        val layoutComponents = if (totalResults == 0L) {
            withTrailingFullWidthComponents(
                layoutComponents = buildNoResultsLayoutComponents(
                    pageTemplates = pageTemplates,
                    pageNumber = pageNumber,
                    requestId = requestId,
                    filterKeys = filterKeys,
                    query = query,
                    stringTranslator = stringTranslator,
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    navCarousel = null,
                ),
                trailingComponents = feedComponents,
                spacingLayout = feedLayoutComponents?.layout?.flowLayout,
            )
        } else {
            feedLayoutComponents ?: LayoutComponents()
        }

        return GetBrandPageSDUIFilteredComponentsResponse(
            layoutComponents = layoutComponents,
            paginationData = paginationData,
            requestId = requestId,
            retrievalDebugInfoQueries = retrievalDebugInfoQueries,
            showFilters = BrandPageShowFiltersResolver.shouldShowFilters(
                filterKeys = filterKeys,
                totalResults = totalResults,
                isNavUxTreatment = pageTemplates.isNavUxTreatment,
            ),
            productTokens = productTokens,
            pageFetchMode = pageFetchMode,
        )
    }

    private fun withTrailingFullWidthComponents(
        layoutComponents: LayoutComponents,
        trailingComponents: List<Component>,
        spacingLayout: FlowLayout?,
    ): LayoutComponents {
        if (trailingComponents.isEmpty()) {
            return layoutComponents
        }
        val flowLayout = layoutComponents.layout?.flowLayout
        val spacing = spacingLayout ?: flowLayout
        val configs = flowLayout?.responsiveComponentLayoutConfigs ?: ResponsiveComponentLayoutConfigs()
        val indexOffset = layoutComponents.components.size
        val trailingViewportConfigs = spacingLayout?.responsiveComponentLayoutConfigs
        fun shiftedTrailingConfigs(viewportConfigs: List<ResponsiveComponentLayoutConfig>?): List<ResponsiveComponentLayoutConfig> {
            val sourceConfigs = viewportConfigs ?: trailingComponents.indices.map { offset ->
                ResponsiveComponentLayoutConfig(componentIndex = offset)
            }
            return sourceConfigs.map {
                ResponsiveComponentLayoutConfig(
                    componentWidth = FULL_WIDTH,
                    componentIndex = (it.componentIndex ?: 0) + indexOffset,
                )
            }
        }
        return LayoutComponents(
            components = layoutComponents.components + trailingComponents,
            layout = SDUISectionFactory.createFlowLayout(
                rowSpacing = spacing?.rowSpacing,
                columnSpacing = spacing?.columnSpacing,
                responsiveComponentLayoutConfigs = ResponsiveComponentLayoutConfigs(
                    mobileAndAbove = configs.mobileAndAbove + shiftedTrailingConfigs(trailingViewportConfigs?.mobileAndAbove),
                    tabletAndAbove = configs.tabletAndAbove + shiftedTrailingConfigs(trailingViewportConfigs?.tabletAndAbove),
                    desktopAndAbove = configs.desktopAndAbove + shiftedTrailingConfigs(trailingViewportConfigs?.desktopAndAbove),
                    xLargeAndAbove = configs.xLargeAndAbove + shiftedTrailingConfigs(trailingViewportConfigs?.xLargeAndAbove),
                ),
            ),
        )
    }

    private fun buildTileLayoutComponents(
        pageTemplates: BrandPageGridPageTemplates,
        pageNumber: Long,
        tileComponents: List<Component>,
        isGridImmersionEnabled: Boolean,
        resultsHeader: Component? = null,
        navCarousel: Component?,
    ): LayoutComponents {
        val pageTemplate = pageTemplates.getPageTemplate(pageNumber.toInt())
        val tileLayoutConfig = pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = tileComponents,
        ).layoutConfig

        // Search results header and nav carousel are mutually exclusive: carousel is only shown
        // when there is no query (see GatesProducer), while the results header requires a query.
        val effectiveNavCarousel = navCarousel.takeUnless { resultsHeader != null }

        val components = buildList {
            if (resultsHeader != null) {
                add(resultsHeader)
            }
            addAll(tileComponents)
            if (effectiveNavCarousel != null) {
                add(effectiveNavCarousel)
            }
        }

        var layoutConfig = tileLayoutConfig
        if (resultsHeader != null) {
            layoutConfig = withLeadingFullWidthConfig(layoutConfig)
        }
        if (effectiveNavCarousel != null) {
            layoutConfig = withLeadingCarouselConfig(layoutConfig, carouselIndex = tileComponents.size)
        }

        return LayoutComponents(
            components = components,
            layout = SDUISectionFactory.createFlowLayout(
                rowSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled),
                columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled),
                responsiveComponentLayoutConfigs = layoutConfig,
            ),
        )
    }

    private fun buildNoResultsLayoutComponents(
        pageTemplates: BrandPageGridPageTemplates,
        pageNumber: Long,
        requestId: String,
        filterKeys: List<String>,
        query: String?,
        stringTranslator: StringTranslator,
        useHeaderCommunityComponent: Boolean,
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
        isGridImmersionEnabled: Boolean,
        navCarousel: Component?,
    ): LayoutComponents {
        val noResultsHeader = buildNoResultsHeaderComponent(
            requestId = requestId,
            filterKeys = filterKeys,
            query = query,
            stringTranslator = stringTranslator,
            useHeaderCommunityComponent = useHeaderCommunityComponent,
            sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
        ).let { header ->
            header.copy(
                style = header.style?.copy(
                    horizontalSpacing = if (isGridImmersionEnabled) Spacing.R else Spacing.SPACING_NONE,
                ),
            )
        }

        val emptyPageTemplate = pageTemplates.getEmptyPageTemplate(pageNumber.toInt())
        val headerComponents = listOf(noResultsHeader)
        val tileLayoutConfig = emptyPageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = headerComponents,
        ).layoutConfig

        val components = if (navCarousel != null) headerComponents + navCarousel else headerComponents
        val layoutConfig = if (navCarousel != null) {
            withLeadingCarouselConfig(tileLayoutConfig, carouselIndex = headerComponents.size)
        } else {
            tileLayoutConfig
        }

        return LayoutComponents(
            components = components,
            layout = SDUISectionFactory.createFlowLayout(
                responsiveComponentLayoutConfigs = layoutConfig,
            ),
        )
    }

    private fun withLeadingFullWidthConfig(
        configs: ResponsiveComponentLayoutConfigs,
    ): ResponsiveComponentLayoutConfigs {
        return ResponsiveComponentLayoutConfigs(
            mobileAndAbove = prependLeadingFullWidthConfig(configs.mobileAndAbove),
            tabletAndAbove = prependLeadingFullWidthConfig(configs.tabletAndAbove),
            desktopAndAbove = prependLeadingFullWidthConfig(configs.desktopAndAbove),
            xLargeAndAbove = prependLeadingFullWidthConfig(configs.xLargeAndAbove),
        )
    }

    private fun prependLeadingFullWidthConfig(
        configs: List<ResponsiveComponentLayoutConfig>,
    ): List<ResponsiveComponentLayoutConfig> {
        val leadingConfig = ResponsiveComponentLayoutConfig(
            componentWidth = ComponentWidths.FULL_WIDTH.width,
            componentIndex = 0,
        )
        val shiftedConfigs = configs.map { config ->
            config.copy(componentIndex = (config.componentIndex ?: 0) + 1)
        }
        return listOf(leadingConfig) + shiftedConfigs
    }

    private fun withLeadingCarouselConfig(
        configs: ResponsiveComponentLayoutConfigs,
        carouselIndex: Int,
    ): ResponsiveComponentLayoutConfigs {
        val carouselConfig = ResponsiveComponentLayoutConfig(componentWidth = FULL_WIDTH, componentIndex = carouselIndex)
        return ResponsiveComponentLayoutConfigs(
            mobileAndAbove = listOf(carouselConfig) + configs.mobileAndAbove,
            tabletAndAbove = listOf(carouselConfig) + configs.tabletAndAbove,
            desktopAndAbove = listOf(carouselConfig) + configs.desktopAndAbove,
            xLargeAndAbove = listOf(carouselConfig) + configs.xLargeAndAbove,
        )
    }

    private fun buildNoResultsHeaderComponent(
        requestId: String,
        filterKeys: List<String>,
        query: String?,
        stringTranslator: StringTranslator,
        useHeaderCommunityComponent: Boolean,
        sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    ): Component {
        return when {
            BrandPageShowFiltersResolver.hasUserVisibleFilters(filterKeys) -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get("layout.server_driven_ui.empty_filter_component_with_filters.title"),
                    subTitleText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component_with_filters.description",
                    ),
                    subTitleCtaText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component_with_filters.cta",
                    ),
                    suffixCTAOnClick = listOf(
                        Action(clearFilter = ClearFilterAction()),
                        Action(
                            logEvent = LoggingAction(
                                eventName = "retailers-filter_clear-click",
                                parameters = listOf("Brand Page", "no_results_clear_all", ""),
                            ),
                        ),
                    ),
                    requestId = requestId,
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
            !query.isNullOrEmpty() -> NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = stringTranslator.get(
                    key = "layout.server_driven_ui.empty_filter_component_without_filters.title",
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
            else -> NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = stringTranslator.get("layout.server_driven_ui.empty_filter_component.title"),
                subTitleText = "",
                requestId = requestId,
                settingsToAssignOnNoResults = setOf(),
                useHeaderCommunityComponent = useHeaderCommunityComponent,
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            )
        }
    }
}
