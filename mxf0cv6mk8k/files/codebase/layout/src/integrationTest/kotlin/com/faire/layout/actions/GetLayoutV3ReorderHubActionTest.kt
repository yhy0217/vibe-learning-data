package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetReorderHubPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetReorderHubSDUIFiltersRequest
import com.faire.proto.data.GetReorderHubSDUIFiltersResponse
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.PageIdentifier.SearchQuery
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ReorderHubFilterSectionsResponse
import com.faire.proto.data.ReorderHubProductSearchRequest
import com.faire.proto.data.ReorderHubProductSearchResponse
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys.SORTING_KEY_PREFIX
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Named
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private val CONTROL_SCREEN_EDGE_PADDING = ResponsiveSpacing(
    mobileAndAbove = Spacing.R,
    tabletAndAbove = Spacing.R,
    desktopAndAbove = Spacing.R,
)
private val WEB_SCREEN_EDGE_PADDING = ResponsiveSpacing(
    mobileAndAbove = Spacing.R,
    tabletAndAbove = Spacing.R,
    desktopAndAbove = Spacing.XXL,
)

private val REORDER_HUB_PRODUCT_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID,
    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.REORDER_HUB)
internal class GetLayoutV3ReorderHubActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
    }

    @Test
    fun `can get reorder hub view layout`() {
        val viewLayout = retailer.getReorderHubViewLayout().viewLayout!!
        val viewLayoutRequestId = viewLayout.loggingData!!.requestId

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.REORDER_HUB)
            assertThat(containerIdentifier).isEqualTo("reorder_hub")
            assertThat(requestId).isNotNull()
        }

        val section = viewLayout.content.single()
        with(section) {
            assertThat(isRequiredForInteractivity).isTrue()
            assertThat(loggingData?.sectionPosition).isEqualTo(1)
        }

        with(section.filterablePaginatedSection!!.filterBarConfiguration!!) {
            assertThat(filterBarMode).isNull()
            assertThat(loggingData!!.requestId).isEqualTo(viewLayoutRequestId)
            assertThat(loggingData!!.componentContainerDefinition).isNull()
        }
    }

    @Test
    fun `can get reorder hub filtered components`() {
        val request = GetReorderHubPageSDUIFilteredComponentsRequest(paginationData = RequestPaginationData(pageNumber = 1))
        assertThat(retailer.getReorderHubFilteredComponents(request)).isNotNull()
    }

    @Test
    fun `will throw when missing pagination data`() {
        val request = GetReorderHubPageSDUIFilteredComponentsRequest()
        assertThatThrownBy { retailer.getReorderHubFilteredComponents(request) }.isBadRequest("paginationData is required")
    }

    @ParameterizedTest
    @MethodSource("queries")
    @Suppress("DEPRECATION")
    fun `can get reorder hub product tiles`(query: String?) {
        val expectedBrands = List(2) { testSetupHelper.createBrand() }
        val expectedProducts = expectedBrands.flatMap { brand ->
            List(2) {
                testSetupHelper.createProductForBrand(brand.token)
            }
        }

        val paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60)
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = buildReorderHubSearchRequest(paginationData, query),
            response = buildExpectedReorderHubSearchResponse(expectedProducts.map { it.token }),
        )

        val reorderHubFilteredComponentsResponse = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                pageIdentifier = PageIdentifier(searchQuery = query?.let { SearchQuery(query = query) }),
                returnDebugInfo = false,
            ),
        )

        with(reorderHubFilteredComponentsResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(60)
            assertThat(pageCount).isEqualTo(2)
        }
        assertSduiGrid(reorderHubFilteredComponentsResponse, expectedProducts)
        assertImpressionsRecorded(expectedProducts)
    }

    @ParameterizedTest
    @MethodSource("mobileGridImmersionCases")
    fun `can get correct reorder hub layout on mobile`(
        isGridImmersionEnabled: Boolean,
        expectedMobileRowSpacing: Spacing,
        expectedMobileColumnSpacing: Spacing,
        expectedContainerStyle: LeanProductTile.ContainerStyle,
    ) {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, isGridImmersionEnabled)
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(2) { testSetupHelper.createProductForBrand(brand.token) }

        val paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60)
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = buildReorderHubSearchRequest(paginationData, null),
            response = buildExpectedReorderHubSearchResponse(expectedProducts.map { it.token }),
        )

        val request = GetReorderHubPageSDUIFilteredComponentsRequest(paginationData = paginationData)
        val reorderHubFilteredComponentsResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = "android") {
            retailer.getReorderHubFilteredComponents(request)
        }

        assertSduiGrid(
            reorderHubFilteredComponentsResponse,
            expectedProducts,
            isMobile = true,
            expectedMobileRowSpacing = expectedMobileRowSpacing,
            expectedMobileColumnSpacing = expectedMobileColumnSpacing,
            expectedMobileContainerStyle = expectedContainerStyle,
        )
    }

    @ParameterizedTest
    @MethodSource("mobileScreenEdgePaddingCases")
    fun `view layout screen edge padding follows grid immersion on mobile`(
        isGridImmersionEnabled: Boolean,
        expectedPadding: ResponsiveSpacing,
    ) {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, isGridImmersionEnabled)
        val viewLayout = actionScopedRequestInformationProvider.asMobileClient(appOs = "android") {
            retailer.getReorderHubViewLayout().viewLayout!!
        }

        val section = viewLayout.content.single()
        with(section.style!!) {
            assertThat(contentWidth).isNull()
            assertThat(responsiveHorizontalPadding).isEqualTo(expectedPadding)
        }
    }

    @Test
    fun `view layout has desktop content width and desktop page gutter on web`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)
        val viewLayout = retailer.getReorderHubViewLayout().viewLayout!!

        val section = viewLayout.content.single()
        with(section.style!!) {
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
            assertThat(responsiveHorizontalPadding).isEqualTo(WEB_SCREEN_EDGE_PADDING)
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `can fetch reorder hub filters`() {
        val queryWithFilters = "candles"
        val filterKeysWithQuery = listOf("brand_filter")

        val filterSectionsForQueryWithFilters = listOf(
            FilterSection(
                fieldName = FilterSection.FieldName.CATEGORY,
                displayName = "Category",
                options = listOf(
                    FilterOption(key = "category_1", displayName = "Category 1"),
                ),
            ),
        )

        searchServiceClient.setReorderHubFilterResponseForRequest(
            request = ReorderHubProductSearchRequest(
                query = queryWithFilters,
                filterKeys = filterKeysWithQuery,
                returnRetrievalAndRankingDebugInfo = false,
            ),
            response = ReorderHubFilterSectionsResponse(
                filterSections = filterSectionsForQueryWithFilters,
                totalProductsCount = 22,
                formattedTotalProductsCount = "20+",
            ),
        )
        val matchingRequest = GetReorderHubSDUIFiltersRequest(
            pageIdentifier = PageIdentifier(
                searchQuery = SearchQuery(query = queryWithFilters),
            ),
            filterKeys = filterKeysWithQuery,
        )

        // Request with matching query and filters should return the configured response
        with(retailer.getReorderHubFilters(matchingRequest)) {
            assertThat(totalResultsCount).isEqualTo(22)
            assertThat(formattedTotalResultsCount).isEqualTo("20+")
            assertThat(filterSections).containsExactlyElementsOf(filterSectionsForQueryWithFilters)
        }

        // Request with different query should return empty response (no match in mock)
        val responseWithDifferentQuery = retailer.getReorderHubFilters(
            matchingRequest.copy(pageIdentifier = PageIdentifier(searchQuery = SearchQuery(query = "different query"))),
        )
        assertThat(responseWithDifferentQuery.filterSections).isEmpty()

        // Request with different filter keys should return empty response (no match in mock)
        val responseWithDifferentFilters = retailer.getReorderHubFilters(matchingRequest.copy(filterKeys = listOf("different_filter")))
        assertThat(responseWithDifferentFilters.filterSections).isEmpty()
    }

    @ParameterizedTest
    @MethodSource("filterKeys")
    @Suppress("DEPRECATION")
    fun `will not return any filter sections for a hub with no results and no selected non-sort filters`(filterKeys: List<String>) {
        val request = GetReorderHubSDUIFiltersRequest(
            pageIdentifier = PageIdentifier(searchQuery = SearchQuery(query = "query")),
            filterKeys = filterKeys,
        )
        searchServiceClient.setReorderHubFilterResponseForRequest(
            request = ReorderHubProductSearchRequest(
                query = "query",
                filterKeys = filterKeys,
                returnRetrievalAndRankingDebugInfo = false,
            ),
            response = ReorderHubFilterSectionsResponse(
                filterSections = listOf(
                    FilterSection(
                        fieldName = FilterSection.FieldName.SORTING,
                        displayName = "Sort by",
                        options = listOf(
                            FilterOption(key = "featured", displayName = "Featured"),
                            FilterOption(key = "recently_ordered", displayName = "Recently Ordered"),
                        ),
                    ),
                ),
                totalProductsCount = 0,
                formattedTotalProductsCount = "0",
            ),
        )

        with(retailer.getReorderHubFilters(request)) {
            assertThat(totalResultsCount).isEqualTo(0)
            assertThat(formattedTotalResultsCount).isEqualTo("0")
            assertThat(filterSections).isEmpty()
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `will return selected filter sections even with no results`() {
        val request = GetReorderHubSDUIFiltersRequest(
            pageIdentifier = PageIdentifier(searchQuery = SearchQuery(query = "query")),
            filterKeys = listOf("category_home_decor"),
        )

        val expectedFilterSections = listOf(
            FilterSection(
                fieldName = FilterSection.FieldName.SORTING,
                displayName = "Sort by",
                options = listOf(
                    FilterOption(key = "featured", displayName = "Featured"),
                    FilterOption(key = "recently_ordered", displayName = "Recently Ordered"),
                ),
            ),
            FilterSection(
                fieldName = FilterSection.FieldName.CATEGORY,
                displayName = "Category",
                options = listOf(
                    FilterOption(key = "category_home_decor", displayName = "Home Decor"),
                ),
            ),
        )

        searchServiceClient.setReorderHubFilterResponseForRequest(
            request = ReorderHubProductSearchRequest(
                query = "query",
                filterKeys = listOf("category_home_decor"),
                returnRetrievalAndRankingDebugInfo = false,
            ),
            response = ReorderHubFilterSectionsResponse(
                filterSections = expectedFilterSections,
                totalProductsCount = 0,
                formattedTotalProductsCount = "0",
            ),
        )

        with(retailer.getReorderHubFilters(request)) {
            assertThat(totalResultsCount).isEqualTo(0)
            assertThat(formattedTotalResultsCount).isEqualTo("0")
            assertThat(filterSections).containsExactlyElementsOf(expectedFilterSections)
        }
    }

    @Test
    fun `logs an error if we are unable to get reorder hub filters`() {
        val request = GetReorderHubSDUIFiltersRequest()
        searchServiceClient.setReorderHubFilterResponseForRequest(
            request = ReorderHubProductSearchRequest(returnRetrievalAndRankingDebugInfo = false),
            response = ReorderHubFilterSectionsResponse(),
        )
        assertThat(retailer.getReorderHubFilters(request)).isEqualTo(GetReorderHubSDUIFiltersResponse())

        with(TestErrorAppender.takeLastEntryContaining { it.message == "Failed to fetch reorder hub filters" }!!) {
            assertThat(metadata["faire.filterSections"] as? List<*>).isEmpty()
            assertThat(metadata["faire.totalProductsCount"]).isEqualTo("null")
            assertThat(metadata["faire.formattedTotalProductsCount"]).isEqualTo("null")
        }
    }

    @Test
    fun `filtered components passes filter keys to search client`() {
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        val paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60)
        val filterKeys = listOf("category_home_decor", "brand_artisan_collective")

        // Set up search response for request WITH filter keys
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = ReorderHubProductSearchRequest(
                paginationData = paginationData,
                filterKeys = filterKeys,
                returnRetrievalAndRankingDebugInfo = false,
                productContainerDefinition = REORDER_HUB_PRODUCT_CONTAINER_DEFINITION,
            ),
            response = buildExpectedReorderHubSearchResponse(expectedProducts.map { it.token }),
        )

        // Request with matching filter keys should return the expected products
        val responseWithFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = filterKeys,
            ),
        )
        assertThat(responseWithFilters.productTileTokens())
            .containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token })

        // Request without filter keys should return empty response (no match in mock)
        val responseWithoutFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            ),
        )
        assertThat(responseWithoutFilters.emptyResultsHeader()).isNotNull()

        // Request with different filter keys should return empty response (no match in mock)
        val responseWithDifferentFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf("different_filter"),
            ),
        )
        assertThat(responseWithDifferentFilters.emptyResultsHeader()).isNotNull()
    }

    @Test
    @Suppress("DEPRECATION")
    fun `can get expected reorder hub empty states`() {
        val responseWithNoQueryAndNoFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
            ),
        )
        with(responseWithNoQueryAndNoFilters.emptyResultsHeader()) {
            assertThat(title!!.text).isEqualTo("Nothing to reorder")
            assertThat(subTitle!!.text).isEqualTo("Products will appear here after your orders ship")
        }

        val responseWithQueryAndNoFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                pageIdentifier = PageIdentifier(searchQuery = SearchQuery(query = "query")),
            ),
        )
        with(responseWithQueryAndNoFilters.emptyResultsHeader()) {
            assertThat(title!!.text).isEqualTo("No results match \"query\"")
            assertThat(subTitle!!.text).isEqualTo("Try searching other keywords.")
        }

        val responseWithNoQueryAndFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                filterKeys = listOf("category_home_decor"),
            ),
        )
        with(responseWithNoQueryAndFilters.emptyResultsHeader()) {
            assertThat(title!!.text).isEqualTo("No results match these filters")
            assertThat(subTitle!!.text).isEqualTo("Adjust or clear your filters to see more results.")
            assertThat(subTitle!!.suffixCTA).isEqualTo("Clear filters")
            assertThat(subTitle!!.suffixCTAOnClick.singleOrNull { it.clearFilter != null }).isNotNull()
            assertThat(subTitle!!.suffixCTAOnClick.single { it.logEvent != null }.logEvent!!.eventName)
                .isEqualTo("retailers-filter_clear-click")
            assertThat(subTitle!!.suffixCTAOnClick.single { it.logEvent != null }.logEvent!!.parameters).contains("Reorder Hub")
        }

        val responseWithQueryAndFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                pageIdentifier = PageIdentifier(searchQuery = SearchQuery(query = "query")),
                filterKeys = listOf("category_home_decor"),
            ),
        )
        with(responseWithQueryAndFilters.emptyResultsHeader()) {
            assertThat(title!!.text).isEqualTo("No results match these filters")
            assertThat(subTitle!!.text).isEqualTo("Adjust or clear your filters to see more results.")
            assertThat(subTitle!!.suffixCTA).isEqualTo("Clear filters")
            assertThat(subTitle!!.suffixCTAOnClick.singleOrNull { it.clearFilter != null }).isNotNull()
            assertThat(subTitle!!.suffixCTAOnClick.single { it.logEvent != null }.logEvent!!.eventName)
                .isEqualTo("retailers-filter_clear-click")
            assertThat(subTitle!!.suffixCTAOnClick.single { it.logEvent != null }.logEvent!!.parameters).contains("Reorder Hub")
        }
    }

    private fun buildReorderHubSearchRequest(paginationData: RequestPaginationData?, query: String? = null): ReorderHubProductSearchRequest {
        return ReorderHubProductSearchRequest(
            query = query,
            paginationData = paginationData,
            returnRetrievalAndRankingDebugInfo = false,
            productContainerDefinition = REORDER_HUB_PRODUCT_CONTAINER_DEFINITION,
        )
    }

    private fun buildExpectedReorderHubSearchResponse(expectedProductTokens: List<Token<PRODUCT>>): ReorderHubProductSearchResponse {
        return ReorderHubProductSearchResponse(
            rpcProducts = expectedProductTokens.map { RpcProduct(token = it.id) },
            paginationData = PaginationData(
                pageNumber = 1,
                pageSize = 60,
                pageCount = 2,
            ),
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
    }

    private fun assertSduiGrid(
        reorderHubFilteredComponentsResponse: GetReorderHubPageSDUIFilteredComponentsResponse,
        expectedProducts: List<ProductEvent>,
        isMobile: Boolean = false,
        expectedMobileRowSpacing: Spacing = Spacing.R,
        expectedMobileColumnSpacing: Spacing = Spacing.XS,
        expectedMobileContainerStyle: LeanProductTile.ContainerStyle = LeanProductTile.ContainerStyle.DEFAULT,
    ) {
        val responsiveComponentLayoutConfigAssertions = listOf(
            ResponsiveComponentLayoutConfigAssertionData(
                widthProducer = { xLargeAndAbove.mapNotNull { it.componentWidth } },
                expectedWidth = ComponentWidths.ONE_SIXTH.width,
            ),
            ResponsiveComponentLayoutConfigAssertionData(
                widthProducer = { desktopAndAbove.mapNotNull { it.componentWidth } },
                expectedWidth = ComponentWidths.ONE_FIFTH.width,
            ),
            ResponsiveComponentLayoutConfigAssertionData(
                widthProducer = { tabletAndAbove.mapNotNull { it.componentWidth } },
                expectedWidth = ComponentWidths.ONE_QUARTER.width,
            ),
            ResponsiveComponentLayoutConfigAssertionData(
                widthProducer = { mobileAndAbove.mapNotNull { it.componentWidth } },
                expectedWidth = ComponentWidths.ONE_HALF.width,
            ),
        )

        with(reorderHubFilteredComponentsResponse.layoutComponents!!.layout!!.flowLayout!!) {
            assertThat(columnSpacing!!.desktopAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(expectedMobileColumnSpacing)
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(expectedMobileRowSpacing)
            assertThat(rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(rowSpacing!!.desktopAndAbove).isEqualTo(Spacing.L)

            for (assertion in responsiveComponentLayoutConfigAssertions) {
                assertion.assertExpectedConfig(responsiveComponentLayoutConfigs!!)
            }
        }

        assertThat(reorderHubFilteredComponentsResponse.layoutComponents!!.components).allSatisfy { component ->
            val tile = component.tileWrapperComponent!!.tile!!
            if (isMobile) {
                assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
                assertThat(tile.productTile!!.product!!.containerStyle).isEqualTo(expectedMobileContainerStyle)
                assertThat(tile.onClick.single().navigate!!.link).contains("product")
            } else {
                assertThat(tile.productWithBrandInfoTile).isNotNull()
                assertThat(tile.onClick).isEmpty()
            }
        }

        assertThat(reorderHubFilteredComponentsResponse.productTileTokens())
            .containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token })
        assertThat(reorderHubFilteredComponentsResponse.loggingProductTokens())
            .containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token })
        assertThat(reorderHubFilteredComponentsResponse.tilePositions()).containsExactlyElementsOf(List(expectedProducts.size) { it })
    }

    private fun assertImpressionsRecorded(expectedProducts: List<ProductEvent>) {
        val impressionRequest = impressionTester.getImpressionRequests().first { request ->
            request.path == "/api/v3/layout/reorder-hub/filtered-components"
        }
        with(impressionRequest) {
            assertThat(retailerToken).isEqualTo(retailer.token.id)
            assertThat(productSurfaceContainers).contains(ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID.name)
            assertThat(productContainerVariants).contains(ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY.name)
        }

        with(impressionTester.getProductImpressions().filter { it.requestId == impressionRequest.requestId }) {
            assertThat(map { it.productToken }).containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token.id })
            assertThat(this).allMatch { impression ->
                impression.containerName == ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID.name
                    && impression.productSurfaceContainer == ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID
                    && impression.productContainerVariant == ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
                    && impression.postSlottingCandidateSetId == POST_SLOTTING_CANDIDATE_SET_ID
            }
        }
    }

    @Test
    fun `showFilters is false when no results and no selected filters`() {
        // No products configured in search client, so it will return empty results
        val response = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                filterKeys = listOf(),
            ),
        )

        assertThat(response.showFilters).isFalse()
        assertThat(response.emptyResultsHeader()).isNotNull()
    }

    @Test
    fun `showFilters is true when no results but filters are selected`() {
        // No products configured in search client, so it will return empty results
        val response = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
                filterKeys = listOf("category_home_decor"),
            ),
        )

        assertThat(response.showFilters).isTrue()
        assertThat(response.emptyResultsHeader()).isNotNull()
    }

    @Test
    fun `showFilters is true when results are present regardless of filters`() {
        val brand = testSetupHelper.createBrand()
        val expectedProducts = List(2) { testSetupHelper.createProductForBrand(brand.token) }
        val paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60)

        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = buildReorderHubSearchRequest(paginationData, null),
            response = buildExpectedReorderHubSearchResponse(expectedProducts.map { it.token }),
        )

        // Test without filter keys
        val responseWithoutFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf(),
            ),
        )
        assertThat(responseWithoutFilters.showFilters).isTrue()
        assertThat(responseWithoutFilters.productTileTokens()).isNotEmpty()

        // Set up search response WITH filter keys
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = buildReorderHubSearchRequest(paginationData, null).copy(filterKeys = listOf("category_home_decor")),
            response = buildExpectedReorderHubSearchResponse(expectedProducts.map { it.token }),
        )

        // Test with filter keys
        val responseWithFilters = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf("category_home_decor"),
            ),
        )
        assertThat(responseWithFilters.showFilters).isTrue()
        assertThat(responseWithFilters.productTileTokens()).isNotEmpty()
    }

    @Test
    fun `fully out of stock previously ordered product renders as a tile with matching pagination`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            allowSalesWhenOutOfStock = false,
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        val paginationData = RequestPaginationData(pageNumber = 1, pageSize = 60)
        searchServiceClient.setReorderHubProductSearchResponseForRequest(
            request = buildReorderHubSearchRequest(paginationData),
            response = ReorderHubProductSearchResponse(
                rpcProducts = listOf(RpcProduct(token = product.token.id)),
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 60,
                    pageCount = 1,
                    totalResults = 1,
                ),
            ),
        )

        val response = retailer.getReorderHubFilteredComponents(
            GetReorderHubPageSDUIFilteredComponentsRequest(paginationData = paginationData),
        )

        assertThat(response.layoutComponents?.components).hasSize(1)
        assertThat(response.productTileTokens()).containsExactly(product.token)
        assertThat(response.paginationData!!.totalResults).isEqualTo(response.productTileTokens().size.toLong())
    }

    companion object {
        @JvmStatic
        fun queries(): List<Arguments> {
            return listOf(
                Arguments.of(Named.of("with query", "query")),
                Arguments.of(Named.of("without query", null)),
            )
        }

        @JvmStatic
        fun filterKeys(): List<Arguments> {
            return listOf(
                Arguments.of(Named.of("with sort", listOf(SORTING_KEY_PREFIX + "custom_sort"))),
                Arguments.of(Named.of("empty", listOf<String>())),
            )
        }

        @JvmStatic
        fun mobileGridImmersionCases(): List<Arguments> {
            return listOf(
                Arguments.of(
                    Named.of("immersion enabled", true),
                    Spacing.XS,
                    Spacing.XXS,
                    LeanProductTile.ContainerStyle.IMMERSIVE,
                ),
                Arguments.of(
                    Named.of("immersion disabled", false),
                    Spacing.R,
                    Spacing.XS,
                    LeanProductTile.ContainerStyle.DEFAULT,
                ),
            )
        }

        @JvmStatic
        fun mobileScreenEdgePaddingCases(): List<Arguments> {
            return listOf(
                Arguments.of(
                    Named.of("immersion enabled", true),
                    ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
                Arguments.of(Named.of("immersion disabled", false), CONTROL_SCREEN_EDGE_PADDING),
            )
        }
    }

    private data class ResponsiveComponentLayoutConfigAssertionData(
        private val widthProducer: ResponsiveComponentLayoutConfigs.() -> List<Float>,
        private val expectedWidth: Float,
    ) {
        fun assertExpectedConfig(actualResponsiveComponentLayoutConfigs: ResponsiveComponentLayoutConfigs) {
            assertThat(actualResponsiveComponentLayoutConfigs.widthProducer()).allMatch { it == expectedWidth }
        }
    }
}

private fun GetReorderHubPageSDUIFilteredComponentsResponse.productTileTokens(): List<Token<PRODUCT>> {
    return layoutComponents!!.components.map { component ->
        val tile = component.tileWrapperComponent!!.tile!!
        val leanProductTile = tile.productTile?.product ?: tile.productWithBrandInfoTile!!.product!!
        leanProductTile.product!!.token!!.toToken()
    }
}

private fun GetReorderHubPageSDUIFilteredComponentsResponse.loggingProductTokens(): List<Token<PRODUCT>> {
    return layoutComponents!!.components.map {
        it.tileWrapperComponent!!.tile!!.loggingData!!.instanceIdentifier!!.toToken()
    }
}

private fun GetReorderHubPageSDUIFilteredComponentsResponse.tilePositions(): List<Int> {
    return layoutComponents!!.components.map { it.tileWrapperComponent!!.tile!!.loggingData!!.tilePosition!! }
}

private fun GetReorderHubPageSDUIFilteredComponentsResponse.emptyResultsHeader(): HeaderComponent {
    return layoutComponents!!.components.single { it.loggingData!!.componentName == "NO_RESULTS_HEADER_COMPONENT" }.headerComponent!!
}
