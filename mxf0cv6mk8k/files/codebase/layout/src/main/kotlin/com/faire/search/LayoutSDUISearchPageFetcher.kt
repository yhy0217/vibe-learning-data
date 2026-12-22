package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.filterNotNullValues
import com.faire.common.mapToSet
import com.faire.common.toSnakeCaseIdentifier
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.parallelMapNotNull
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.enrichment.products.annotations.ColorFilterKeys
import com.faire.enrichment.products.annotations.EnglishQuery
import com.faire.enrichment.search.CategoryRedirectCache
import com.faire.enrichment.search.SuggestedBrandCTATextFormatter
import com.faire.events.ComponentContainerData
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionRequestFilter
import com.faire.events.ImpressionsRecorder
import com.faire.events.ResultSetIdHasher
import com.faire.layout.BrandSearchCarouselTagSettings.BRAND_SEARCH_CAROUSEL_TAGS
import com.faire.layout.BrandSearchCarouselTagSettings.ENABLE_BRAND_SEARCH_CAROUSEL_COLLECTION_LINK_260910
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.OnClickEventNames.SEARCH_PAGE_TOP_PICKS_PRODUCTS_GRID
import com.faire.layout.SDUISectionFactory
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.generateLayoutID
import com.faire.layout.none
import com.faire.layout.page_template.AugmentedProductSearchTemplate
import com.faire.layout.page_template.AugmentedProductSearchTemplate.IrrelevantCarouselTemplate
import com.faire.layout.page_template.AugmentedProductSearchTemplate.UnmodifiedTemplate
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.MISSION_SEARCH_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_BRAND_COMPONENT_GENERAL_PREFIX
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_HEADER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.TOP_PICKS_TILE_COMPONENT_NAME
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM
import com.faire.layout.page_template.utils.ProductSearchPageTemplateGridEndRefinementUtils.SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP
import com.faire.layout.page_template.utils.ProductSearchPageTemplateIrrelevanceUtils
import com.faire.layout.persistence.AccountUserQueries
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.products.ProductSearchImpressionUtils
import com.faire.layout.retailers.toInsiderFreeShippingCheckerRetailer
import com.faire.layout.search.SearchMissionResolver
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.layout.searchPageUrl
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISpacerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_page_composers.ScrollAwayFilterBarModeResolver
import com.faire.layout.tiles.TileService
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandOffFaireQueryRewritingResponse
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetSearchPageSDUIFiltersRequest
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchFilterPill
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_SEARCH_REFINEMENT_TILES
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.data.WebClientSize
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.InsiderMembershipMessageFetcher
import com.faire.retailers.insider.fromBrand
import com.faire.search.SearchBrandsClient.SearchBrandsProductAwareResponse
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.BOTTOM
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.IRRELEVANCE_CAROUSEL_COMPONENT_NAME
import com.faire.search.SearchPageSDUIComponentHelpers.Companion.TOP
import com.faire.search.SearchPageTileData.ContainerName
import com.faire.search.SearchPageTileData.EnrichedDataByContainer
import com.faire.search.SearchPageTileData.ProductSearchPageTileData
import com.faire.search.SearchPageTileData.SearchPageTileEnrichmentContext
import com.faire.search.SearchSectionDividers.FramedSection
import com.faire.search.client.utils.SearchSource
import com.faire.search.filters.RefinementSectionDeduplicator
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric.Labels
import com.faire.search.metrics.SearchPageProductEnrichmentLatencyMetric.Stage
import com.faire.search.producers.MissionSearchProducerGraph
import com.faire.search.producers.MissionSearchResult
import com.faire.search.producers.ProcessQueryTextResponseCache
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchPageFilteredComponents
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults.BrandSearchResults
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults.MissionSearchResults
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults.ProductSearchResults
import com.faire.search.producers.SearchPageFilteredComponentsProducerGraph
import com.faire.search.producers.SearchPageFilteredComponentsSduiV2ProducerGraph
import com.faire.search.producers.SearchRefinementCardsProducer
import com.faire.search.searcher.SelectedKeyCounter
import com.faire.search.settings.ProductTileGridSettings
import com.faire.search.settings.SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922
import com.faire.search.stream.SearchPageStreamProductUtils
import com.faire.search.stream.SearchPageStreamProductUtils.ComponentChunk
import com.faire.search.stream.SearchProductStreamChunkContext
import com.faire.search.value_prop_banner.SearchValuePropBannerContext
import com.faire.search.value_prop_banner.SearchValuePropBannerHandler
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.util.Optional
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

private const val FILTER_BAR_COMPONENT_CLASS_NAME = "FilterBarComponent"
private const val DEFAULT_CONTAINER_NAME = "default_search_container"
private const val IRRELEVANCE_CAROUSEL_CONTAINER_NAME = "irrelevance_carousel"
private const val BRAND_SEARCH_CONTAINER_NAME = "brand_search_carousel"
private const val MISSION_SEARCH_CONTAINER_NAME = "search_missions_grid"
private const val BRAND_SEARCH_IMPRESSION_PATH = "/api/v3/search/product-aware-brand-search"
private const val MAX_BRAND_SEARCH_TILES = 12
private val DEFAULT_CAROUSEL_DIVIDER_VIEWPORTS = setOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP)
private val MOBILE_AND_TABLET_VIEWPORTS = setOf(WebClientSize.MOBILE, WebClientSize.TABLET)
private val ALL_VIEWPORTS = MOBILE_AND_TABLET_VIEWPORTS + DEFAULT_CAROUSEL_DIVIDER_VIEWPORTS
private val MISSIONS_GRID_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
)

private val ALL_SEARCH_CAROUSEL_CONTAINERS = setOf(ContainerName.IRRELEVANT_CAROUSEL)
private val TOP_PICKS_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS,
    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
)

private val logger = Logger.getLogger(ProductArea.SEARCH)

