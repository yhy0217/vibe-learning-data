package com.faire.flash_sales

import com.faire.common.RetailerToken
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ImpressionsRecorder
import com.faire.events.ImpressionsRecorder.Companion.MAX_PATH_LENGTH
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER
import com.faire.layout.SDUISectionFactory
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.general_components.NoResultsHeaderComponentBuilder
import com.faire.layout.generateLayoutID
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.FlashSalesSearchRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersResponse
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.search.SearchFlashSalesClient
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX
import com.faire.search.filters.SearchFilterKeys.SORTING_KEY_PREFIX
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FILTER_BAR_COMPONENT_CLASS_NAME = "FilterBarComponent"
private val logger = Logger.getLogger(ProductArea.FLASH_SALES)

private const val FILTER_BAR_COMPONENT_TYPE = "FILTER_BAR_COMPONENT"
private const val FLASH_SALES_PAGE_CONTAINER_IDENTIFIER = "flash_sales_page"
private const val SDUI_FLASH_SALE_SEARCH_PATH = "/sdui/flash-sale/search"
private const val SDUI_WAREHOUSE_SALE_SEARCH_PATH = "/sdui/warehouse-sale/search"

@Singleton
internal class FlashSalesPageFetcher @Inject constructor(
    private val flashSalesPageBannerProvider: FlashSalesPageBannerProvider,
    private val flashSalesPageBuilder: FlashSalesPageBuilder,
    private val impressionsRecorder: ImpressionsRecorder,
    private val searchFlashSalesClient: SearchFlashSalesClient,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val sessionDataProvider: SessionDataProvider,
    private val stringTranslator: StringTranslator,
    private val warehouseSaleManager: WarehouseSaleManager,
    private val wireCache: WireCache,
    private val settings: Settings,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) {
    fun getViewLayout(
        query: String? = null,
        source: FlashSalesSearchRequest.FlashSalesSearchSource? = null,
    ): ViewLayout {
        val requestId = ImpressionsRecorder.generateRequestId()
        val isWarehouseSalePage = source == FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE
        val content = mutableListOf<Section>()

        // Only include the banner when there is no active search query and not on the warehouse sale page
        if (query.isNullOrBlank() && !isWarehouseSalePage) {
            val showWarehouseSaleBanner = shouldShowWarehouseSaleBanner()
            val saleIsOn = warehouseSaleManager.isSaleOn()

            // Match monolith logic: if sale is on but conditions not met, show no banner
            val bannerComponent = when {
                showWarehouseSaleBanner ->
                    flashSalesPageBannerProvider.createBanner(requestId, isWarehouseSale = true)
                !saleIsOn ->
                    flashSalesPageBannerProvider.createBanner(requestId, isWarehouseSale = false)
                else -> null
            }

            if (bannerComponent != null) {
                val bannerSection = Section(
                    id = generateLayoutID(),
                    loggingData = SectionLoggingData(
                        sectionType = LayoutSection::class.java.simpleName,
                        sectionPosition = 1,
                    ),
                    isRequiredForInteractivity = false,
                    style = SectionStyle(
                        responsiveHorizontalPadding = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                    ),
                    layoutSection = LayoutSection(
                        components = listOf(bannerComponent),
                        layout = SDUISectionFactory.createStackLayout(
                            rowSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                        ),
                    ),
                )
                content.add(bannerSection)
            }
        }

        // Create filterable paginated section for flash sale tiles
        val filterablePaginatedSection = Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
                sectionPosition = content.size + 1,
            ),
            isRequiredForInteractivity = true,
            style = SectionStyle(
                responsiveHorizontalPadding = ProductListingGridStyleResolver.screenEdgePadding(
                    isGridImmersionEnabled = isGridImmersionEnabled(),
                    tabletPageGutter = Spacing.R,
                    desktopPageGutter = Spacing.SPACING_NONE,
                ),
            ),
            filterablePaginatedSection = FilterablePaginatedSection(
                interPageSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS),
                filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(
                    loggingData = ComponentLoggingData(
                        componentType = FILTER_BAR_COMPONENT_CLASS_NAME,
                        requestId = requestId,
                        componentName = FILTER_BAR_COMPONENT_TYPE,
                        componentContainerDefinition = null, // Component doesn't hold product or brand tiles
                    ),
                    filterBarMode = FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STICKY,
                ),
            ),
        )
        content.add(filterablePaginatedSection)

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = DisplayPageType.FLASH_SALES_PAGE,
                requestId = requestId,
                containerIdentifier = FLASH_SALES_PAGE_CONTAINER_IDENTIFIER,
            ),
            content = content,
        )
    }

    fun getFilteredComponents(
        request: GetFlashSalesPageSDUIFilteredComponentsRequest,
    ): GetFlashSalesPageSDUIFilteredComponentsResponse {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true

        val retailerToken = retailerTokenProvider.getIfInScope()?.token?.id

        val query = request.pageIdentifier?.searchQuery?.query

        val searchSource = request.source
            ?: FlashSalesSearchRequest.FlashSalesSearchSource.LANDING_PAGE

        val searchRequest = FlashSalesSearchRequest(
            query = query,
            paginationData = request.paginationData,
            filterKeys = request.filterKeys,
            returnFilterSections = false,
            source = searchSource,
            returnRetrievalAndRankingDebugInfo = request.returnDebugInfo == true,
            retailerToken = retailerToken,
        )

        val searchResponse = searchFlashSalesClient.fetchFlashSales(searchRequest)

        val requestId = ImpressionsRecorder.generateRequestId()

        val validFlashSales = searchResponse.flashSales.filter {
            it.token != null && it.brandToken != null
        }

        if (validFlashSales.isNotEmpty()) {
            impressionsRecorder.recordFlashSales(
                flashSales = validFlashSales,
                request = searchRequest,
                path = toEventPath(searchRequest, searchSource),
                requestId = requestId,
            )
        }

        val layoutComponents = if (searchResponse.flashSales.isEmpty()) {
            buildNoResultsLayoutComponents(query = query, filterKeys = request.filterKeys)
        } else {
            flashSalesPageBuilder.buildLayoutComponents(
                flashSales = searchResponse.flashSales,
                brands = searchResponse.brandsByToken,
                isMobileApp = isMobileApp,
                requestId = requestId,
            )
        }

        return GetFlashSalesPageSDUIFilteredComponentsResponse(
            paginationData = searchResponse.paginationData,
            retrievalDebugInfoQueries = if (request.returnDebugInfo == true) {
                searchResponse.retrievalAndRankingDebugInfo?.retrievalDebugInfo?.queries ?: listOf()
            } else {
                listOf()
            },
            layoutComponents = layoutComponents,
        )
    }

    private fun buildNoResultsLayoutComponents(
        query: String?,
        filterKeys: List<String>,
    ): LayoutComponents {
        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionDataProvider.get())
        val noResultsComponent = when {
            filterKeys.isNotEmpty() -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component_with_filters.title",
                    ),
                    subTitleText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component_with_filters.description",
                    ),
                    subTitleCtaText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component_with_filters.cta",
                    ),
                    suffixCTAOnClick = listOf(Action(clearFilter = ClearFilterAction())),
                    requestId = "",
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
            !query.isNullOrEmpty() -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get(
                        key = "layout.server_driven_ui.empty_filter_component_without_filters.title",
                        query,
                    ),
                    subTitleText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component_without_filters.sub_title",
                    ),
                    requestId = "",
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
            else -> {
                NoResultsHeaderComponentBuilder.buildNoResultsHeader(
                    titleText = stringTranslator.get(
                        "layout.server_driven_ui.empty_filter_component.title",
                    ),
                    subTitleText = "",
                    requestId = "",
                    settingsToAssignOnNoResults = setOf(),
                    useHeaderCommunityComponent = useHeaderCommunityComponent,
                    sduiTextSiblingDualWriter = sduiTextSiblingDualWriter,
                )
            }
        }

        return LayoutComponents(
            components = listOf(noResultsComponent),
            layout = null,
        )
    }

    /**
     * Builds an event path from the search request, incorporating page number, category filters,
     * and sort order. Mirrors the monolith's FlashSaleImpressionsRecorder.toEventPath() but uses
     * the SDUI path prefix to distinguish traffic source in analytics.
     */
    private fun toEventPath(
        request: FlashSalesSearchRequest,
        source: FlashSalesSearchRequest.FlashSalesSearchSource,
    ): String {
        return buildString {
            val pathPrefix = if (source == FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE) {
                SDUI_WAREHOUSE_SALE_SEARCH_PATH
            } else {
                SDUI_FLASH_SALE_SEARCH_PATH
            }
            append(pathPrefix)

            val pageNumber = request.paginationData?.pageNumber
            if (pageNumber != null) {
                append("/page-number/")
                append(pageNumber.toString())
            }

            val categoryTokens = request.filterKeys.asSequence()
                .filter { it.startsWith(CATEGORY_KEY_PREFIX) }
                .map { it.replace(CATEGORY_KEY_PREFIX, "") }
                .toList()

            if (categoryTokens.isNotEmpty()) {
                append("/categories/")
                append(categoryTokens.joinToString("/"))
            }

            val sortOrder = request.filterKeys.asSequence()
                .filter { it.startsWith(SORTING_KEY_PREFIX) }
                .map { it.replace(SORTING_KEY_PREFIX, "") }
                .toList()

            if (sortOrder.isNotEmpty()) {
                append("/sort-by/")
                append(sortOrder[0])
            }

            if (length >= MAX_PATH_LENGTH) {
                setLength(MAX_PATH_LENGTH - 1)
            }
        }
    }

    private fun isGridImmersionEnabled(): Boolean {
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp != true) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
    }

    private fun shouldShowWarehouseSaleBanner(): Boolean {
        if (!warehouseSaleManager.isSaleOn()) return false
        if (!settings.get(SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER)) return false
        val retailerToken = retailerTokenProvider.getIfInScope()?.token ?: return false
        val retailer = wireCache.getRetailer(retailerToken) ?: return false
        val ownerUserToken = retailer.ownerUserToken?.toToken<USER>() ?: return false
        val createdAt = retailer.createdAtMillis?.toDateTime() ?: return false
        return warehouseSaleManager.isRetailerEligibleForWarehouseSale(
            retailerOwnerUserToken = ownerUserToken,
            retailerCountry = retailer.countryCode,
            retailerCreatedAt = createdAt,
            restrictNewRetailers = false,
        )
    }

    fun getFilters(
        request: GetFlashSalesPageSDUIFiltersRequest,
    ): GetFlashSalesPageSDUIFiltersResponse {
        val retailerToken = retailerTokenProvider.getIfInScope()?.token?.id

        val query = request.pageIdentifier?.searchQuery?.query

        val searchRequest = FlashSalesSearchRequest(
            query = query,
            filterKeys = request.filterKeys,
            returnFilterSections = true,
            source = request.source
                ?: FlashSalesSearchRequest.FlashSalesSearchSource.LANDING_PAGE,
            retailerToken = retailerToken,
        )

        val searchResponse = searchFlashSalesClient.fetchFlashSalesFilters(searchRequest)

        if (searchResponse.totalResults == null) {
            logger.error(
                message = "Failed to fetch flash sales filters",
                metadata = mapOf(
                    "faire.filterSections" to searchResponse.filterSections.map { it.fieldName },
                    "faire.totalResults" to "null",
                    "faire.formattedTotalResults" to (searchResponse.formattedTotalResults ?: "null"),
                ),
            )
        }

        return GetFlashSalesPageSDUIFiltersResponse(
            filterSections = if (searchResponse.totalResults == 0L) listOf() else searchResponse.filterSections,
            totalResultsCount = searchResponse.totalResults,
            formattedTotalResultsCount = searchResponse.formattedTotalResults,
        )
    }
}
