package com.faire.layout.brand_page

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ComponentContainerData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.SDUISectionFactory
import com.faire.layout.SDUIViewLayoutFactory
import com.faire.layout.actions.SduiRefinementResponseBuilder
import com.faire.layout.brand_page.BrandPageGridImpressionPath.FILTERED_COMPONENTS
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerGraph
import com.faire.layout.brand_page.producers.BrandPageGridPageSizeResolver
import com.faire.layout.brand_page.producers.BrandPageGridProductContainerResolver
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.RefinementBar
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.recommendations.activity.BrandPageInteractionLogger
import com.faire.search.BrandPageRefinementsClient
import com.faire.search.settings.BrandPageCategoryNavigationUxEligibility
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.logging.Surface as LoggingSurface

private const val FILTER_BAR_COMPONENT_TYPE = "FilterBarComponent"
private const val FILTER_BAR_COMPONENT_NAME = "FILTER_BAR_COMPONENT"
private val FILTER_BAR_CONTAINER_DEFINITION: ComponentContainerDefinition? = null // Filter bar has no product or brand tiles

private val MENU_EXCLUDED_PILL_FIELD_NAMES = setOf(FilterSection.FieldName.TOP_CATEGORY_PILLS)

@Singleton
internal class BrandPageGridLayoutFetcher @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val impressionsRecorder: ImpressionsRecorder,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val brandPageInteractionLogger: BrandPageInteractionLogger,
    private val brandPageRefinementsClient: BrandPageRefinementsClient,
    private val brandPageGridFilteredComponentsProducerGraph: BrandPageGridFilteredComponentsProducerGraph,
    private val brandPageFeedLayoutCompiler: BrandPageFeedLayoutCompiler,
    private val trieWarmup: BrandPageTrieWarmup,
) {
    fun getViewLayout(
        brandToken: Token<BRAND>,
        surface: Surface?,
    ): ViewLayout {
        requireActiveBrandAndSettingEnabled(brandToken)

        val requestId = ImpressionsRecorder.generateRequestId()
        val requestInformation = actionScopedRequestInformation.getOrThrow()
        val sessionData = sessionDataProvider.getOrThrow()
        val isGridImmersionEnabled = RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) }
            ?: false
        val isNavUxTreatment = BrandPageCategoryNavigationUxEligibility.isEnabled(settings, sessionData)

        val section = SDUISectionFactory.createFilterablePaginatedSection(
            sectionPosition = 1,
            isRequiredForInteractivity = true,
            style = SectionStyle(
                responsiveHorizontalPadding = ProductListingGridStyleResolver.screenEdgePadding(
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    tabletPageGutter = Spacing.R,
                    desktopPageGutter = Spacing.R,
                ),
            ),
            interPageSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled),
            filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(
                loggingData = ComponentLoggingData(
                    componentType = FILTER_BAR_COMPONENT_TYPE,
                    requestId = requestId,
                    componentName = FILTER_BAR_COMPONENT_NAME,
                    componentContainerDefinition = FILTER_BAR_CONTAINER_DEFINITION,
                ),
                filterBarMode = if (requestInformation.isMobileApp && isNavUxTreatment) {
                    FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.SCROLL_AWAY
                } else {
                    FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STATIC
                },
            ),
            pageFetchMode = BrandPagePageFetchModeResolver.resolve(
                isIosApp = requestInformation.isIosApp,
                isAndroidApp = requestInformation.isAndroidApp,
                surface = surface,
                brandToken = brandToken,
                isInfiniteScrollEnabled = BrandPageInfiniteScrollEligibility.isEnabled(settings, sessionData),
            ),
        )

        return SDUIViewLayoutFactory.createViewLayout(
            sections = listOf(section),
            displayPageType = DisplayPageType.BRAND_DETAILS_PAGE,
            viewInstanceIdentifier = brandToken.id,
            requestId = requestId,
        )
    }

    fun getFilteredComponents(
        brandToken: Token<BRAND>,
        request: GetBrandPageSDUIFilteredComponentsRequest,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        requireActiveBrandAndSettingEnabled(brandToken)

        val requestId = ImpressionsRecorder.generateRequestId()
        val gridContainer = BrandPageGridProductContainerResolver.resolve(request.surface)
        val translated = BrandPageFilteredComponentsRequestTranslator.toSearchProductsFromBrandRequest(
            request = request,
            productContainerDefinition = gridContainer.productContainerDefinition,
        )

        val pageNumber = translated.pageNumber ?: 1L
        requireRequest(pageNumber > 0L) { "paginationData.pageNumber must be greater than 0" }
        val requestedPageSize = translated.pageSize
        if (requestedPageSize != null) {
            requireRequest(requestedPageSize > 0L) { "paginationData.pageSize must be greater than 0" }
        }

        val sessionData = sessionDataProvider.getOrThrow()
        val requestInformation = actionScopedRequestInformation.getOrThrow()
        if (BrandPageInfiniteScrollEligibility.isEnabled(settings, sessionData)) {
            return getTreatmentFilteredComponents(
                brandToken = brandToken,
                request = request,
                pageNumber = pageNumber,
                pageSize = BrandPageGridPageSizeResolver.resolveInfiniteScroll(
                    requestedPageSize = requestedPageSize,
                    isMobileApp = requestInformation.isMobileApp,
                ),
                requestId = requestId,
            )
        }
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        trieWarmup.maybePublish(brandToken, pageNumber)

        val bundle = brandPageGridFilteredComponentsProducerGraph.produce(
            brandToken = brandToken,
            pageNumber = pageNumber,
            requestedPageSize = requestedPageSize,
            query = translated.query,
            filterKeys = translated.filterKeys,
            rankingBoost = translated.rankingBoost,
            returnRetrievalAndRankingDebugInfo = translated.returnRetrievalAndRankingDebugInfo == true,
            referrer = translated.referrer,
            sessionData = sessionData,
            requestInformation = requestInformation,
            urlFactory = urlFactory,
            requestId = requestId,
            clientSize = request.clientSize,
            surface = request.surface,
        )

        val productSurfaceContainer = gridContainer.productSurfaceContainer
        val productContainerVariant = gridContainer.productContainerDefinition.productContainerVariant
        val recordedImpressionRequest = impressionsRecorder.storeImpressionRequest(
            request = request.copy(
                paginationData = RequestPaginationData(
                    pageNumber = pageNumber,
                    pageSize = bundle.pageSize,
                ),
            ),
            path = FILTERED_COMPONENTS,
            requestId = requestId,
            cachedRequestId = bundle.cachedRequestId,
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productSurfaceContainer,
                    productContainerVariant = productContainerVariant,
                ),
            ),
        )
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = recordedImpressionRequest,
            containerName = productSurfaceContainer.name,
            tiles = bundle.renderedTiles,
            brandsByToken = bundle.brandsByToken,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
        )
        recordContainerOrdering(recordedImpressionRequest, request, pageNumber, bundle.response)

        brandPageInteractionLogger.recordBrandPageInteraction(
            brandToken = brandToken.id,
            query = translated.query,
        )

        return bundle.response
    }

    fun getRefinements(
        brandToken: Token<BRAND>,
        request: GetBrandPageSDUIRefinementsRequest,
    ): GetBrandPageSDUIRefinementsResponse {
        requireActiveBrandAndSettingEnabled(brandToken)

        val sessionData = sessionDataProvider.getOrThrow()
        val refinementsResponse = brandPageRefinementsClient.getBrandPageRefinements(
            brandToken = brandToken,
            retailerToken = sessionData.retailerToken,
            query = request.query,
            filterKeys = request.filterKeys,
            clientSize = request.clientSize.toSearchMakerClientSize(),
        )

        val refinementContainer = refinementsResponse.refinementContainer
        val isNavUxTreatment = BrandPageCategoryNavigationUxEligibility.isEnabled(settings, sessionData)
        val sortingRendersInBar = !isNavUxTreatment ||
            request.clientSize == GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP
        val menuAndBar = SduiRefinementResponseBuilder.build(
            refinementContainer = refinementContainer,
            fieldNamesExcludedFromMenu = MENU_EXCLUDED_PILL_FIELD_NAMES,
            sortingRendersInBar = sortingRendersInBar,
        )
        val bar = if (
            !isNavUxTreatment &&
            request.clientSize == GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE
        ) {
            RefinementBar()
        } else {
            menuAndBar.bar
        }

        return GetBrandPageSDUIRefinementsResponse(
            menu = menuAndBar.menu,
            bar = bar,
            totalResultsCount = refinementsResponse.totalProductsCount,
            formattedTotalResultsCount = refinementsResponse.formattedTotalProductsCount,
            selectedKeyCount = refinementsResponse.selectedKeyCount,
        )
    }

    private fun getTreatmentFilteredComponents(
        brandToken: Token<BRAND>,
        request: GetBrandPageSDUIFilteredComponentsRequest,
        pageNumber: Long,
        pageSize: Long,
        requestId: String,
    ): GetBrandPageSDUIFilteredComponentsResponse {
        val response = brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
            request = request.copy(
                paginationData = RequestPaginationData(
                    pageNumber = pageNumber,
                    pageSize = pageSize,
                ),
            ),
            pageNumber = pageNumber.toInt(),
            pageSize = pageSize.toInt(),
            requestId = requestId,
        )
        recordContainerOrdering(
            recordedImpressionRequest = ImpressionsRecorder.RecordedImpressionRequest(
                path = FILTERED_COMPONENTS,
                requestId = requestId,
                cachedRequestId = null,
            ),
            request = request,
            pageNumber = pageNumber,
            response = response,
        )
        brandPageInteractionLogger.recordBrandPageInteraction(
            brandToken = brandToken.id,
            query = request.query,
        )
        return response
    }

    private fun recordContainerOrdering(
        recordedImpressionRequest: ImpressionsRecorder.RecordedImpressionRequest?,
        request: GetBrandPageSDUIFilteredComponentsRequest,
        pageNumber: Long,
        response: GetBrandPageSDUIFilteredComponentsResponse,
    ) {
        val layoutComponents = response.layoutComponents ?: return
        impressionsRecorder.recordContainerOrdering(
            recordedImpressionRequest = recordedImpressionRequest,
            pageNumber = pageNumber.toInt(),
            surface = containerOrderSurface(request.surface),
            layoutComponents = layoutComponents,
        )
    }

    private fun containerOrderSurface(surface: Surface?): LoggingSurface {
        return if (surface == Surface.SEARCH) LoggingSurface.BRAND_PRODUCT_SEARCH_RESULTS else LoggingSurface.BRAND_PAGE
    }

    private fun requireActiveBrandAndSettingEnabled(brandToken: Token<BRAND>) {
        if (sessionDataProvider.get()?.brandOrEditAsBrandToken == brandToken) return

        val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)
        if (brand.active != true) throw notFound(brandToken)

        val sessionData = sessionDataProvider.get()
        if (sessionData == null || !settings.get(sessionData, BRAND_PAGE_GRID_SDUI_ENABLED_260706)) {
            throw notFound(brandToken)
        }
    }
}

private fun GetBrandPageSDUIRefinementsRequest.ClientSize?.toSearchMakerClientSize():
    SearchMakerProductsRequest.ClientSize? {
    return when (this) {
        null, GetBrandPageSDUIRefinementsRequest.ClientSize.CLIENT_SIZE_UNKNOWN -> null
        GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP -> SearchMakerProductsRequest.ClientSize.DESKTOP
        GetBrandPageSDUIRefinementsRequest.ClientSize.MOBILE -> SearchMakerProductsRequest.ClientSize.MOBILE
    }
}