@Suppress("LargeClass")
@Singleton
internal class LayoutSDUISearchPageFetcher @Inject internal constructor(
    private val categoryRedirectCache: CategoryRedirectCache,
    private val env: Env,
    private val faireExecutors: FaireExecutors,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val searchClient: SearchProductsClient,
    private val searchBrandsClient: SearchBrandsClient,
    private val searchQueryProcessingClient: SearchQueryProcessingClient,
    private val processQueryTextResponseCache: ProcessQueryTextResponseCache,
    private val searchPageSDUIComponentHelpers: SearchPageSDUIComponentHelpers,
    private val searchPageSDUIBrandHeaderHelpers: SearchPageSDUIBrandHeaderHelpers,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val pageTemplateSelector: PageTemplateSelector,
    private val impressionsRecorder: ImpressionsRecorder,
    private val insiderMembershipMessageFetcher: InsiderMembershipMessageFetcher,
    private val wireCache: WireCache,
    private val coreInsiderBenefitService: CoreInsiderBenefitService,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val suggestedBrandCTATextFormatter: SuggestedBrandCTATextFormatter,
    private val searchMissionResolver: SearchMissionResolver,
    private val resultSetIdHasher: ResultSetIdHasher,
    private val missionSearchProducerGraph: MissionSearchProducerGraph,
    private val searchPageFilteredComponentsProducerGraph: SearchPageFilteredComponentsProducerGraph,
    private val searchPageFilteredComponentsSduiV2ProducerGraph: SearchPageFilteredComponentsSduiV2ProducerGraph,
    private val settings: Settings,
    private val productTileGridSettings: ProductTileGridSettings,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val searchPageProductEnricher: SearchPageProductEnricher,
    private val tileService: TileService,
    private val clock: Clock,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScoper: ActionScoper,
    private val transactor: Transactor,
    private val searchValuePropBannerHandler: SearchValuePropBannerHandler,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
    private val scrollAwayFilterBarModeResolver: ScrollAwayFilterBarModeResolver,
) {
    private val missionFiltersExecutor: ExecutorService by lazy {
        val name = "mission-filters"
        if (env.isTest) {
            faireExecutors.newDirectExecutorService(name)
        } else {
            faireExecutors.newVirtualThreadPerTaskExecutor(name)
        }
    }

    fun getSearchFilters(
        query: String?,
        missionToken: String?,
        filterKeys: List<String>,
        retailerToken: Token<RETAILER>?,
        doQuerySpellCheck: Boolean?,
        enableBrandOffFaireQueryRewrite: Boolean?,
        @Suppress("unused")
        resultType: SearchPageResultType,
        request: GetSearchPageSDUIFiltersRequest,
        dataFetchIdentifiers: DataFetchIdentifiers,
        processQueryTextResponse: ProcessQueryTextResponse? = null,
    ): FilterSectionsResponse {
        if (missionToken != null) {
            return getMissionFilters(
                missionToken = missionToken,
                sessionData = sessionDataProvider.get(),
                filterKeys = filterKeys,
            )
        }
        val requestId = dataFetchIdentifiers.rootDataFetchId
        val processedQueryText = processQueryTextResponse ?: processQueryTextResponseCache.processQueryText(
            query = query!!,
            requestId = requestId,
            doQuerySpellCheck = doQuerySpellCheck,
            referrerType = null,
            inputType = null,
            disableQueryRewrite = doQuerySpellCheck == false,
        )
        return when (resultType) {
            SearchPageResultType.PRODUCT_RESULTS -> {
                val response = searchClient.fetchProductFilterSections(
                    searchSource = SearchSource.QUERY_PRODUCTS_WITH_LEAN_TILES,
                    requestId = requestId,
                    retailerToken = retailerToken,
                    queryProductsRequest = QueryProductsRequest(
                        query = processedQueryText.rawQueryText,
                        filterKeys = (processedQueryText.inferredFilterKeys + filterKeys).distinct(),
                        doQuerySpellCheck = doQuerySpellCheck,
                        enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
                    ),
                    processQueryTextResponse = processedQueryText,
                )

                val refinementContainer = response.refinementContainer ?: RefinementContainer()

                FilterSectionsResponse(
                    refinementContainer = refinementContainer,
                    searchFilterPills = response.searchFilterPills,
                    formattedTotalProductsCount = response.formattedTotalProductsCount,
                    totalProductsCount = response.totalProductsCount,
                    selectedKeyCount = SelectedKeyCounter.countSelectedKeys(
                        refinementContainer.refinementSections,
                        refinementContainer.refinementPills,
                    ),
                )
            }
            SearchPageResultType.BRAND_RESULTS -> {
                val response = searchBrandsClient.fetchBrandsProductAwareFilters(
                    searchSource = SearchSource.QUERY_BRANDS_PRODUCT_AWARE,
                    requestId = requestId,
                    retailerToken = retailerToken,
                    filterKeys = filterKeys,
                    doQuerySpellCheck = doQuerySpellCheck,
                    enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
                    processQueryTextResponse = processedQueryText,
                )

                val refinementContainer = response.refinementContainer ?: RefinementContainer()

                recordBrandSearchFilterImpressions(
                    dataFetchIdentifiers = dataFetchIdentifiers,
                    request = request,
                    cachedRequestId = response.cachedRequestId,
                    refinementContainer = refinementContainer,
                )

                FilterSectionsResponse(
                    refinementContainer = refinementContainer,
                    searchFilterPills = response.searchFilterPills,
                    formattedTotalProductsCount = null,
                    selectedKeyCount = SelectedKeyCounter.countSelectedKeys(
                        refinementContainer.refinementSections,
                        refinementContainer.refinementPills,
                    ),
                )
            }
            SearchPageResultType.SEARCH_PAGE_RESULT_TYPE_UNKNOWN -> {
                error("Unsupported result type: $resultType")
            }
        }
    }

    private fun getMissionFilters(
        missionToken: String,
        sessionData: SessionData?,
        filterKeys: List<String>,
    ): FilterSectionsResponse {
        val retailerSessionData = sessionData?.let { RetailerSessionData.fromSessionData(sessionData) }
            ?: return emptyFilterSectionsResponse()
        val retailerToken = retailerSessionData.retailerToken

        val mission = searchMissionResolver.resolve(
            retailerSessionData = retailerSessionData,
            missionToken = missionToken,
        )
        val missionQueryStrings = mission?.newQueries ?: listOf()
        if (missionQueryStrings.isEmpty()) {
            return emptyFilterSectionsResponse()
        }

        val filterResponses = missionFiltersExecutor.parallelMapNotNull(
            missionQueryStrings,
            exceptionHandler = { e, _ -> throw e },
        ) { queryString ->
            val requestId = ImpressionsRecorder.generateRequestId()
            val processedQuery = searchQueryProcessingClient.processQueryText(
                query = queryString,
                requestId = requestId,
                doQuerySpellCheck = false,
                referrerType = null,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
            )
            searchClient.fetchProductFilterSections(
                searchSource = SearchSource.QUERY_PRODUCTS_WITH_LEAN_TILES,
                requestId = requestId,
                retailerToken = retailerToken,
                queryProductsRequest = QueryProductsRequest(
                    query = processedQuery.rawQueryText,
                    filterKeys = filterKeys,
                    inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
                ),
                processQueryTextResponse = processedQuery,
                // MissionSearchResultsProducer disables ads on the corresponding product search.
                // The post-ranking cache key includes disableAds, so we must match that value
                // for the filter augmenter's cache poll to find the cached hits.
                disableAds = true,
                // Part of the post-ranking cache key, so this must match MissionSearchResultsProducer.
                returnCalibratedRankingScore = true,
            )
        }

        return MissionRefinementMerger.merge(filterResponses) ?: run {
            logger.warn("No mission query returned filters, missionToken=$missionToken")
            emptyFilterSectionsResponse()
        }
    }

    /**
     * Components for the search page are based on https://www.notion.so/faire/SDUI-RSC-Driven-Search-Page-on-Web-15a2efb5c25a800e850ef01d77842ea3?pvs=4#1912efb5c25a80f58c8fcfec45a5d177
     */
    fun getSearchFilteredComponents(
        sessionData: SessionData,
        retailerToken: Token<RETAILER>,
        query: String,
        filterKeys: List<String>,
        pageNumber: Long,
        returnRetrievalAndRankingDebugInfo: Boolean,
        containerName: String?,
        doQuerySpellCheck: Boolean?,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        enableBrandOffFaireQueryRewrite: Boolean?,
        imageId: String?,
        resultType: SearchPageResultType,
        missionToken: String? = null,
        dataFetchIdentifiers: DataFetchIdentifiers,
        processQueryTextResponse: ProcessQueryTextResponse? = null,
        requestStartedAtNanos: Long = clock.nanoTime(),
    ): GetSearchPageSDUIFilteredComponentsResponse {
        val requestInformation = actionScopedRequestInformation.getOrThrow()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val mission = missionToken?.let { resolveMission(retailerSessionData, it) }
        if (missionToken != null && mission == null) {
            return getUnresolvedMissionResponse(
                pageNumber = pageNumber,
                filterKeys = filterKeys,
                requestId = dataFetchIdentifiers.rootDataFetchId,
            )
        }
        val isGridImmersionEnabled = retailerSessionData?.let {
            productTileGridSettings.getAndRecordAssignmentOnGridView(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false

        val processedQueryTextResponse = if (missionToken == null) {
            processQueryTextResponse ?: processQueryTextResponseCache.processQueryText(
                query = query,
                requestId = dataFetchIdentifiers.rootDataFetchId,
                doQuerySpellCheck = doQuerySpellCheck,
                referrerType = referrerType,
                inputType = inputType,
                disableQueryRewrite = doQuerySpellCheck == false,
            )
        } else {
            processQueryTextResponse
        }

        val searchPageFilteredComponents = produceSearchPageFilteredComponents(
            sessionData = sessionData,
            query = query,
            filterKeys = filterKeys,
            pageNumber = pageNumber,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            doQuerySpellCheck = doQuerySpellCheck,
            referrerType = referrerType,
            inputType = inputType,
            enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
            imageId = imageId,
            resultType = resultType,
            mission = mission,
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processedQueryTextResponse,
            requestInformation = requestInformation,
            containerName = containerName,
        )

        recordProductEnrichmentLatency(
            startedAtNanos = requestStartedAtNanos,
            stage = Stage.UNARY_ENRICHMENT_START,
            pageNumber = pageNumber,
        )
        val response = finishSearchFilteredComponents(
            searchPageFilteredComponents = searchPageFilteredComponents,
            sessionData = sessionData,
            retailerToken = retailerToken,
            query = query,
            filterKeys = filterKeys,
            pageNumber = pageNumber,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            containerName = containerName,
            referrerType = referrerType,
            resultType = resultType,
            missionToken = missionToken,
            dataFetchIdentifiers = dataFetchIdentifiers,
            requestInformation = requestInformation,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )
        recordProductEnrichmentLatency(
            startedAtNanos = requestStartedAtNanos,
            stage = Stage.UNARY_COMPLETE,
            pageNumber = pageNumber,
        )
        return response
    }

    private fun finishSearchFilteredComponents(
        searchPageFilteredComponents: SearchPageFilteredComponents,
        sessionData: SessionData,
        retailerToken: Token<RETAILER>,
        query: String,
        filterKeys: List<String>,
        pageNumber: Long,
        returnRetrievalAndRankingDebugInfo: Boolean,
        containerName: String?,
        referrerType: SearchRequestReferrerType?,
        resultType: SearchPageResultType,
        missionToken: String?,
        dataFetchIdentifiers: DataFetchIdentifiers,
        requestInformation: RequestInformation,
        isGridImmersionEnabled: Boolean,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        val requestId = searchPageFilteredComponents.requestId
        when (searchPageFilteredComponents.searchResults) {
            is ProductSearchResults -> {
                val pageData = ProductSearchSduiResponseData.from(searchPageFilteredComponents.searchResults)
                val settingsToAssignOnResultsViewFromSearch = SettingsToAssignOnResultsView.create(
                    pageData.settingsToAssignOnResultsView.toSet(),
                    isMainGridEmpty = pageData.isMainGridEmpty,
                    isBrandRelatedProductsEmpty = pageData.brandRelatedProducts.isEmpty(),
                )

                if (pageData.isMainGridEmpty
                    && pageData.brandRelatedProducts.isEmpty()
                ) {
                    val settingsToAssignOnView = settingsToAssignOnResultsViewFromSearch.merge(
                        productTileGridSettings.consume().mapToSet { it.name },
                    )
                    return getNoResultResponse(
                        pageNumber = pageNumber,
                        query = query,
                        filterKeys = filterKeys,
                        brandOffFaireQueryRewritingResponse = pageData.brandOffFaireQueryRewritingResponse,
                        requestId = requestId,
                        settingsToAssignOnNoResults = settingsToAssignOnView.settingsToAssignOnNoResults,
                        isGridImmersionEnabled = isGridImmersionEnabled,
                        requestInformation = requestInformation,
                        retailerToken = retailerToken,
                        resultType = resultType,
                    )
                }

                val templateAndComponents = getProductSearchTemplateAndComponents(
                    sessionData = sessionData,
                    retailerToken = retailerToken,
                    query = query,
                    pageNumber = pageNumber,
                    containerName = containerName,
                    pageData = pageData,
                    requestInformation = requestInformation,
                    requestId = requestId,
                    settingsToAssignOnResultsViewFromSearch = settingsToAssignOnResultsViewFromSearch,
                    searchPageFilteredComponents = searchPageFilteredComponents,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    referrerType = referrerType,
                    missionToken = missionToken,
                    dataFetchIdentifiers = dataFetchIdentifiers,
                )

                val pageLayoutConfig = templateAndComponents.pageTemplate.getFPSLayoutConfig(
                    aboveFilterBarLayoutComponents = templateAndComponents.aboveFilterBarLayoutComponents,
                    components = templateAndComponents.components,
                )

                return GetSearchPageSDUIFilteredComponentsResponse(
                    // show filters when results are not empty, or when filters are applied even if no results
                    showFilters = !pageData.isMainGridEmpty || filterKeys.isNotEmpty(),
                    aboveFilterBarLayoutComponents = buildAboveFilterBarLayoutComponents(
                        components = templateAndComponents.aboveFilterBarLayoutComponents,
                        isGridImmersionEnabled = isGridImmersionEnabled,
                        responsiveComponentLayoutConfigs = pageLayoutConfig.aboveFilterLayoutConfig,
                    ),
                    paginationData = pageData.paginationData,
                    layoutComponents = buildGridLayoutComponents(
                        components = templateAndComponents.components,
                        isGridImmersionEnabled = isGridImmersionEnabled,
                        responsiveComponentLayoutConfigs = pageLayoutConfig.layoutConfig,
                        useAtcDesktopRowSpacing = searchPageSDUIComponentHelpers.isSearchWebAtcButtonEnabled(),
                    ),

                    // metadata
                    productTokens = pageData.renderedProductTokens,
                    requestId = requestId,
                    retrievalDebugInfoQueries = if (returnRetrievalAndRankingDebugInfo) {
                        pageData.retrievalAndRankingDebugInfo?.retrievalDebugInfo?.queries ?: listOf()
                    } else {
                        listOf()
                    },
                )
            }
            is BrandSearchResults -> {
                val response = searchPageFilteredComponents.searchResults.response
                // Brand search doesn't currently support assigning settings on brand results view, only for the product tiles
                val settingsToAssignOnResultsViewFromSearch = SettingsToAssignOnResultsView.create(
                    settings = response.settingsToAssignOnProductTileView.toSet(),
                    isMainGridEmpty = true,
                    isBrandRelatedProductsEmpty = response.brandRelatedProducts.isEmpty(),
                )

                if (response.brandTokens.isEmpty() && response.brandRelatedProducts.isEmpty()) {
                    val settingsToAssignOnView = settingsToAssignOnResultsViewFromSearch.merge(
                        productTileGridSettings.consume().mapToSet { it.name },
                    )
                    return getNoResultResponse(
                        pageNumber = pageNumber,
                        query = query,
                        brandOffFaireQueryRewritingResponse = response.brandOffFaireQueryRewritingResponse,
                        filterKeys = filterKeys,
                        requestId = requestId,
                        settingsToAssignOnNoResults = settingsToAssignOnView.settingsToAssignOnNoResults,
                        isGridImmersionEnabled = isGridImmersionEnabled,
                        requestInformation = requestInformation,
                        retailerToken = retailerToken,
                        resultType = resultType,
                    )
                }

                val responseWrapper = SearchProductsRpcSduiResponse(
                    suggestedBrandToken = response.suggestedBrandToken?.id,
                    brandRelatedProducts = response.brandRelatedProducts,
                )
                val context = SearchPageTileEnrichmentContext(
                    retrievalAndRankingDebugInfo = null,
                    sessionData = sessionData,
                    pageNumber = pageNumber,
                    suggestedBrandToken = response.suggestedBrandToken?.id,
                    requestInformation = requestInformation,
                )
                val enrichedProductsAndBrands = searchPageProductEnricher.enrichProducts(
                    tileData = ProductSearchPageTileData(
                        searchProductsRpcSduiResponse = responseWrapper,
                        searchPageTileEnrichmentContext = context,
                        mainGridRenderingConfig = ProductSearchRenderingConfigResolver.resolve(
                            inputType = searchPageFilteredComponents.queryProductsRequest.inputType,
                            filterKeys = searchPageFilteredComponents.queryProductsRequest.filterKeys,
                        ),
                        verticalTilesCacheKey = ProductSearchPageTileData.verticalTilesCacheKeyFor(
                            searchPageFilteredComponents.queryProductsRequest,
                        ),
                    ),
                    displayPage = ComponentDisplayPage.SEARCH_PAGE,
                )

                // Consume any settings evaluated while generating LeanProductTiles that need to be assigned on results view
                val layoutSettings = productTileGridSettings.consume().mapToSet { it.name }
                val combinedSettingsToAssignOnResultsView = settingsToAssignOnResultsViewFromSearch.merge(layoutSettings)

                val brandSearchCandidate = resolveBrandSearchCandidate(
                    leanProductTiles = enrichedProductsAndBrands
                        .leanProductTileByContainer[ContainerName.BRAND_SEARCH].orEmpty(),
                    brandsByToken = enrichedProductsAndBrands
                        .brandByContainer[ContainerName.BRAND_SEARCH].orEmpty(),
                )
                val isBrandSearchPresent = brandSearchCandidate != null

                val aboveFilterBarLayoutComponents = getAboveFilterBarLayoutComponents(
                    retailerToken = retailerToken,
                    query = query,
                    pageNumber = pageNumber,
                    requestId = requestId,
                    brandSearchCandidate = brandSearchCandidate,
                    settingsToAssignOnBrandProductView = combinedSettingsToAssignOnResultsView.settingsToAssignOnBrandProductView,
                    brandOffFaireQueryRewritingResponse = response.brandOffFaireQueryRewritingResponse,
                    queryCorrection = searchPageFilteredComponents.queryCorrection,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    missionToken = missionToken,
                )

                val queryProductsRequestData = QueryProductsRequestData.fromProto(
                    proto = searchPageFilteredComponents.queryProductsRequest,
                    sessionData = sessionData,
                )

                // Record impression request, product, and brand impressions
                // Multiple product containers are present in addition to the main component
                val productContainerDefinitions = getProductContainerNamesAndDefinitions(containerName)
                // At most 1 brand container, the main component, is present. (Zero if main component is a product container)
                val brandContainerDefinition = getBrandContainerDefinition(containerName)
                val allComponentContainerData = if (resultType == SearchPageResultType.PRODUCT_RESULTS) {
                    getAllComponentContainerData(
                        productContainerDefinitions = productContainerDefinitions.values.toSet(), // Containers should not have duplicates
                        brandContainerDefinitions = setOf(),
                    )
                } else {
                    // This is a brand search so we should default to brand containers.
                    getAllComponentContainerData(
                        productContainerDefinitions = setOf(),
                        brandContainerDefinitions = setOf(brandContainerDefinition),
                    )
                }

                val impressionRequest = impressionsRecorder.storeImpressionRequest(
                    request = queryProductsRequestData,
                    path = BRAND_SEARCH_IMPRESSION_PATH,
                    requestId = requestId,
                    cachedRequestId = response.cachedRequestId,
                    componentContainerData = allComponentContainerData,
                    rootDataFetchId = requestId,
                    serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
                )

                recordProductTileImpressions(
                    impressionRequest = impressionRequest,
                    requestContainerName = containerName,
                    enrichedProductsAndBrands = enrichedProductsAndBrands,
                    containerNamesToDefinitions = productContainerDefinitions,
                )

                val components = getBrandSearchComponentsAndRecordImpressions(
                    containerName = containerName,
                    requestInformation = requestInformation,
                    requestId = requestId,
                    settingsToAssignOnResultsView = combinedSettingsToAssignOnResultsView,
                    response = response,
                    isBrandSearchPresent = isBrandSearchPresent,
                    impressionRequest = impressionRequest,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    container = brandContainerDefinition,
                )

                // Filter out desktop-only components for mobile apps
                val finalComponents = finalizeViewportComponents(components, requestInformation.isMobileApp)
                val finalAboveFilterBarComponents =
                    finalizeViewportComponents(aboveFilterBarLayoutComponents, requestInformation.isMobileApp)

                val pageLayoutConfig = searchPageFilteredComponents.pageTemplate.template.getFPSLayoutConfig(
                    aboveFilterBarLayoutComponents = finalAboveFilterBarComponents,
                    components = finalComponents,
                )

                return GetSearchPageSDUIFilteredComponentsResponse(
                    // show filters when results are not empty, or when filters are applied even if no results
                    showFilters = response.brandTokens.isNotEmpty() || filterKeys.isNotEmpty(),
                    aboveFilterBarLayoutComponents = buildAboveFilterBarLayoutComponents(
                        components = finalAboveFilterBarComponents,
                        isGridImmersionEnabled = isGridImmersionEnabled,
                        responsiveComponentLayoutConfigs = pageLayoutConfig.aboveFilterLayoutConfig,
                    ),
                    paginationData = response.paginationData.toPaginationData(),
                    layoutComponents = buildGridLayoutComponents(
                        components = finalComponents,
                        isGridImmersionEnabled = isGridImmersionEnabled,
                        responsiveComponentLayoutConfigs = pageLayoutConfig.layoutConfig,
                    ),

                    productTokens = listOf(),
                    requestId = requestId,
                    // Brand centric search does not support debug info for retrieval
                    retrievalDebugInfoQueries = listOf(),
                )
            }
            is MissionSearchResults -> {
                return getMissionSearchResponse(
                    searchPageFilteredComponents = searchPageFilteredComponents,
                    missionResults = searchPageFilteredComponents.searchResults.results,
                    requestId = requestId,
                    sessionData = sessionData,
                    requestInformation = requestInformation,
                    pageNumber = pageNumber,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    filterKeys = filterKeys,
                    dataFetchIdentifiers = dataFetchIdentifiers,
                )
            }
        }
    }

    fun streamSearchFilteredComponents(
        sessionData: SessionData,
        retailerToken: Token<RETAILER>,
        query: String,
        filterKeys: List<String>,
        pageNumber: Long,
        returnRetrievalAndRankingDebugInfo: Boolean,
        containerName: String?,
        doQuerySpellCheck: Boolean?,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        enableBrandOffFaireQueryRewrite: Boolean?,
        imageId: String?,
        resultType: SearchPageResultType,
        missionToken: String? = null,
        dataFetchIdentifiers: DataFetchIdentifiers,
        processQueryTextResponse: ProcessQueryTextResponse? = null,
        requestStartedAtNanos: Long,
    ): Sequence<GetSearchPageSDUIFilteredComponentsResponse> = sequence {
        val requestInformation = actionScopedRequestInformation.getOrThrow()
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
        val mission = missionToken?.let { resolveMission(retailerSessionData, it) }
        if (missionToken != null && mission == null) {
            yield(
                getUnresolvedMissionResponse(
                    pageNumber = pageNumber,
                    filterKeys = filterKeys,
                    requestId = dataFetchIdentifiers.rootDataFetchId,
                ),
            )
            return@sequence
        }
        val isGridImmersionEnabled = retailerSessionData?.let {
            productTileGridSettings.getAndRecordAssignmentOnGridView(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false

        val searchPageFilteredComponents = produceSearchPageFilteredComponents(
            sessionData = sessionData,
            query = query,
            filterKeys = filterKeys,
            pageNumber = pageNumber,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            doQuerySpellCheck = doQuerySpellCheck,
            referrerType = referrerType,
            inputType = inputType,
            enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
            imageId = imageId,
            resultType = resultType,
            mission = mission,
            dataFetchIdentifiers = dataFetchIdentifiers,
            processQueryTextResponse = processQueryTextResponse,
            requestInformation = requestInformation,
            containerName = containerName,
        )

        val pageData = (searchPageFilteredComponents.searchResults as? ProductSearchResults)
            ?.let { ProductSearchSduiResponseData.from(it) }
        recordProductEnrichmentLatency(
            startedAtNanos = requestStartedAtNanos,
            stage = Stage.STREAMING_ENRICHMENT_START,
            pageNumber = pageNumber,
        )
        if (pageData == null ||
            !SearchPageStreamProductUtils.shouldChunk(
                isMobileApp = requestInformation.isMobileApp,
                pageSize = searchPageFilteredComponents.pageTemplate.template.pageSize,
                mainGridProductCount = pageData.gridProducts.size,
            )
        ) {
            yield(
                finishSearchFilteredComponents(
                    searchPageFilteredComponents = searchPageFilteredComponents,
                    sessionData = sessionData,
                    retailerToken = retailerToken,
                    query = query,
                    filterKeys = filterKeys,
                    pageNumber = pageNumber,
                    returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
                    containerName = containerName,
                    referrerType = referrerType,
                    resultType = resultType,
                    missionToken = missionToken,
                    dataFetchIdentifiers = dataFetchIdentifiers,
                    requestInformation = requestInformation,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                ),
            )
            recordProductEnrichmentLatency(
                startedAtNanos = requestStartedAtNanos,
                stage = Stage.STREAM_FIRST_EVENT,
                pageNumber = pageNumber,
            )
            return@sequence
        }

        val isBrandSearchPresent = pageData.brandRelatedProducts.isNotEmpty()
        val settingsToAssignOnResultsViewFromSearch = SettingsToAssignOnResultsView.create(
            pageData.settingsToAssignOnResultsView.toSet(),
            isMainGridEmpty = pageData.isMainGridEmpty,
            isBrandRelatedProductsEmpty = pageData.brandRelatedProducts.isEmpty(),
        )
        val layoutChunks = SearchPageStreamProductUtils.chunkSearchPage(
            layoutTemplate = getAugmentedPageTemplate(
                pageNumber = pageNumber.toInt(),
                searchPageFilteredComponents = searchPageFilteredComponents,
                pageData = pageData,
                useIrrelevanceCarouselTreatmentStyling = pageData.isClassicIrrelevanceCarouselTreatment(sessionData),
                isMobileApp = requestInformation.isMobileApp,
            ).template.layoutTemplate,
            pageData = pageData,
        )
        val streamChunkContext = SearchProductStreamChunkContext(
            isBrandSearchPresent = isBrandSearchPresent,
            impressionRequest = storeProductSearchImpressionRequest(
                sessionData = sessionData,
                searchPageFilteredComponents = searchPageFilteredComponents,
                pageData = pageData,
                dataFetchIdentifiers = dataFetchIdentifiers,
                containerName = containerName,
            ),
        )

        val primaryTemplateAndComponents = getProductSearchTemplateAndComponents(
            sessionData = sessionData,
            retailerToken = retailerToken,
            query = query,
            pageNumber = pageNumber,
            containerName = containerName,
            pageData = layoutChunks.event1.pageData,
            requestInformation = requestInformation,
            requestId = searchPageFilteredComponents.requestId,
            settingsToAssignOnResultsViewFromSearch = settingsToAssignOnResultsViewFromSearch,
            searchPageFilteredComponents = searchPageFilteredComponents,
            isGridImmersionEnabled = isGridImmersionEnabled,
            referrerType = referrerType,
            missionToken = missionToken,
            dataFetchIdentifiers = dataFetchIdentifiers,
            streamChunkContext = streamChunkContext,
            streamChunk = ComponentChunk.PRIMARY,
        )
        val primaryPageTemplate = primaryTemplateAndComponents.pageTemplate
        val primaryAboveFilterLayoutConfig = primaryPageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = primaryTemplateAndComponents.aboveFilterBarLayoutComponents,
            components = listOf(),
        ).aboveFilterLayoutConfig
        val primaryLayoutConfig = primaryPageTemplate.computeLayoutConfig(
            components = primaryTemplateAndComponents.components,
            template = layoutChunks.event1.template,
        )
        yield(
            GetSearchPageSDUIFilteredComponentsResponse(
                showFilters = !pageData.isMainGridEmpty || filterKeys.isNotEmpty(),
                aboveFilterBarLayoutComponents = buildAboveFilterBarLayoutComponents(
                    components = primaryTemplateAndComponents.aboveFilterBarLayoutComponents,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    responsiveComponentLayoutConfigs = primaryAboveFilterLayoutConfig,
                ),
                paginationData = pageData.paginationData,
                layoutComponents = buildGridLayoutComponents(
                    components = primaryTemplateAndComponents.components,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    responsiveComponentLayoutConfigs = primaryLayoutConfig,
                    useAtcDesktopRowSpacing = searchPageSDUIComponentHelpers.isSearchWebAtcButtonEnabled(),
                ),
                productTokens = layoutChunks.event1.pageData.renderedProductTokens,
                requestId = searchPageFilteredComponents.requestId,
                retrievalDebugInfoQueries = if (returnRetrievalAndRankingDebugInfo) {
                    pageData.retrievalAndRankingDebugInfo?.retrievalDebugInfo?.queries ?: listOf()
                } else {
                    listOf()
                },
            ),
        )
        recordProductEnrichmentLatency(
            startedAtNanos = requestStartedAtNanos,
            stage = Stage.STREAM_FIRST_EVENT,
            pageNumber = pageNumber,
        )

        val remainderTemplateAndComponents = getProductSearchTemplateAndComponents(
            sessionData = sessionData,
            retailerToken = retailerToken,
            query = query,
            pageNumber = pageNumber,
            containerName = containerName,
            pageData = layoutChunks.event2.pageData,
            requestInformation = requestInformation,
            requestId = searchPageFilteredComponents.requestId,
            settingsToAssignOnResultsViewFromSearch = settingsToAssignOnResultsViewFromSearch,
            searchPageFilteredComponents = searchPageFilteredComponents,
            isGridImmersionEnabled = isGridImmersionEnabled,
            referrerType = referrerType,
            missionToken = missionToken,
            dataFetchIdentifiers = dataFetchIdentifiers,
            streamChunkContext = streamChunkContext,
            streamChunk = ComponentChunk.REMAINDER,
            productTileStartIndex = primaryTemplateAndComponents.recordedMainGridTileCount,
            predeterminedShowVerticalTiles = primaryTemplateAndComponents.mainGridShowsVerticalTiles,
        )
        val remainderGridComponents = remainderTemplateAndComponents.components
        val remainderLayoutConfig = primaryPageTemplate.computeLayoutConfig(
            components = remainderGridComponents,
            template = layoutChunks.event2.template,
            priorComponents = primaryTemplateAndComponents.components,
        )
        yield(
            GetSearchPageSDUIFilteredComponentsResponse(
                showFilters = !pageData.isMainGridEmpty || filterKeys.isNotEmpty(),
                paginationData = pageData.paginationData,
                layoutComponents = buildGridLayoutComponents(
                    components = remainderGridComponents,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    responsiveComponentLayoutConfigs = remainderLayoutConfig,
                    useAtcDesktopRowSpacing = searchPageSDUIComponentHelpers.isSearchWebAtcButtonEnabled(),
                ),
                productTokens = (
                    layoutChunks.event2.pageData.gridProducts +
                        layoutChunks.event2.pageData.irrelevantProducts
                    ).mapNotNull { it.token },
                requestId = searchPageFilteredComponents.requestId,
                retrievalDebugInfoQueries = listOf(),
            ),
        )
        primaryPageTemplate.recordComponentUsage(
            components = primaryTemplateAndComponents.components + remainderGridComponents,
            layoutConfigs = ResponsiveComponentLayoutConfigs(
                mobileAndAbove = primaryLayoutConfig.mobileAndAbove + remainderLayoutConfig.mobileAndAbove,
                tabletAndAbove = primaryLayoutConfig.tabletAndAbove + remainderLayoutConfig.tabletAndAbove,
                desktopAndAbove = primaryLayoutConfig.desktopAndAbove + remainderLayoutConfig.desktopAndAbove,
                xLargeAndAbove = primaryLayoutConfig.xLargeAndAbove + remainderLayoutConfig.xLargeAndAbove,
            ),
        )
        recordProductEnrichmentLatency(
            startedAtNanos = requestStartedAtNanos,
            stage = Stage.STREAM_COMPLETE,
            pageNumber = pageNumber,
        )
    }

    private fun recordProductEnrichmentLatency(
        startedAtNanos: Long,
        stage: Stage,
        pageNumber: Long,
    ) {
        if (actionScopedRequestInformation.getOrThrow().isMobileApp) {
            return
        }

        SearchPageProductEnrichmentLatencyMetric.record(
            TimeUnit.NANOSECONDS.toMillis(clock.nanoTime() - startedAtNanos),
            Labels.STAGE withValue stage,
            Labels.IS_PAGE_ONE withValue (pageNumber == 1L),
        )
    }

    private fun resolveMission(retailerSessionData: RetailerSessionData?, missionToken: String): SearchMission? {
        return retailerSessionData?.let { searchMissionResolver.resolve(it, missionToken) }
    }

    private fun produceSearchPageFilteredComponents(
        sessionData: SessionData,
        query: String,
        filterKeys: List<String>,
        pageNumber: Long,
        returnRetrievalAndRankingDebugInfo: Boolean,
        doQuerySpellCheck: Boolean?,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        enableBrandOffFaireQueryRewrite: Boolean?,
        imageId: String?,
        resultType: SearchPageResultType,
        mission: SearchMission?,
        dataFetchIdentifiers: DataFetchIdentifiers,
        processQueryTextResponse: ProcessQueryTextResponse?,
        requestInformation: RequestInformation,
        containerName: String?,
    ): SearchPageFilteredComponents {
        val productContainerDefinition = getMainProductContainerDefinition(containerName)
            .takeIf { resultType == SearchPageResultType.PRODUCT_RESULTS }
        return when {
            mission != null -> missionSearchProducerGraph.produce(
                query = query,
                pageNumber = pageNumber,
                doQuerySpellCheck = doQuerySpellCheck == true,
                requestId = dataFetchIdentifiers.rootDataFetchId,
                dataFetchIdentifiers = dataFetchIdentifiers,
                referrerType = referrerType,
                inputType = inputType,
                sessionData = sessionData,
                requestInformation = requestInformation,
                resultType = resultType,
                mission = mission,
                filterKeys = filterKeys,
                processQueryTextResponse = processQueryTextResponse,
                productContainerDefinition = MISSIONS_GRID_CONTAINER_DEFINITION,
            )
            resultType == SearchPageResultType.PRODUCT_RESULTS ->
                searchPageFilteredComponentsSduiV2ProducerGraph.produce(
                    query = query,
                    pageNumber = pageNumber,
                    filterKeys = filterKeys,
                    returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
                    doQuerySpellCheck = doQuerySpellCheck == true,
                    requestId = dataFetchIdentifiers.rootDataFetchId,
                    dataFetchIdentifiers = dataFetchIdentifiers,
                    referrerType = referrerType,
                    inputType = inputType,
                    enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite == true,
                    imageId = imageId,
                    sessionData = sessionData,
                    requestInformation = requestInformation,
                    resultType = resultType,
                    processQueryTextResponse = processQueryTextResponse,
                )
            // Dead: every caller passes PRODUCT_RESULTS, so this branch and BRAND_RESULTS are unreachable in production. Remove together.
            else -> searchPageFilteredComponentsProducerGraph.produce(
                query = query,
                pageNumber = pageNumber,
                filterKeys = filterKeys,
                returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
                doQuerySpellCheck = doQuerySpellCheck == true,
                requestId = dataFetchIdentifiers.rootDataFetchId,
                dataFetchIdentifiers = dataFetchIdentifiers,
                referrerType = referrerType,
                inputType = inputType,
                enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite == true,
                imageId = imageId,
                sessionData = sessionData,
                requestInformation = requestInformation,
                resultType = resultType,
                processQueryTextResponse = processQueryTextResponse,
                productContainerDefinition = productContainerDefinition,
            )
        }
    }

    fun getViewLayoutByPosition(
        viewLayoutPlacement: ViewLayoutPlacement,
        query: String?,
        resultType: SearchPageResultType,
        sessionData: SessionData?,
        missionToken: String? = null,
    ): ViewLayout {
        val requestId = ImpressionsRecorder.generateRequestId()
        val sections = if (viewLayoutPlacement == ViewLayoutPlacement.FPS) {
            val valuePropBannerSection = if (missionToken == null) {
                maybeGetValuePropBannerSectionForMobile(
                    sessionData = sessionData,
                    requestId = requestId,
                    query = query,
                )
            } else {
                null
            }
            val fpsSection = createFilterablePaginatedSection(
                requestId = requestId,
                sessionData = sessionData,
                sectionPosition = if (valuePropBannerSection != null) 2 else 1,
            )
            listOfNotNull(valuePropBannerSection) + fpsSection
        } else {
            listOf()
        }

        val displayType = when (resultType) {
            SearchPageResultType.BRAND_RESULTS -> DisplayPageType.SEARCH_BRANDS_RESULTS_PAGE
            SearchPageResultType.SEARCH_PAGE_RESULT_TYPE_UNKNOWN,
            SearchPageResultType.PRODUCT_RESULTS,
            -> DisplayPageType.SEARCH_PAGE
        }

        val viewInstanceIdentifier = if (missionToken != null) {
            "SEARCH_MISSION|$missionToken"
        } else {
            query
        }

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = displayType,
                viewInstanceIdentifier = viewInstanceIdentifier,
                requestId = requestId,
                containerIdentifier = "search_sdui_page",
            ),
            content = sections,
        )
    }

    private fun maybeGetValuePropBannerSectionForMobile(
        sessionData: SessionData?,
        requestId: String,
        query: String?,
    ): Section? {
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp != true || sessionData == null) {
            return null
        }
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        val valuePropBannerComponents = maybeBuildValuePropBannerComponents(
            retailerSessionData = retailerSessionData,
            query = query.orEmpty(),
            requestId = requestId,
            isMobileApp = true,
        )
        if (valuePropBannerComponents.isEmpty()) {
            return null
        }
        return SDUISectionFactory.createLayoutSection(
            components = valuePropBannerComponents,
            layout = SDUISectionFactory.createStackLayout(
                rowSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
            ),
            sectionPosition = 1,
            isRequiredForInteractivity = false,
            style = SectionStyle(
                responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.R),
            ),
        )
    }

    private fun maybeBuildValuePropBannerComponents(
        retailerSessionData: RetailerSessionData,
        query: String,
        requestId: String?,
        isMobileApp: Boolean,
    ): List<Component> {
        return searchValuePropBannerHandler.maybeBuildBanner(
            SearchValuePropBannerContext(
                retailerSessionData = retailerSessionData,
                query = query,
                requestId = requestId,
                isMobileApp = isMobileApp,
            ),
        )
    }

    private fun getProductSearchTemplateAndComponents(
        sessionData: SessionData,
        retailerToken: Token<RETAILER>,
        query: String,
        pageNumber: Long,
        containerName: String?,
        pageData: ProductSearchSduiResponseData,
        requestInformation: RequestInformation,
        requestId: String,
        settingsToAssignOnResultsViewFromSearch: SettingsToAssignOnResultsView,
        searchPageFilteredComponents: SearchPageFilteredComponents,
        isGridImmersionEnabled: Boolean,
        referrerType: SearchRequestReferrerType? = null,
        missionToken: String? = null,
        dataFetchIdentifiers: DataFetchIdentifiers,
        streamChunkContext: SearchProductStreamChunkContext? = null,
        streamChunk: ComponentChunk? = null,
        productTileStartIndex: Int = 0,
        predeterminedShowVerticalTiles: Boolean? = null,
    ): TemplateAndComponents {
        // enrich products and related brands
        val englishQuery = searchPageFilteredComponents.englishQuery

        val colorFilterKeys = searchPageFilteredComponents.queryProductsRequest.filterKeys
            .filter { it.startsWith(SearchFilterKeys.COLOR_ATTRIBUTE_FILTER_KEY_PREFIX) }

        val isClassicIrrelevanceCarouselTreatment = pageData.isClassicIrrelevanceCarouselTreatment(sessionData)

        // Override the English query and color filter keys in action scope for this specific enrichment operation
        val context = SearchPageTileEnrichmentContext(
            retrievalAndRankingDebugInfo = pageData.retrievalAndRankingDebugInfo,
            sessionData = sessionData,
            pageNumber = pageNumber,
            suggestedBrandToken = pageData.suggestedBrandToken,
            requestInformation = requestInformation,
            predeterminedShowVerticalTiles = predeterminedShowVerticalTiles,
        )
        val enrichedProductsAndBrands = actionScoper.executeWithOverridingData(
            mapOf(
                seedMapEntry(Optional.of(EnglishQuery(englishQuery))),
                seedMapEntry(Optional.of(ColorFilterKeys(colorFilterKeys))),
            ),
        ) {
            searchPageProductEnricher.enrichProducts(
                tileData = ProductSearchPageTileData.from(
                    pageData = pageData,
                    searchPageTileEnrichmentContext = context,
                    mainGridRenderingConfig = ProductSearchRenderingConfigResolver.resolve(
                        inputType = searchPageFilteredComponents.queryProductsRequest.inputType,
                        filterKeys = searchPageFilteredComponents.queryProductsRequest.filterKeys,
                    ),
                    verticalTilesCacheKey = ProductSearchPageTileData.verticalTilesCacheKeyFor(
                        searchPageFilteredComponents.queryProductsRequest,
                    ),
                ),
                displayPage = ComponentDisplayPage.SEARCH_PAGE,
            )
        }

        val brandSearchCandidate = resolveBrandSearchCandidate(
            leanProductTiles = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.BRAND_SEARCH].orEmpty(),
            brandsByToken = enrichedProductsAndBrands.brandByContainer[ContainerName.BRAND_SEARCH].orEmpty(),
        )
        val isBrandSearchPresent = streamChunkContext?.isBrandSearchPresent ?: (brandSearchCandidate != null)

        val useIrrelevanceCarouselTreatmentStyling = isClassicIrrelevanceCarouselTreatment

        val layoutSettings = if (streamChunk == ComponentChunk.PRIMARY) {
            productTileGridSettings.peekRecordedSettingNames().toSet()
        } else {
            productTileGridSettings.consume().mapToSet { it.name }
        }
        val combinedSettingsToAssignOnResultsView = settingsToAssignOnResultsViewFromSearch.merge(layoutSettings)

        val aboveFilterBarLayoutComponents = if (streamChunk == ComponentChunk.REMAINDER) {
            listOf()
        } else {
            getAboveFilterBarLayoutComponents(
                retailerToken = retailerToken,
                query = query,
                pageNumber = pageNumber,
                requestId = requestId,
                brandSearchCandidate = brandSearchCandidate,
                settingsToAssignOnBrandProductView = combinedSettingsToAssignOnResultsView.settingsToAssignOnBrandProductView,
                brandOffFaireQueryRewritingResponse = pageData.brandOffFaireQueryRewritingResponse,
                queryCorrection = searchPageFilteredComponents.queryCorrection,
                isGridImmersionEnabled = isGridImmersionEnabled,
                referrerType = referrerType,
                missionToken = missionToken,
            )
        }

        val augmentedTemplate = getAugmentedPageTemplate(
            pageNumber = pageNumber.toInt(),
            searchPageFilteredComponents = searchPageFilteredComponents,
            pageData = pageData,
            useIrrelevanceCarouselTreatmentStyling = useIrrelevanceCarouselTreatmentStyling,
            isMobileApp = requestInformation.isMobileApp,
        )
        val carouselImpressionEvents = getCarouselImpressionEvents(
            augmentedTemplate = augmentedTemplate,
            templateBeforeCarouselInjection = searchPageFilteredComponents.pageTemplate.template,
        )

        val isImageCarouselEnabled = RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) }
            ?: false

        val carouselRowIndex = (augmentedTemplate as? IrrelevantCarouselTemplate)?.irrelevantRowIndex
        val dividerViewportsByName = SearchSectionDividers.dividerViewportsByName(
            augmentedTemplate.template.layoutTemplate,
        )

        // get component on the primary sections of page below filter bar.
        val components = getPrimarySectionComponents(
            pageData = pageData,
            enrichedProductsAndBrands = enrichedProductsAndBrands,
            sessionData = sessionData,
            query = query,
            requestId = requestId,
            requestInformation = requestInformation,
            settingsToAssignOnResultsView = combinedSettingsToAssignOnResultsView,
            queryCorrection = searchPageFilteredComponents.queryCorrection,
            carouselRowIndex = carouselRowIndex,
            dividerViewportsByName = dividerViewportsByName,
            isBrandSearchPresent = isBrandSearchPresent,
            isGridImmersionEnabled = isGridImmersionEnabled,
            isFirstPage = pageNumber == 1L && streamChunk != ComponentChunk.REMAINDER,
            isImageCarouselEnabled = isImageCarouselEnabled,
            useIrrelevanceCarouselTreatmentStyling = useIrrelevanceCarouselTreatmentStyling,
            hideFindSimilarOnTreatmentCarousels = isClassicIrrelevanceCarouselTreatment,
            carouselImpressionEvents = carouselImpressionEvents,
            gridEndRefinementCards = if (streamChunk == ComponentChunk.PRIMARY) {
                listOf()
            } else {
                searchPageFilteredComponents.refinementCards[GRID_END]
            },
            eligibleForGridEndRefinement = streamChunk != ComponentChunk.PRIMARY &&
                searchPageFilteredComponents.eligibleForGridEndRefinement,
            productTileStartIndex = productTileStartIndex,
        )

        val productContainerDefinitions = getProductContainerNamesAndDefinitions(containerName)
        val impressionRequest = if (streamChunkContext == null) {
            storeProductSearchImpressionRequest(
                sessionData = sessionData,
                searchPageFilteredComponents = searchPageFilteredComponents,
                pageData = pageData,
                dataFetchIdentifiers = dataFetchIdentifiers,
                containerName = containerName,
            )
        } else {
            streamChunkContext.impressionRequest
        }

        // Map each tile's impression ID to the per-RPC-call IDs of its source Search call so the
        // per-tile join keys are recorded on each ProductImpression.
        val pageImpressionIds = enrichedProductsAndBrands.leanProductTileByContainer
            .values
            .flatten()
            .mapNotNull { it.product?.impressionId }
        val originatingDataFetchIdByImpressionId = pageData.originatingDataFetchId
            ?.let { fetchId -> pageImpressionIds.associateWith { fetchId } }
            .orEmpty()
        val postSlottingCandidateSetIdByImpressionId = pageData.postSlottingCandidateSetId
            ?.let { candidateSetId -> pageImpressionIds.associateWith { candidateSetId } }
            .orEmpty()

        recordProductTileImpressions(
            impressionRequest = impressionRequest,
            requestContainerName = containerName,
            enrichedProductsAndBrands = enrichedProductsAndBrands,
            containerNamesToDefinitions = productContainerDefinitions,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = pageData.originatingDataFetchV2IdByImpressionId(),
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
            renderedCarouselContainers = carouselImpressionEvents.keys,
            productTileStartIndex = productTileStartIndex,
        )

        // Filter out desktop-only components for mobile apps
        val finalComponents = finalizeViewportComponents(components, requestInformation.isMobileApp)
        val finalAboveFilterBarComponents = finalizeViewportComponents(aboveFilterBarLayoutComponents, requestInformation.isMobileApp)
        return TemplateAndComponents(
            pageTemplate = augmentedTemplate.template,
            components = finalComponents,
            aboveFilterBarLayoutComponents = finalAboveFilterBarComponents,
            recordedMainGridTileCount = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.MAIN_SEARCH]
                .orEmpty()
                .size,
            mainGridShowsVerticalTiles = enrichedProductsAndBrands.showsVerticalTiles(ContainerName.MAIN_SEARCH),
        )
    }

    private fun getUnresolvedMissionResponse(
        pageNumber: Long,
        filterKeys: List<String>,
        requestId: String,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        LayoutSDUISearchPageUnresolvedMissionMetric.increment()
        return getMissionNoResultsResponse(
            titleText = stringTranslator.get("layout.mission_search.unavailable.title"),
            subTitleText = stringTranslator.get("layout.mission_search.unavailable.subtitle"),
            pageNumber = pageNumber,
            filterKeys = filterKeys,
            requestId = requestId,
            isGridImmersionEnabled = false,
            paginationData = null,
        )
    }

    private fun getMissionNoResultsResponse(
        titleText: String,
        subTitleText: String,
        pageNumber: Long,
        filterKeys: List<String>,
        requestId: String,
        isGridImmersionEnabled: Boolean,
        paginationData: PaginationData?,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        // The validator requires recorded product-tile settings to be consumed on every path.
        val settingsToAssignOnNoResults = productTileGridSettings.consume().mapToSet { it.name }
        val components = listOf(
            NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                titleText = titleText,
                subTitleText = subTitleText,
                requestId = requestId,
                settingsToAssignOnNoResults = settingsToAssignOnNoResults,
                useHeaderCommunityComponent = searchPageSDUIComponentHelpers.shouldUseHeaderCommunityComponent(),
                sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
            ),
        )
        return buildEmptyPageResponse(
            components = components,
            pageNumber = pageNumber,
            filterKeys = filterKeys,
            isGridImmersionEnabled = isGridImmersionEnabled,
            paginationData = paginationData,
            requestId = requestId,
        )
    }

    private fun getMissionSearchResponse(
        searchPageFilteredComponents: SearchPageFilteredComponents,
        missionResults: List<MissionSearchResult>,
        requestId: String,
        sessionData: SessionData,
        requestInformation: RequestInformation,
        pageNumber: Long,
        isGridImmersionEnabled: Boolean,
        filterKeys: List<String>,
        dataFetchIdentifiers: DataFetchIdentifiers,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        val missionSummary = missionResults.first().missionSummary
        val basisQueries = missionResults.first().basisQueries
        val retailerToken = RetailerSessionData.fromSessionData(sessionData)?.retailerToken
        val subtitle = if (basisQueries.isEmpty()) {
            ""
        } else {
            val isMultiUser = retailerToken != null && isMultiUserRetailer(retailerToken)
            stringTranslator.get(
                if (isMultiUser) "layout.mission_search.subtitle.multi_user" else "layout.mission_search.subtitle",
                mapOf(
                    "count" to basisQueries.size,
                    "queries" to basisQueries.joinToString(", "),
                ),
            )
        }

        // Build above-filter header with mission summary and basis queries
        val headerComponent = searchPageSDUIComponentHelpers.buildAboveFilterSectionHeaderComponent(
            requestId = requestId,
            componentName = MISSION_SEARCH_HEADER_COMPONENT,
            titleText = missionSummary,
            subTitleText = subtitle,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )
        val aboveFilterBarLayoutComponents = listOf(headerComponent)

        // No retailer token means no scores to blend on.
        val allGridProducts = MissionProductBlender.blend(
            missionResults = missionResults,
            useCalibratedScores = retailerToken != null,
        )

        val missionToken = missionResults.firstOrNull()?.missionToken

        // Paginate merged results using page template size and offset, which accounts for a
        // first page whose size differs from the rest.
        val pageSize = searchPageFilteredComponents.pageTemplate.template.pageSize
        val startIndex = searchPageFilteredComponents.pageTemplate.offset
        val paginatedProducts = allGridProducts.drop(startIndex).take(pageSize)
        val pageCount = ceil(allGridProducts.size.toDouble() / pageSize).toLong()

        // Paged past the last page of results: render a mission-specific "No results for {mission}"
        // header instead of an empty grid. Guarded on pageNumber > 1 so a genuinely empty mission on
        // page 1 keeps its existing behavior.
        if (pageNumber > 1 && paginatedProducts.isEmpty()) {
            return getMissionNoResultsResponse(
                titleText = stringTranslator.get(
                    "layout.mission_search.no_results",
                    mapOf("mission" to missionSummary),
                ),
                subTitleText = "",
                pageNumber = pageNumber,
                filterKeys = filterKeys,
                requestId = requestId,
                isGridImmersionEnabled = isGridImmersionEnabled,
                paginationData = PaginationData(
                    pageNumber = pageNumber,
                    pageSize = pageSize.toLong(),
                    pageCount = pageCount,
                    totalResults = allGridProducts.size.toLong(),
                ),
            )
        }

        val combinedResponse = SearchProductsRpcSduiResponse(gridProducts = paginatedProducts.map { it.first })

        // Enrich products
        val context = SearchPageTileEnrichmentContext(
            retrievalAndRankingDebugInfo = null,
            sessionData = sessionData,
            pageNumber = pageNumber,
            requestInformation = requestInformation,
        )
        // Read inputType and filterKeys from the call site rather than from
        // searchPageFilteredComponents.queryProductsRequest, which the mission producer graph
        // leaves empty: ColorFilterKeys feeds SwatchAndOptionComputer's swatch selection, and
        // mainGridRenderingConfig drives badge allow-listing (DISCOVER_MISSION /
        // DISCOVER_MISSION_BESTSELLER_FOCUS) in RealAllowedBadgeTypeFetcher.
        val colorFilterKeys = filterKeys
            .filter { it.startsWith(SearchFilterKeys.COLOR_ATTRIBUTE_FILTER_KEY_PREFIX) }
        val enrichedProductsAndBrands = actionScoper.executeWithOverridingData(
            mapOf(
                seedMapEntry(Optional.of(ColorFilterKeys(colorFilterKeys))),
            ),
        ) {
            searchPageProductEnricher.enrichProducts(
                tileData = ProductSearchPageTileData(
                    searchProductsRpcSduiResponse = combinedResponse,
                    searchPageTileEnrichmentContext = context,
                    mainGridRenderingConfig = ProductSearchRenderingConfigResolver.resolve(
                        inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
                        filterKeys = filterKeys,
                    ),
                    verticalTilesCacheKey = missionToken?.let {
                        "mission:$it:${filterKeys.sorted().joinToString(",")}"
                    },
                    mainContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
                ),
                displayPage = ComponentDisplayPage.SEARCH_PAGE,
            )
        }

        // Signed-in only: the resultSetId join key is recorded per retailer.
        if (retailerToken != null) {
            // Mission search only renders the main grid (no irrelevance carousel, no brand search),
            // and that grid is always SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID — see the tile
            // builder below. Pin the container name to MISSION_SEARCH_CONTAINER_NAME so mission
            // impressions are uniformly labeled, regardless of the platform-specific containerName
            // the caller passed in.
            val productContainerDefinitions = mapOf(
                MISSION_SEARCH_CONTAINER_NAME to MISSIONS_GRID_CONTAINER_DEFINITION,
            )
            // Mirror standard search's logged pagination convention (QueryProductsRequestProducer)
            // so mission rows flow through identical CPI position normalization: logged-in web logs
            // 0-based (CPI adds 1 for web SEARCH), mobile app logs 1-based.
            val (loggedPageNumber, loggedIsOneBasedPageNumber) =
                if (sessionData.isLoggedIn && !requestInformation.isMobileApp) {
                    pageNumber - 1 to false
                } else {
                    pageNumber to true
                }
            val missionImpressionRequest = impressionsRecorder.storeImpressionRequest(
                request = MissionImpressionRequest(
                    missionRequestId = requestId,
                    missionToken = missionToken.orEmpty(),
                    missionSummary = missionSummary,
                    queries = missionResults.map { it.query },
                    filterKeys = filterKeys,
                    pageNumber = loggedPageNumber,
                    isOneBasedPageNumber = loggedIsOneBasedPageNumber,
                    pageSize = pageSize,
                ),
                path = ProductSearchImpressionUtils.getEventPath(query = "mission/${missionToken.orEmpty()}"),
                requestId = requestId,
                // Mission search fans out to multiple parallel search responses, each of which may
                // carry its own cachedRequestId. There is no single cached value that applies to
                // the merged grid, so we omit it at the request level here; resultSetId (below)
                // takes its place as the join key for the merged grid, and the per-product
                // originatingDataFetchId on each ProductImpression preserves the per-response
                // provenance.
                cachedRequestId = null,
                resultSetId = computeResultSetId(requestId, missionResults.map { it.response }),
                componentContainerData = getAllComponentContainerData(
                    productContainerDefinitions = productContainerDefinitions.values.toSet(),
                    brandContainerDefinitions = setOf(),
                ),
                rootDataFetchId = requestId,
                serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
            )
            recordProductTileImpressions(
                impressionRequest = missionImpressionRequest,
                requestContainerName = MISSION_SEARCH_CONTAINER_NAME,
                enrichedProductsAndBrands = enrichedProductsAndBrands,
                containerNamesToDefinitions = productContainerDefinitions,
                originatingDataFetchIdByImpressionId = paginatedProducts.associate {
                    it.first.productCandidateId!! to it.second.originatingDataFetchId!!
                },
                originatingDataFetchV2IdByImpressionId = paginatedProducts
                    .map { (product, _) -> product }
                    .originatingDataFetchV2IdByImpressionId(),
                postSlottingCandidateSetIdByImpressionId = paginatedProducts
                    .mapNotNull { (product, response) ->
                        response.postSlottingCandidateSetId?.let { product.productCandidateId!! to it }
                    }
                    .toMap(),
            )
        }

        // Build product tile components
        val layoutSettings = productTileGridSettings.consume().mapToSet { it.name }
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val isImageCarouselEnabled = RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) }
            ?: false
        val productTileComponents = searchPageSDUIComponentHelpers.buildProductTileComponents(
            renderableTileAdaptor = searchPageSDUIComponentHelpers.getRenderableTileAdaptorOrNull(),
            leanProductTiles = enrichedProductsAndBrands
                .leanProductTileByContainer[ContainerName.MAIN_SEARCH].orEmpty(),
            brandsByToken = enrichedProductsAndBrands
                .brandByContainer[ContainerName.MAIN_SEARCH].orEmpty(),
            numTilesRequiredForInteractivity = searchPageSDUIComponentHelpers.getNumTilesRequiredForInteractivity(
                requestInformation = requestInformation,
                isBrandSearchPresent = false,
            ),
            settingsToAssignOnFirstProductView = layoutSettings,
            requestId = requestId,
            urlFactory = urlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
            startIndex = 0,
            isFirstPage = pageNumber == 1L,
            isImageCarouselEnabled = isImageCarouselEnabled,
        )

        // Compute layout config from template
        val pageTemplate = searchPageFilteredComponents.pageTemplate.template
        val pageLayoutConfig = pageTemplate.getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = aboveFilterBarLayoutComponents,
            components = productTileComponents,
        )

        return GetSearchPageSDUIFilteredComponentsResponse(
            showFilters = missionResults.isNotEmpty() || filterKeys.isNotEmpty(),
            aboveFilterBarLayoutComponents = buildAboveFilterBarLayoutComponents(
                components = aboveFilterBarLayoutComponents,
                isGridImmersionEnabled = isGridImmersionEnabled,
                responsiveComponentLayoutConfigs = pageLayoutConfig.aboveFilterLayoutConfig,
            ),
            paginationData = PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize.toLong(),
                pageCount = pageCount,
                totalResults = allGridProducts.size.toLong(),
            ),
            layoutComponents = buildGridLayoutComponents(
                components = productTileComponents,
                isGridImmersionEnabled = isGridImmersionEnabled,
                responsiveComponentLayoutConfigs = pageLayoutConfig.layoutConfig,
                useAtcDesktopRowSpacing = searchPageSDUIComponentHelpers.isSearchWebAtcButtonEnabled(),
            ),
            productTokens = paginatedProducts.mapNotNull { it.first.token },
            requestId = requestId,
            retrievalDebugInfoQueries = listOf(),
        )
    }

    private fun getBrandSearchComponentsAndRecordImpressions(
        containerName: String?,
        requestInformation: RequestInformation,
        requestId: String,
        settingsToAssignOnResultsView: SettingsToAssignOnResultsView,
        response: SearchBrandsProductAwareResponse,
        isBrandSearchPresent: Boolean,
        impressionRequest: ImpressionsRecorder.RecordedImpressionRequest?,
        isGridImmersionEnabled: Boolean,
        container: BrandContainerDefinition?,
    ): List<Component> {
        val brandTiles = tileService.fetchBrandTilesWithoutImpressionRecording(
            brandTokens = response.brandTokens,
            containerStyle = if (isGridImmersionEnabled) {
                BrandTile.ContainerStyle.IMMERSIVE
            } else {
                BrandTile.ContainerStyle.DEFAULT
            },
            displayPage = ComponentDisplayPage.SEARCH_PAGE,
        )

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        // Build the full brand tile components and prepend the mobile brand search header component
        val headerComponent = searchPageSDUIComponentHelpers.buildMobileBrandSearchHeaderComponent(
            requestId = requestId,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )

        val brandTileComponents = searchPageSDUIComponentHelpers.buildBrandTileComponents(
            brandTiles = brandTiles,
            numTilesRequiredForInteractivity = searchPageSDUIComponentHelpers.getNumTilesRequiredForInteractivity(
                requestInformation,
                isBrandSearchPresent = isBrandSearchPresent,
            ),
            settingsToAssignOnFirstBrandView = settingsToAssignOnResultsView.settingsToAssignOnMainGridView,
            requestId = requestId,
            urlFactory = urlFactory,
            navigationResolver = sduiNavigationLinkResolver,
        )

        // Record brand impressions
        impressionsRecorder.recordBrandTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = containerName,
            brandTiles = brandTiles,
            brandSurfaceContainer = container?.brandSurfaceContainer,
            brandContainerVariant = container?.brandContainerVariant,
        )

        return listOf(headerComponent) + brandTileComponents
    }

    private fun createFilterablePaginatedSection(
        requestId: String,
        sessionData: SessionData?,
        sectionPosition: Int = 1,
    ): Section {
        // Check if grid immersion experiment is enabled to determine padding
        val isGridImmersionEnabled = sessionData?.let { data ->
            RetailerSessionData.fromSessionData(data)?.let { retailerSessionData ->
                settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
            }
        } ?: false

        return Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
                sectionPosition = sectionPosition,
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
                interPageSpacing = ProductListingGridStyleResolver.rowSpacing(isGridImmersionEnabled),
                filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(
                    loggingData = ComponentLoggingData(
                        componentType = FILTER_BAR_COMPONENT_CLASS_NAME,
                        requestId = requestId,
                        componentName = "FILTER_BAR_COMPONENT",
                        componentContainerDefinition = null, // Doesn't contain product or brand tiles
                    ),
                    filterBarMode = scrollAwayFilterBarModeResolver.resolve(sessionData),
                ),
            ),
        )
    }

    private fun buildAboveFilterBarLayoutComponents(
        components: List<Component>,
        isGridImmersionEnabled: Boolean,
        responsiveComponentLayoutConfigs: ResponsiveComponentLayoutConfigs?,
    ): LayoutComponents? {
        val layoutConfig = responsiveComponentLayoutConfigs ?: return null

        return LayoutComponents(
            components = components,
            layout = SDUISectionFactory.createFlowLayout(
                columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled),
                rowSpacing = ResponsiveSpacing.none,
                responsiveComponentLayoutConfigs = layoutConfig,
            ),
        )
    }

    private fun buildGridLayoutComponents(
        components: List<Component>,
        isGridImmersionEnabled: Boolean,
        responsiveComponentLayoutConfigs: ResponsiveComponentLayoutConfigs,
        useAtcDesktopRowSpacing: Boolean = false,
    ): LayoutComponents = LayoutComponents(
        components = components,
        layout = SDUISectionFactory.createFlowLayout(
            columnSpacing = ProductListingGridStyleResolver.columnSpacing(isGridImmersionEnabled),
            rowSpacing = ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                desktopAndAbove = if (useAtcDesktopRowSpacing) Spacing.L else null,
            ),
            responsiveComponentLayoutConfigs = responsiveComponentLayoutConfigs,
        ),
    )

    private fun getNoResultResponse(
        pageNumber: Long,
        query: String,
        filterKeys: List<String>,
        brandOffFaireQueryRewritingResponse: BrandOffFaireQueryRewritingResponse? = null,
        requestId: String,
        settingsToAssignOnNoResults: Set<String>,
        isGridImmersionEnabled: Boolean,
        requestInformation: RequestInformation?,
        retailerToken: Token<RETAILER>?,
        resultType: SearchPageResultType,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        LayoutSDUISearchPageNoResultsMetric.increment(requestInformation)

        val clientType = when {
            requestInformation?.isIosApp == true -> "ios"
            requestInformation?.isAndroidApp == true -> "android"
            else -> "web"
        }
        logger.warn(
            "Search page returned no results",
            mapOf(
                "query" to query,
                "filterKeys" to filterKeys,
                "pageNumber" to pageNumber,
                "requestId" to requestId,
                "clientType" to clientType,
                "retailerToken" to retailerToken?.id,
                "resultType" to resultType.name,
                "appVersion" to requestInformation?.appVersion,
                "userAgent" to requestInformation?.userAgent?.value,
            ).filterNotNullValues(),
        )
        val components =
            listOfNotNull(
                getBrandsOffFaireHeaderComponent(
                    brandOffFaireQueryRewritingResponse = brandOffFaireQueryRewritingResponse,
                    urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true),
                    requestId = requestId,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                ),
                searchPageSDUIComponentHelpers.buildNoResultsHeaderComponent(
                    query = query,
                    filterKeys = filterKeys,
                    requestId = requestId,
                    settingsToAssignOnNoResults = settingsToAssignOnNoResults,
                ),
            )

        return buildEmptyPageResponse(
            components = components,
            pageNumber = pageNumber,
            filterKeys = filterKeys,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )
    }

    private fun buildEmptyPageResponse(
        components: List<Component>,
        pageNumber: Long,
        filterKeys: List<String>,
        isGridImmersionEnabled: Boolean,
        paginationData: PaginationData? = null,
        requestId: String? = null,
    ): GetSearchPageSDUIFilteredComponentsResponse {
        val layoutConfig = pageTemplateSelector.getEmptyTemplate(pageNumber.toInt()).getFPSLayoutConfig(
            aboveFilterBarLayoutComponents = null,
            components = components,
        ).layoutConfig
        return GetSearchPageSDUIFilteredComponentsResponse(
            showFilters = filterKeys.isNotEmpty(),
            layoutComponents = buildGridLayoutComponents(
                components = components,
                isGridImmersionEnabled = isGridImmersionEnabled,
                responsiveComponentLayoutConfigs = layoutConfig,
            ),
            paginationData = paginationData,
            requestId = requestId,
        )
    }

    private data class BrandSearchCandidate(
        val brandToken: Token<BRAND>,
        val suggestedBrandInfo: LeanProductTile.Brand,
        val brandName: String,
        val brandImageUrl: String,
        val brand: LayoutBrand,
        val leanProductTiles: List<LeanProductTile>,
    )

    private fun resolveBrandSearchCandidate(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
    ): BrandSearchCandidate? {
        val suggestedBrand = brandsByToken.entries.singleOrNull() ?: return null
        if (leanProductTiles.isEmpty()) return null

        val brandToken = suggestedBrand.key
        val suggestedBrandInfo = suggestedBrand.value
        val brandName = suggestedBrandInfo.name ?: return null
        val brandImageUrl = suggestedBrandInfo.profileImage?.url ?: return null
        val brand = wireCache.getBrandsByTokens(setOf(brandToken)).values.singleOrNull() ?: return null

        return BrandSearchCandidate(
            brandToken = brandToken,
            suggestedBrandInfo = suggestedBrandInfo,
            brandName = brandName,
            brandImageUrl = brandImageUrl,
            brand = brand,
            leanProductTiles = leanProductTiles,
        )
    }

    // bases on https://www.notion.so/faire/SDUI-RSC-Driven-Search-Page-on-Web-15a2efb5c25a800e850ef01d77842ea3?pvs=4#1a02efb5c25a809c8b29ea535f17eb6a
    private fun getBrandSearchComponents(
        query: String,
        retailerToken: Token<RETAILER>,
        candidate: BrandSearchCandidate,
        urlFactory: UrlFactory,
        requestId: String,
        settingsToAssignOnBrandProductView: Set<String>,
        isGridImmersionEnabled: Boolean,
        showMoreResultsHeader: Boolean = true,
    ): List<Component> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())

        val navigateAction = NavigateAction(
            link = sduiNavigationLinkResolver.resolveLink(
                // Normally the brand page. Carries a temporary hardcoded collection override for one
                // distributor — see [BrandSearchDestinationResolver], which is meant to be deleted.
                httpUrl = BrandSearchDestinationResolver.resolveBrandSearchDestination(
                    brandToken = candidate.brandToken,
                    query = query,
                    urlFactory = urlFactory,
                    isCollectionLinkEnabled = {
                        retailerSessionData != null && settings.get(
                            retailerSessionData,
                            ENABLE_BRAND_SEARCH_CAROUSEL_COLLECTION_LINK_260910,
                        )
                    },
                ),
            ),
        )

        val retailer = wireCache.getRetailer(retailerToken)
        val insiderMessage = retailer?.toInsiderFreeShippingCheckerRetailer()?.let { insiderBenefitServiceRetailer ->
            insiderMembershipMessageFetcher.getInsiderMessage(
                insiderBenefitsServiceRetailer = insiderBenefitServiceRetailer,
                brandApplicableBenefits = coreInsiderBenefitService.getBenefitsByBrands(
                    retailer = insiderBenefitServiceRetailer,
                    brands = setOf(InsiderBenefitsFetcherBrand.fromBrand(candidate.brand)),
                )[candidate.brandToken],
            )
        }

        val distributorTagText = retailerSessionData?.let {
            settings.get(it, BRAND_SEARCH_CAROUSEL_TAGS)[candidate.brandToken.id]
        }

        val brandProductTiles = candidate.leanProductTiles.take(MAX_BRAND_SEARCH_TILES)

        val shouldAssignFaireSourceSharedMinimumExperiment = brandProductTiles.any { tile ->
            ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name in tile.settingsToAssignOnView
        }
        if (retailerSessionData != null && shouldAssignFaireSourceSharedMinimumExperiment) {
            settings.getAndRecordAssignment(retailerSessionData, ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112)
        }

        val brandHeader = searchPageSDUIBrandHeaderHelpers.buildBrandHeader(
            requestId = requestId,
            brandName = candidate.brandName,
            suggestedBrandInfo = candidate.suggestedBrandInfo,
            insiderMessage = insiderMessage,
            navigateAction = navigateAction,
            brandImageUrl = candidate.brandImageUrl,
            brandToken = candidate.brandToken,
            productTokens = brandProductTiles.mapNotNull { it.product?.token?.toToken() },
            isTopShop = candidate.suggestedBrandInfo.isTopShop,
            isGridImmersionEnabled = isGridImmersionEnabled,
            distributorTagText = distributorTagText,
        )

        val perViewportTiles = searchPageSDUIComponentHelpers.buildPerViewportTiles(
            leanProductTiles = brandProductTiles,
            suggestedBrandInfo = candidate.suggestedBrandInfo,
            settingsToAssignOnFirstProductView = settingsToAssignOnBrandProductView,
            requestId = requestId,
            urlFactory = urlFactory,
        )

        val mobileShowAllButton = searchPageSDUIBrandHeaderHelpers.buildMobileShowAllButton(
            suggestedBrandCtaText = suggestedBrandCTATextFormatter.getFormattedCtaText(candidate.brand.activeProductsCount),
            brandToken = candidate.brandToken,
            navigateAction = navigateAction,
            requestId = requestId,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )

        val divider = searchPageSDUIComponentHelpers.buildBrandSearchDividerComponent(requestId)

        val moreResultHeader = if (showMoreResultsHeader) {
            listOf(
                searchPageSDUIComponentHelpers.buildAboveFilterSectionHeaderComponent(
                    requestId = requestId,
                    componentName = SEARCH_BRAND_COMPONENT_GENERAL_PREFIX,
                    titleText = stringTranslator.get("layout.server_driven_ui.brand_search.more_results.text"),
                    isGridImmersionEnabled = isGridImmersionEnabled,
                ),
            )
        } else {
            listOf()
        }

        return brandHeader + perViewportTiles + listOf(mobileShowAllButton, divider) + moreResultHeader
    }

    private fun getIrrelevantProductCarouselComponents(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        organicRelevanceClassification: OrganicRelevanceClassification?,
        sessionData: SessionData,
        query: String,
        requestId: String,
        rowIndex: Int?,
        dividerViewportsByName: Map<String, List<WebClientSize>>,
        queryCorrection: QueryCorrection?,
        isGridImmersionEnabled: Boolean,
        useIrrelevanceCarouselTreatmentStyling: Boolean,
        hideFindSimilarOnTreatmentCarousels: Boolean,
        carouselImpressionEvent: SearchCarouselImpressionEvent?,
        postSlottingCandidateSetId: String?,
    ): List<Component> {
        val retailerSessionData by lazy { RetailerSessionData.fromSessionData(sessionData) }
        if (organicRelevanceClassification == null ||
            leanProductTiles.toList().isEmpty() ||
            retailerSessionData == null ||
            rowIndex == null ||
            rowIndex < 0
        ) {
            return listOf()
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        fun divider(position: String, name: String): Component? = dividerViewportsByName[name]?.let { viewports ->
            searchPageSDUIComponentHelpers.buildCarouselHorizontalLineComponent(
                position = position,
                requestId = requestId,
                componentName = IRRELEVANCE_CAROUSEL_COMPONENT_NAME,
                viewports = viewports,
                useTreatmentSpacing = useIrrelevanceCarouselTreatmentStyling,
            )
        }
        val components = mutableListOf<Component>()

        components += listOfNotNull(divider(TOP, SEARCH_IRRELEVANCE_CAROUSEL_LINE_TOP))
        components.add(
            searchPageSDUIComponentHelpers.buildIrrelevantProductCarouselComponent(
                leanProductTiles = leanProductTiles,
                brandsByToken = brandsByToken,
                urlFactory = urlFactory,
                requestId = requestId,
                useTreatmentStyling = useIrrelevanceCarouselTreatmentStyling,
                hideFindSimilarActions = hideFindSimilarOnTreatmentCarousels,
                carouselImpressionEvent = carouselImpressionEvent,
                postSlottingCandidateSetId = postSlottingCandidateSetId,
            ),
        )

        components += listOfNotNull(divider(BOTTOM, SEARCH_IRRELEVANCE_CAROUSEL_LINE_BOTTOM))

        if (!useIrrelevanceCarouselTreatmentStyling) {
            components.add(
                searchPageSDUIComponentHelpers.buildContinuedProductGridTitleComponent(
                    requestId = requestId,
                    componentName = SEARCH_PRODUCT_IRRELEVANT_RESULTS_HEADER_COMPONENT,
                    text = stringTranslator.get(
                        "layout.server_driven_ui.search_product_grid_after_irrelevant_products_carousel.title",
                        queryCorrection?.query ?: query,
                    ),
                    isGridImmersionEnabled = isGridImmersionEnabled,
                ),
            )
        }

        return components
    }

    /**
     * Filters out desktop-only components when the request is from a mobile app.
     * This centralizes viewport-specific component filtering logic.
     *
     * A component is considered desktop-only if it has viewports specified AND
     * those viewports contain ONLY desktop sizes (DESKTOP and/or XLARGE_DESKTOP)
     * with no mobile or tablet viewports.
     */
    private fun finalizeViewportComponents(
        components: List<Component>,
        isMobileApp: Boolean,
    ): List<Component> {
        if (!isMobileApp) {
            return components
        }

        return components.filter { component ->
            val viewports = component.viewports
            // Keep component if:
            // 1. No viewports specified (applies to all), OR
            // 2. Has at least one mobile or tablet viewport
            viewports.isEmpty() ||
                viewports.any { viewport ->
                    viewport == WebClientSize.MOBILE || viewport == WebClientSize.TABLET
                }
        }
    }

    private fun getPrimarySectionComponents(
        pageData: ProductSearchSduiResponseData,
        enrichedProductsAndBrands: EnrichedDataByContainer,
        sessionData: SessionData,
        query: String,
        requestId: String,
        requestInformation: RequestInformation,
        settingsToAssignOnResultsView: SettingsToAssignOnResultsView,
        queryCorrection: QueryCorrection?,
        carouselRowIndex: Int?,
        dividerViewportsByName: Map<String, List<WebClientSize>>,
        isBrandSearchPresent: Boolean,
        isGridImmersionEnabled: Boolean,
        isFirstPage: Boolean,
        isImageCarouselEnabled: Boolean,
        useIrrelevanceCarouselTreatmentStyling: Boolean,
        hideFindSimilarOnTreatmentCarousels: Boolean,
        carouselImpressionEvents: Map<ContainerName, SearchCarouselImpressionEvent>,
        gridEndRefinementCards: List<SearchRefinementCardsProducer.RefinementCard>,
        eligibleForGridEndRefinement: Boolean,
        productTileStartIndex: Int = 0,
    ): List<Component> {
        return if (pageData.isMainGridEmpty) {
            listOf()
        } else {
            val irrelevantProductCarouselComponents = getIrrelevantProductCarouselComponents(
                leanProductTiles = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.IRRELEVANT_CAROUSEL].orEmpty(),
                brandsByToken = enrichedProductsAndBrands.brandByContainer[ContainerName.IRRELEVANT_CAROUSEL].orEmpty(),
                organicRelevanceClassification = pageData.organicRelevanceClassification,
                sessionData = sessionData,
                query = query,
                requestId = requestId,
                rowIndex = carouselRowIndex,
                dividerViewportsByName = dividerViewportsByName,
                queryCorrection = queryCorrection,
                isGridImmersionEnabled = isGridImmersionEnabled,
                useIrrelevanceCarouselTreatmentStyling = useIrrelevanceCarouselTreatmentStyling,
                hideFindSimilarOnTreatmentCarousels = hideFindSimilarOnTreatmentCarousels,
                carouselImpressionEvent = carouselImpressionEvents[ContainerName.IRRELEVANT_CAROUSEL],
                postSlottingCandidateSetId = pageData.postSlottingCandidateSetId,
            )

            val numTilesRequiredForInteractivity = searchPageSDUIComponentHelpers.getNumTilesRequiredForInteractivity(
                requestInformation = requestInformation,
                isBrandSearchPresent = isBrandSearchPresent,
            )
            val mainGridSettings = settingsToAssignOnResultsView.settingsToAssignOnMainGridView

            val topPicksSection = getTopPicksComponents(
                leanProductTiles = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.TOP_PICKS].orEmpty(),
                brandsByToken = enrichedProductsAndBrands.brandByContainer[ContainerName.TOP_PICKS].orEmpty(),
                requestId = requestId,
                isGridImmersionEnabled = isGridImmersionEnabled,
                isImageCarouselEnabled = isImageCarouselEnabled,
                treatment = ProductSearchFirstPageResolver.SectionTreatment(
                    isFirstPage = isFirstPage,
                    numTilesRequiredForInteractivity = numTilesRequiredForInteractivity,
                    settingsToAssignOnFirstProductView = mainGridSettings,
                ),
            )

            val productTileComponents = getProductTileComponents(
                leanProductsByContainer = enrichedProductsAndBrands.leanProductTileByContainer,
                brandsByContainer = enrichedProductsAndBrands.brandByContainer,
                requestId = requestId,
                requestInformation = requestInformation,
                isImageCarouselEnabled = isImageCarouselEnabled,
                treatment = ProductSearchFirstPageResolver.resolve(
                    isFirstPage = isFirstPage,
                    numTilesRequiredForInteractivity = numTilesRequiredForInteractivity,
                    settingsToAssignOnFirstProductView = mainGridSettings,
                    precedingTileCount = topPicksSection.tileCount,
                ),
                productTileStartIndex = productTileStartIndex,
            )

            topPicksSection.components +
                irrelevantProductCarouselComponents +
                productTileComponents +
                listOfNotNull(
                    buildGridEndRefinementCardsXPAssignmentSpacer(
                        requestId = requestId,
                        includeAssignment = eligibleForGridEndRefinement,
                    ),
                ) +
                getGridEndRefinementCardsComponents(
                    refinementCards = gridEndRefinementCards,
                    query = query,
                    requestId = requestId,
                    isGridImmersionEnabled = isGridImmersionEnabled,
                    dividerViewportsByName = dividerViewportsByName,
                )
        }
    }

    /**
     * Exposure is recorded on view of the grid-end section so retailers who never scroll this far
     * are not assigned. Fires for both arms whenever refinement-eligible, even when this arm gets
     * no grid-end cards.
     */
    private fun buildGridEndRefinementCardsXPAssignmentSpacer(
        requestId: String?,
        includeAssignment: Boolean,
    ): Component? {
        if (!includeAssignment) return null
        return SDUISpacerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            spacingSpec = SDUISpacerComponentFactory.SpacingSpec.InvisibleSpacing,
            onView = listOf(
                Action(
                    assignSetting = AssignSettingAction(
                        settingName = LayoutServiceSetting.SEARCH_GRID_END_REFINEMENT_CARDS_260820.name,
                    ),
                ),
            ),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = SEARCH_GRID_END_REFINEMENT_CARDS_ASSIGNMENT_SPACER,
                requestId = requestId,
                requiredForPageLoadAnalytics = false,
                componentContainerData = null,
                componentInstanceIdentifier = null,
            ),
        )
    }

    /**
     * Appended after the last tile row, landing above pagination on desktop and mid-grid on mobile.
     * Page 1 only, since refinement eligibility yields no cards for later pages.
     */
    private fun getGridEndRefinementCardsComponents(
        refinementCards: List<SearchRefinementCardsProducer.RefinementCard>,
        query: String,
        requestId: String,
        isGridImmersionEnabled: Boolean,
        dividerViewportsByName: Map<String, List<WebClientSize>>,
    ): List<Component> {
        if (refinementCards.isEmpty()) return listOf()
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        fun divider(position: String, name: String): Component? = name.takeIf { it in dividerViewportsByName }?.let {
            searchPageSDUIComponentHelpers.buildGridEndRefinementCardsDividerComponent(position = position, requestId = requestId)
        }
        val topDivider = divider(TOP, SEARCH_GRID_END_REFINEMENT_CARDS_LINE_TOP)
        val bottomDivider = divider(BOTTOM, SEARCH_GRID_END_REFINEMENT_CARDS_LINE_BOTTOM)
        val isFramedByDividers = topDivider != null || bottomDivider != null
        return listOfNotNull(
            topDivider,
            searchPageSDUIComponentHelpers.buildGridEndRefinementCardsTitleComponentMobileOnly(
                requestId = requestId,
                isGridImmersionEnabled = isGridImmersionEnabled,
            ),
            searchPageSDUIComponentHelpers.buildGridEndRefinementCardsTitleComponentTabletAbove(
                requestId = requestId,
                isGridImmersionEnabled = isGridImmersionEnabled,
                isFramedByDividers = isFramedByDividers,
            ),
            searchPageSDUIComponentHelpers.buildGridEndRefinementCardsCarouselComponent(
                refinementCards = refinementCards,
                urlFactory = urlFactory,
                requestId = requestId,
                query = query,
                isFramedByDividers = isFramedByDividers,
            ),
            bottomDivider,
        )
    }

    private fun ProductSearchSduiResponseData.isClassicIrrelevanceCarouselTreatment(sessionData: SessionData): Boolean {
        if (irrelevantProducts.isEmpty()) return false

        return RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922) }
            ?: false
    }

    private fun getProductTileComponents(
        leanProductsByContainer: Map<ContainerName, List<LeanProductTile>>,
        brandsByContainer: Map<ContainerName, Map<Token<BRAND>, LeanProductTile.Brand>>,
        requestId: String,
        requestInformation: RequestInformation,
        isImageCarouselEnabled: Boolean,
        treatment: ProductSearchFirstPageResolver.SectionTreatment,
        productTileStartIndex: Int = 0,
    ): List<Component> {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        val mainSearchTiles = leanProductsByContainer[ContainerName.MAIN_SEARCH].orEmpty()
        val mainSearchBrands = brandsByContainer[ContainerName.MAIN_SEARCH].orEmpty()

        val productTileComponents = searchPageSDUIComponentHelpers.buildProductTileComponents(
            renderableTileAdaptor = searchPageSDUIComponentHelpers.getRenderableTileAdaptorOrNull(),
            leanProductTiles = mainSearchTiles,
            brandsByToken = mainSearchBrands,
            numTilesRequiredForInteractivity = treatment.numTilesRequiredForInteractivity,
            settingsToAssignOnFirstProductView = treatment.settingsToAssignOnFirstProductView,
            requestId = requestId,
            urlFactory = urlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = productTileStartIndex,
            isFirstPage = treatment.isFirstPage,
            isImageCarouselEnabled = isImageCarouselEnabled,
        )
        val result = productTileComponents
        if (result.size != mainSearchTiles.size) {
            LayoutSDUISearchPageMetric.increment(
                formatErrorStage = LayoutSDUISearchPageMetric.FormatErrorStage.TILE_CONVERSION,
                requestInformation = requestInformation,
            )
        }
        return result
    }

    private fun getTopPicksComponents(
        leanProductTiles: List<LeanProductTile>,
        brandsByToken: Map<Token<BRAND>, LeanProductTile.Brand>,
        requestId: String,
        isGridImmersionEnabled: Boolean,
        isImageCarouselEnabled: Boolean,
        treatment: ProductSearchFirstPageResolver.SectionTreatment,
    ): TopPicksSection {
        if (leanProductTiles.isEmpty()) return TopPicksSection.EMPTY

        val tileComponents = searchPageSDUIComponentHelpers.buildProductTileComponents(
            renderableTileAdaptor = searchPageSDUIComponentHelpers.getRenderableTileAdaptorOrNull(),
            leanProductTiles = leanProductTiles,
            brandsByToken = brandsByToken,
            numTilesRequiredForInteractivity = treatment.numTilesRequiredForInteractivity,
            settingsToAssignOnFirstProductView = treatment.settingsToAssignOnFirstProductView,
            requestId = requestId,
            urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true),
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS,
            componentName = TOP_PICKS_TILE_COMPONENT_NAME,
            startIndex = 0,
            isFirstPage = treatment.isFirstPage,
            isImageCarouselEnabled = isImageCarouselEnabled,
        )
        if (tileComponents.isEmpty()) return TopPicksSection.EMPTY

        val components = listOf(
            searchPageSDUIComponentHelpers.buildContinuedProductGridTitleComponent(
                requestId = requestId,
                componentName = TOP_PICKS_HEADER_COMPONENT,
                text = stringTranslator.get("layout.server_driven_ui.top_picks.header.text"),
                isGridImmersionEnabled = isGridImmersionEnabled,
            ),
        ) + tileComponents + searchPageSDUIComponentHelpers.buildContinuedProductGridTitleComponent(
            requestId = requestId,
            componentName = TOP_PICKS_ALL_RESULTS_HEADER_COMPONENT,
            text = stringTranslator.get("layout.server_driven_ui.top_picks.all_results.text"),
            isGridImmersionEnabled = isGridImmersionEnabled,
        )
        return TopPicksSection(components = components, tileCount = tileComponents.size)
    }

    private fun getMainProductContainerDefinition(requestContainerName: String?): ProductContainerDefinition {
        // Main component is the product search grid
        return ComponentContainerDefinitionConverter.getComponentContainerDefinition(
            requestContainerName ?: DEFAULT_CONTAINER_NAME,
        )?.productContainerDefinition ?: ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
    }

    private fun getProductContainerNamesAndDefinitions(requestContainerName: String?): Map<String, ProductContainerDefinition> {
        val mainContainerName = requestContainerName ?: DEFAULT_CONTAINER_NAME
        val mainComponentContainerDefinition = getMainProductContainerDefinition(requestContainerName)
        val irrelevantCarouselComponentContainerDefinition = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(IRRELEVANCE_CAROUSEL_CONTAINER_NAME)
            ?.productContainerDefinition
        val brandSearchComponentContainerDefinition = ComponentContainerDefinitionConverter
            .getComponentContainerDefinition(BRAND_SEARCH_CONTAINER_NAME)
            ?.productContainerDefinition
        return mapOf(
            mainContainerName to mainComponentContainerDefinition,
            IRRELEVANCE_CAROUSEL_CONTAINER_NAME to irrelevantCarouselComponentContainerDefinition,
            BRAND_SEARCH_CONTAINER_NAME to brandSearchComponentContainerDefinition,
        ).filterNotNullValues()
    }

    // There's only 1 relevant brand container currently
    private fun getBrandContainerDefinition(requestContainerName: String?): BrandContainerDefinition {
        val mainContainerName = requestContainerName ?: DEFAULT_CONTAINER_NAME
        // Main component is the product search grid
        return ComponentContainerDefinitionConverter.getComponentContainerDefinition(
            mainContainerName,
        )?.brandContainerDefinition ?: BrandContainerDefinition(
            brandSurfaceContainer = BrandSurfaceContainer.SEARCH_BRAND_RESULTS_PRIMARY_RESULTS,
            brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
        )
    }

    private fun getAllComponentContainerData(
        productContainerDefinitions: Set<ProductContainerDefinition>,
        brandContainerDefinitions: Set<BrandContainerDefinition>,
    ): List<ComponentContainerData> {
        return productContainerDefinitions.map { container ->
            ComponentContainerData.forProduct(
                productSurfaceContainer = container.productSurfaceContainer,
                productContainerVariant = container.productContainerVariant,
            )
        } + brandContainerDefinitions.map { container ->
            ComponentContainerData.forBrand(
                brandSurfaceContainer = container.brandSurfaceContainer,
                brandContainerVariant = container.brandContainerVariant,
            )
        }
    }

    /**
     * Computes the [ImpressionRequest.resultSetId] / [ProductImpression.resultSetId] for the merged
     * main grid by hashing the per-call [SearchProductsRpcSduiResponse.originatingDataFetchId] from
     * each contributing search response. Each value identifies a single search service hop (cache
     * miss: this RPC's `serviceDataFetchId`; cache hit: the originating miss's `serviceDataFetchId`),
     * so the hash uniquely identifies the merged result set even under fan-out.
     */
    private fun computeResultSetId(requestId: String, responses: List<SearchProductsRpcSduiResponse>): String {
        // TODO(felix): remove the cachedRequestId ?: requestId fallback here - this is only necessary during rollout
        return resultSetIdHasher.hash(
            responses.map { response ->
                response.originatingDataFetchId
                    ?: response.cachedRequestId
                    ?: requestId
            },
        )
    }

    private fun storeProductSearchImpressionRequest(
        sessionData: SessionData,
        searchPageFilteredComponents: SearchPageFilteredComponents,
        pageData: ProductSearchSduiResponseData,
        dataFetchIdentifiers: DataFetchIdentifiers,
        containerName: String?,
    ): ImpressionsRecorder.RecordedImpressionRequest? {
        val productContainerDefinitions = getProductContainerNamesAndDefinitions(containerName)
        return impressionsRecorder.storeImpressionRequest(
            request = QueryProductsRequestData.fromProto(
                proto = searchPageFilteredComponents.queryProductsRequest,
                sessionData = sessionData,
            ),
            path = ProductSearchImpressionUtils.getEventPath(searchPageFilteredComponents.queryProductsRequest.query),
            requestId = searchPageFilteredComponents.requestId,
            cachedRequestId = pageData.cachedRequestId,
            resultSetId = resultSetIdHasher.hashForRequest(
                requestId = searchPageFilteredComponents.requestId,
                originatingDataFetchId = pageData.originatingDataFetchId,
                cachedRequestId = pageData.cachedRequestId,
            ),
            componentContainerData = getAllComponentContainerData(
                productContainerDefinitions = productContainerDefinitions.values.toSet() +
                    listOfNotNull(TOP_PICKS_CONTAINER_DEFINITION.takeIf { pageData.topPicksProducts.isNotEmpty() }),
                brandContainerDefinitions = setOf(),
            ),
            rootDataFetchId = searchPageFilteredComponents.requestId,
            serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
        )
    }

    private fun recordProductTileImpressions(
        impressionRequest: ImpressionsRecorder.RecordedImpressionRequest?,
        requestContainerName: String?,
        enrichedProductsAndBrands: EnrichedDataByContainer,
        containerNamesToDefinitions: Map<String, ProductContainerDefinition>,
        renderedCarouselContainers: Set<ContainerName> = ALL_SEARCH_CAROUSEL_CONTAINERS,
        originatingDataFetchIdByImpressionId: Map<String, String> = mapOf(),
        originatingDataFetchV2IdByImpressionId: Map<String, String> = mapOf(),
        postSlottingCandidateSetIdByImpressionId: Map<String, String> = mapOf(),
        productTileStartIndex: Int = 0,
    ) {
        val mainContainerName = requestContainerName ?: DEFAULT_CONTAINER_NAME
        val mainContainer = containerNamesToDefinitions[mainContainerName]
        val mainTiles = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.MAIN_SEARCH].orEmpty()
        val overridePositionsByImpressionId = mainTiles.mapIndexedNotNull { index, tile ->
            tile.product?.impressionId?.let { impressionId ->
                impressionId to productTileStartIndex + index + 1
            }
        }.toMap()
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            // TODO(FD-299250): Probably stop logging container name on backend impressions,
            // OR log the container names from tiles.
            // The requestContainerName is not accurate since every platform is sending different container name
            // eg. Android app is sending "android_search_results_grid"
            // For now, we just log the container name if it's provided, otherwise use the default one.
            // CPI joins and uses FE view port impressions anyway.
            containerName = requestContainerName ?: DEFAULT_CONTAINER_NAME,
            tiles = mainTiles,
            brandsByToken = enrichedProductsAndBrands.brandByContainer[ContainerName.MAIN_SEARCH].orEmpty().mapKeys { it.key.id },
            productSurfaceContainer = mainContainer?.productSurfaceContainer,
            productContainerVariant = mainContainer?.productContainerVariant,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = originatingDataFetchV2IdByImpressionId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
            overridePositionsByImpressionId = overridePositionsByImpressionId,
        )

        recordRenderedCarouselProductTiles(
            impressionRequest = impressionRequest,
            enrichedProductsAndBrands = enrichedProductsAndBrands,
            containerName = IRRELEVANCE_CAROUSEL_CONTAINER_NAME,
            dataContainerName = ContainerName.IRRELEVANT_CAROUSEL,
            containerDefinition = containerNamesToDefinitions[IRRELEVANCE_CAROUSEL_CONTAINER_NAME],
            renderedCarouselContainers = renderedCarouselContainers,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = originatingDataFetchV2IdByImpressionId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = SEARCH_PAGE_TOP_PICKS_PRODUCTS_GRID,
            tiles = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.TOP_PICKS].orEmpty(),
            brandsByToken = enrichedProductsAndBrands.brandByContainer[ContainerName.TOP_PICKS].orEmpty().mapKeys { it.key.id },
            productSurfaceContainer = TOP_PICKS_CONTAINER_DEFINITION.productSurfaceContainer,
            productContainerVariant = TOP_PICKS_CONTAINER_DEFINITION.productContainerVariant,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = originatingDataFetchV2IdByImpressionId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )

        // brand search
        val brandSearchContainer = containerNamesToDefinitions[BRAND_SEARCH_CONTAINER_NAME]
        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = BRAND_SEARCH_CONTAINER_NAME,
            tiles = enrichedProductsAndBrands.leanProductTileByContainer[ContainerName.BRAND_SEARCH].orEmpty(),
            brandsByToken = enrichedProductsAndBrands.brandByContainer[ContainerName.BRAND_SEARCH].orEmpty().mapKeys { it.key.id },
            productSurfaceContainer = brandSearchContainer?.productSurfaceContainer,
            productContainerVariant = brandSearchContainer?.productContainerVariant,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = originatingDataFetchV2IdByImpressionId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )
    }

    private fun recordRenderedCarouselProductTiles(
        impressionRequest: ImpressionsRecorder.RecordedImpressionRequest?,
        enrichedProductsAndBrands: EnrichedDataByContainer,
        containerName: String,
        dataContainerName: ContainerName,
        containerDefinition: ProductContainerDefinition?,
        renderedCarouselContainers: Set<ContainerName>,
        originatingDataFetchIdByImpressionId: Map<String, String>,
        originatingDataFetchV2IdByImpressionId: Map<String, String>,
        postSlottingCandidateSetIdByImpressionId: Map<String, String>,
    ) {
        if (dataContainerName !in renderedCarouselContainers) return

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = containerName,
            tiles = enrichedProductsAndBrands.leanProductTileByContainer[dataContainerName].orEmpty(),
            brandsByToken = enrichedProductsAndBrands.brandByContainer[dataContainerName].orEmpty().mapKeys { it.key.id },
            productSurfaceContainer = containerDefinition?.productSurfaceContainer,
            productContainerVariant = containerDefinition?.productContainerVariant,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = originatingDataFetchV2IdByImpressionId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )
    }

    private fun getAboveFilterBarLayoutComponents(
        retailerToken: Token<RETAILER>,
        query: String,
        pageNumber: Long,
        requestId: String,
        brandSearchCandidate: BrandSearchCandidate?,
        settingsToAssignOnBrandProductView: Set<String>,
        brandOffFaireQueryRewritingResponse: BrandOffFaireQueryRewritingResponse?,
        queryCorrection: QueryCorrection?,
        isGridImmersionEnabled: Boolean,
        referrerType: SearchRequestReferrerType? = null,
        missionToken: String? = null,
    ): List<Component> {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

        // build sdui component for the brand search section on the search page
        val brandSearchComponents = brandSearchCandidate?.let { candidate ->
            getBrandSearchComponents(
                query = query,
                retailerToken = retailerToken,
                candidate = candidate,
                urlFactory = urlFactory,
                requestId = requestId,
                settingsToAssignOnBrandProductView = settingsToAssignOnBrandProductView,
                isGridImmersionEnabled = isGridImmersionEnabled,
                showMoreResultsHeader = true,
            )
        }.orEmpty()

        val brandsOffFaireHeaderComponent = getBrandsOffFaireHeaderComponent(
            brandOffFaireQueryRewritingResponse = brandOffFaireQueryRewritingResponse,
            urlFactory = urlFactory,
            requestId = requestId,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )

        val spellcheckComponents by lazy {
            getSpellcheckComponents(
                query = query,
                queryCorrection = queryCorrection,
                pageNumber = pageNumber,
                requestId = requestId,
                urlFactory = urlFactory,
                shouldShowBrandSearchComponent = brandSearchComponents.isNotEmpty(),
                isGridImmersionEnabled = isGridImmersionEnabled,
            )
        }

        val categoryRecommendationLinkComponent by lazy {
            getCategoryRecommendationLinkComponent(query, requestId, urlFactory)
        }

        val components = brandSearchComponents + when {
            brandsOffFaireHeaderComponent != null -> listOf(brandsOffFaireHeaderComponent)
            spellcheckComponents.isNotEmpty() && referrerType != SUGGESTIONS_SEARCH_REFINEMENT_TILES -> spellcheckComponents
            categoryRecommendationLinkComponent != null -> listOfNotNull(categoryRecommendationLinkComponent)
            else -> listOf()
        }

        val valuePropBannerComponents = if (missionToken != null ||
            actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        ) {
            listOf()
        } else {
            RetailerSessionData.fromSessionData(sessionDataProvider.get())?.let { retailerSessionData ->
                maybeBuildValuePropBannerComponents(
                    retailerSessionData = retailerSessionData,
                    query = query,
                    requestId = requestId,
                    isMobileApp = false,
                )
            } ?: listOf()
        }

        return valuePropBannerComponents + components
    }

    private fun getBrandsOffFaireHeaderComponent(
        brandOffFaireQueryRewritingResponse: BrandOffFaireQueryRewritingResponse?,
        urlFactory: UrlFactory,
        requestId: String,
        isGridImmersionEnabled: Boolean,
    ): Component? {
        if (brandOffFaireQueryRewritingResponse == null) return null

        return searchPageSDUIComponentHelpers.buildBrandsOffFaireHeaderComponent(
            escapeHatchPrefix = brandOffFaireQueryRewritingResponse.escapeHatchPrefix,
            rawQuery = brandOffFaireQueryRewritingResponse.rawQuery,
            urlFactory = urlFactory,
            requestId = requestId,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )
    }

    private fun getSpellcheckComponents(
        query: String,
        queryCorrection: QueryCorrection?,
        pageNumber: Long?,
        requestId: String,
        urlFactory: UrlFactory,
        shouldShowBrandSearchComponent: Boolean,
        isGridImmersionEnabled: Boolean,
    ): List<Component> {
        if (queryCorrection == null || pageNumber != 1L) return listOf()

        val spellCorrectedQuery = queryCorrection.query
        val escapeHatchPrefix = stringTranslator.queryCorrectionEscapeHatchPrefix()
        val escapeHatchHttpUrl = urlFactory.searchPageUrl(
            query = query,
            disableSpellCheck = true,
        )
        val useHeaderCommunityComponent = searchPageSDUIComponentHelpers.shouldUseHeaderCommunityComponent()

        if (!useHeaderCommunityComponent && shouldShowBrandSearchComponent) {
            val subheaderHeaderComponent = searchPageSDUIComponentHelpers.buildSpellcheckSubheaderComponent(
                query = query,
                spellCorrectedQuery = spellCorrectedQuery,
                requestId = requestId,
                escapeHatchPrefix = escapeHatchPrefix,
                httpUrl = escapeHatchHttpUrl,
                isGridImmersionEnabled = isGridImmersionEnabled,
                correctionSource = queryCorrection.source.name,
            )
            return listOf(subheaderHeaderComponent)
        }

        val headerComponentDesktopAndAbove = searchPageSDUIComponentHelpers.buildSpellcheckHeaderComponent(
            spellCorrectedQuery = spellCorrectedQuery,
            requestId = requestId,
            textStyleType = TextStyleType.DISPLAY_S_SERIF,
            viewports = listOf(WebClientSize.DESKTOP, WebClientSize.XLARGE_DESKTOP),
            isGridImmersionEnabled = isGridImmersionEnabled,
            query = query,
            escapeHatchPrefix = escapeHatchPrefix,
            httpUrl = escapeHatchHttpUrl,
            correctionSource = queryCorrection.source.name,
        )
        val headerComponentTabletAndBelow = searchPageSDUIComponentHelpers.buildSpellcheckHeaderComponent(
            spellCorrectedQuery = spellCorrectedQuery,
            requestId = requestId,
            textStyleType = TextStyleType.PAGE_HEADER,
            viewports = listOf(WebClientSize.MOBILE, WebClientSize.TABLET),
            isGridImmersionEnabled = isGridImmersionEnabled,
            query = query,
            escapeHatchPrefix = escapeHatchPrefix,
            httpUrl = escapeHatchHttpUrl,
            correctionSource = queryCorrection.source.name,
        )

        if (useHeaderCommunityComponent) {
            return listOf(headerComponentDesktopAndAbove, headerComponentTabletAndBelow)
        }

        val subheaderHeaderComponent = searchPageSDUIComponentHelpers.buildSpellcheckSubheaderComponent(
            query = query,
            spellCorrectedQuery = spellCorrectedQuery,
            requestId = requestId,
            escapeHatchPrefix = escapeHatchPrefix,
            httpUrl = escapeHatchHttpUrl,
            isGridImmersionEnabled = isGridImmersionEnabled,
            correctionSource = queryCorrection.source.name,
        )
        val spellcheckComponents = listOf(
            headerComponentDesktopAndAbove,
            headerComponentTabletAndBelow,
            subheaderHeaderComponent,
        )
        return spellcheckComponents
    }

    private fun recordBrandSearchFilterImpressions(
        dataFetchIdentifiers: DataFetchIdentifiers,
        request: GetSearchPageSDUIFiltersRequest,
        cachedRequestId: String?,
        refinementContainer: RefinementContainer,
    ) {
        val requestId = dataFetchIdentifiers.rootDataFetchId
        impressionsRecorder.storeImpressionRequest(
            request = request,
            path = BRAND_SEARCH_IMPRESSION_PATH,
            requestId = requestId,
            cachedRequestId = cachedRequestId,
            componentContainerData = listOf(
                ComponentContainerData.forBrand(
                    brandSurfaceContainer = BrandSurfaceContainer.SEARCH_BRAND_RESULTS_PRIMARY_RESULTS,
                    brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
            serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
        )

        // Remove filter sections already represented as refinement pills or sections
        // to avoid recording impressions multiple times.
        val deduplicatedFilterSections = RefinementSectionDeduplicator(
            filterSections = refinementContainer.filterSections,
            refinementPills = refinementContainer.refinementPills,
            refinementSections = refinementContainer.refinementSections,
        ).deduplicatedFilterSections()

        for (filterSection in deduplicatedFilterSections) {
            impressionsRecorder.recordFilterImpression(
                ImpressionRequestFilter(
                    requestId = requestId,
                    filterName = filterSection.displayName!!.toSnakeCaseIdentifier().uppercase(),
                    createdAt = clock.currentInstant(),
                    // The total number of returned results is not available for brand search's filters endpoint call
                    numReturnedItems = 0,
                    rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
                    serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
                ),
            )
        }

        for (refinementPill in refinementContainer.refinementPills) {
            impressionsRecorder.recordFilterImpression(
                ImpressionRequestFilter(
                    requestId = requestId,
                    filterName = refinementPill.toggle!!.displayName!!.toSnakeCaseIdentifier().uppercase(),
                    createdAt = clock.currentInstant(),
                    // The total number of returned results is not available for brand search's filters endpoint call
                    numReturnedItems = 0,
                    rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
                    serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
                ),
            )
        }

        for (refinementSection in refinementContainer.refinementSections) {
            impressionsRecorder.recordFilterImpression(
                ImpressionRequestFilter(
                    requestId = requestId,
                    filterName = refinementSection.displayHeader!!.toSnakeCaseIdentifier().uppercase(),
                    createdAt = clock.currentInstant(),
                    // The total number of returned results is not available for brand search's filters endpoint call
                    numReturnedItems = 0,
                    rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
                    serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
                ),
            )
        }
    }

    private fun getCategoryRecommendationLinkComponent(
        query: String,
        requestId: String,
        urlFactory: UrlFactory,
    ): Component? {
        // categoryRedirectCache.getRedirectionLink() returns null for non-LocaleKey.ENGLISH
        // the component here still calls stringTranslator for consistency
        val urlIdWithName = categoryRedirectCache.getRedirectionLink(query, localeKeyProvider.get())
        val (categoryName, categoryUrlId) = urlIdWithName?.name to urlIdWithName?.urlId
        if (categoryName == null || categoryUrlId == null) return null

        return searchPageSDUIComponentHelpers.buildCategoryRecommendationLinkComponent(
            categoryName = categoryName,
            requestId = requestId,
            httpUrl = urlFactory.categoryPage(categoryUrlId),
        )
    }

    internal fun getAugmentedPageTemplate(
        pageNumber: Int,
        searchPageFilteredComponents: SearchPageFilteredComponents,
        pageData: ProductSearchSduiResponseData,
        useIrrelevanceCarouselTreatmentStyling: Boolean,
        isMobileApp: Boolean,
    ): AugmentedProductSearchTemplate {
        val template = searchPageFilteredComponents.pageTemplate.template
        val classification = pageData.organicRelevanceClassification
        val templateWithCarousel = if (pageData.irrelevantProducts.isNotEmpty() && classification != null) {
            ProductSearchPageTemplateIrrelevanceUtils.getAugmentedPageTemplateWithIrrelevantCarousel(
                pageNumber = pageNumber,
                template = template,
                organicRelevanceClassification = classification,
                useTreatmentComponents = useIrrelevanceCarouselTreatmentStyling,
            )
        } else {
            null
        }
        val dividerViewportsBySection = buildMap {
            if (templateWithCarousel != null) {
                // Treatment uses a desktop/XL carousel border instead of dividers, so keep dividers on
                // mobile/tablet only. Control keeps the classic desktop/XL dividers.
                put(
                    FramedSection.IRRELEVANCE_CAROUSEL,
                    if (useIrrelevanceCarouselTreatmentStyling) MOBILE_AND_TABLET_VIEWPORTS else DEFAULT_CAROUSEL_DIVIDER_VIEWPORTS,
                )
            }
            if (isMobileApp && searchPageFilteredComponents.refinementCards[GRID_END].isNotEmpty()) {
                put(FramedSection.GRID_END_REFINEMENT_CARDS, ALL_VIEWPORTS)
            }
        }
        val framedTemplate = SearchSectionDividers.addDividerRows(
            template = templateWithCarousel?.first ?: template,
            viewportsBySection = dividerViewportsBySection,
        )

        return if (templateWithCarousel != null) {
            IrrelevantCarouselTemplate(template = framedTemplate, irrelevantRowIndex = templateWithCarousel.second)
        } else {
            UnmodifiedTemplate(framedTemplate)
        }
    }

    private fun getCarouselImpressionEvents(
        augmentedTemplate: AugmentedProductSearchTemplate,
        templateBeforeCarouselInjection: PageTemplates.PageTemplate<*>,
    ): Map<ContainerName, SearchCarouselImpressionEvent> {
        val rowIndexes = when (augmentedTemplate) {
            is IrrelevantCarouselTemplate -> mapOf(
                ContainerName.IRRELEVANT_CAROUSEL to augmentedTemplate.irrelevantRowIndex,
            )
            is UnmodifiedTemplate -> mapOf()
        }

        return rowIndexes.filterValues { it >= 0 }.mapValues { (_, rowStartIndex) ->
            SearchCarouselImpressionEvent.resolve(
                template = templateBeforeCarouselInjection,
                rowStartIndex = rowStartIndex,
            )
        }
    }

    private fun emptyFilterSectionsResponse(): FilterSectionsResponse = FilterSectionsResponse(
        refinementContainer = RefinementContainer(),
        searchFilterPills = listOf(),
        formattedTotalProductsCount = null,
    )

    private data class SettingsToAssignOnResultsView(
        val settingsToAssignOnNoResults: Set<String>,
        val settingsToAssignOnMainGridView: Set<String>,
        val settingsToAssignOnBrandProductView: Set<String>,
        val isMainGridEmpty: Boolean,
        val isBrandRelatedProductsEmpty: Boolean,
    ) {

        fun merge(settings: Set<String>): SettingsToAssignOnResultsView {
            // Reuse create to avoid duplicating the logic
            val other = create(
                settings = settings,
                isMainGridEmpty = this.isMainGridEmpty,
                isBrandRelatedProductsEmpty = this.isBrandRelatedProductsEmpty,
            )

            return SettingsToAssignOnResultsView(
                settingsToAssignOnNoResults = this.settingsToAssignOnNoResults + other.settingsToAssignOnNoResults,
                settingsToAssignOnMainGridView = this.settingsToAssignOnMainGridView + other.settingsToAssignOnMainGridView,
                settingsToAssignOnBrandProductView = this.settingsToAssignOnBrandProductView + other.settingsToAssignOnBrandProductView,
                isMainGridEmpty = this.isMainGridEmpty && other.isMainGridEmpty,
                isBrandRelatedProductsEmpty = this.isBrandRelatedProductsEmpty && other.isBrandRelatedProductsEmpty,
            )
        }

        companion object {
            fun create(
                settings: Set<String>,
                isMainGridEmpty: Boolean,
                isBrandRelatedProductsEmpty: Boolean,
            ): SettingsToAssignOnResultsView {
                return SettingsToAssignOnResultsView(
                    settingsToAssignOnNoResults = if (isMainGridEmpty && isBrandRelatedProductsEmpty) {
                        settings
                    } else {
                        setOf()
                    },
                    settingsToAssignOnMainGridView = if (!isMainGridEmpty && isBrandRelatedProductsEmpty) {
                        settings
                    } else {
                        setOf()
                    },
                    settingsToAssignOnBrandProductView = if (!isBrandRelatedProductsEmpty) {
                        settings
                    } else {
                        setOf()
                    },
                    isMainGridEmpty = isMainGridEmpty,
                    isBrandRelatedProductsEmpty = isBrandRelatedProductsEmpty,
                )
            }
        }
    }

    private fun isMultiUserRetailer(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            AccountUserQueries.retailerHasActiveSubUsers(
                session = session,
                retailerToken = retailerToken,
            )
        }
    }

    private data class TemplateAndComponents(
        val pageTemplate: PageTemplates.PageTemplate<*>,
        val components: List<Component>,
        val aboveFilterBarLayoutComponents: List<Component>,
        val recordedMainGridTileCount: Int = 0,
        val mainGridShowsVerticalTiles: Boolean,
    )

    private data class TopPicksSection(
        val components: List<Component>,
        val tileCount: Int,
    ) {
        companion object {
            val EMPTY = TopPicksSection(components = listOf(), tileCount = 0)
        }
    }

    data class FilterSectionsResponse(
        val refinementContainer: RefinementContainer,
        val searchFilterPills: List<SearchFilterPill>,
        // Null for brand search
        val formattedTotalProductsCount: String?,
        val totalProductsCount: Long? = null,
        val selectedKeyCount: Int = 0,
    )
}
