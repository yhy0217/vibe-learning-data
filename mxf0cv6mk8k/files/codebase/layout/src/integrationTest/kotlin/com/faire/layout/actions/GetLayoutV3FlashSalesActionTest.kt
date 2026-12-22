package com.faire.layout.actions

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FilterOption
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FlashSalesSearchRequest
import com.faire.proto.data.FlashSalesSearchResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersRequest
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.Image
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchFlashSale
import com.faire.proto.data.SearchFlashSaleBrand
import com.faire.proto.data.SearchFlashSaleItem
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val FLASH_SALES_PAGE_CONTAINER_IDENTIFIER = "flash_sales_page"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FLASH_SALES)
internal class GetLayoutV3FlashSalesActionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
    }

    @Test
    fun `can get flash sales view layout`() {
        val viewLayout = retailer.getFlashSalesViewLayout().viewLayout!!

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.FLASH_SALES_PAGE)
            assertThat(containerIdentifier).isEqualTo(FLASH_SALES_PAGE_CONTAINER_IDENTIFIER)
        }

        // View layout should have two sections: banner + filterable paginated section
        assertThat(viewLayout.content).hasSize(2)

        // First section is the banner (not required for interactivity)
        val bannerSection = viewLayout.content[0]
        assertThat(bannerSection.isRequiredForInteractivity).isFalse()
        assertThat(bannerSection.loggingData?.sectionPosition).isEqualTo(1)
        assertThat(bannerSection.layoutSection).isNotNull()

        // Second section is the filterable paginated section (required for interactivity)
        val filterableSection = viewLayout.content[1]
        assertThat(filterableSection.isRequiredForInteractivity).isTrue()
        assertThat(filterableSection.loggingData?.sectionPosition).isEqualTo(2)
        assertThat(filterableSection.filterablePaginatedSection).isNotNull()
    }

    @Test
    fun `view layout excludes banner when query is provided`() {
        val viewLayout = retailer.getFlashSalesViewLayout(query = "candles").viewLayout!!

        with(viewLayout.loggingData!!) {
            assertThat(viewDisplayPage).isEqualTo(DisplayPageType.FLASH_SALES_PAGE)
            assertThat(containerIdentifier).isEqualTo(FLASH_SALES_PAGE_CONTAINER_IDENTIFIER)
        }

        // View layout should have only one section: filterable paginated section (no banner)
        assertThat(viewLayout.content).hasSize(1)

        val filterableSection = viewLayout.content.single()
        with(filterableSection) {
            assertThat(isRequiredForInteractivity).isTrue()
            assertThat(loggingData?.sectionPosition).isEqualTo(1)
            assertThat(filterablePaginatedSection).isNotNull()
            assertThat(layoutSection).isNull()
        }
    }

    @Test
    fun `view layout includes banner when query is empty`() {
        val viewLayout = retailer.getFlashSalesViewLayout(query = "").viewLayout!!

        // View layout should have two sections: banner + filterable paginated section
        assertThat(viewLayout.content).hasSize(2)

        // First section is the banner
        val bannerSection = viewLayout.content[0]
        assertThat(bannerSection.isRequiredForInteractivity).isFalse()
        assertThat(bannerSection.loggingData?.sectionPosition).isEqualTo(1)
        assertThat(bannerSection.layoutSection).isNotNull()

        // Second section is the filterable paginated section
        val filterableSection = viewLayout.content[1]
        assertThat(filterableSection.isRequiredForInteractivity).isTrue()
        assertThat(filterableSection.loggingData?.sectionPosition).isEqualTo(2)
        assertThat(filterableSection.filterablePaginatedSection).isNotNull()
    }

    @Test
    fun `can get flash sales filtered components with pagination data`() {
        val brandToken = "b_test_brand"
        val currentTimeMillis = clock.currentTimeMillis()

        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                flashSales = listOf(
                    createSearchFlashSale(
                        token = "fs_test_1",
                        brandToken = brandToken,
                        expireAt = currentTimeMillis + TimeUnit.DAYS.toMillis(2),
                    ),
                ),
                brandsByToken = mapOf(brandToken to SearchFlashSaleBrand(name = "Test Brand")),
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                    pageCount = 1,
                ),
            ),
        )

        val response = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                ),
            ),
        )

        assertThat(response.paginationData).isNotNull()
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(1)
        }
        assertThat(response.layoutComponents).isNotNull()
        assertThat(response.layoutComponents!!.components).hasSize(1)
    }

    @Test
    fun `returns no-results component when no flash sales`() {
        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                flashSales = listOf(),
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                    pageCount = 0,
                ),
            ),
        )

        val response = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
            ),
        )

        assertThat(response.layoutComponents!!.components).hasSize(1)
        val component = response.layoutComponents!!.components.single()
        assertThat(component.headerComponent).isInstanceOf<HeaderComponent>()
    }

    @Test
    fun `filtered components passes filter keys to search client`() {
        val flashSaleToken = "fs_filtered"
        val brandToken = "b_filtered_brand"
        val currentTimeMillis = clock.currentTimeMillis()
        val paginationData = RequestPaginationData(
            pageNumber = 1,
            pageSize = 20,
        )
        val filterKeys = listOf("discount_50_plus", "category_home_decor")

        // Set up search response keyed to a request WITH specific filter keys
        searchServiceClient.setFlashSalesResponseForRequest(
            request = FlashSalesSearchRequest(
                paginationData = paginationData,
                filterKeys = filterKeys,
                returnFilterSections = false,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.LANDING_PAGE,
                returnRetrievalAndRankingDebugInfo = false,
            ),
            response = FlashSalesSearchResponse(
                flashSales = listOf(
                    createSearchFlashSale(
                        token = flashSaleToken,
                        brandToken = brandToken,
                        expireAt = currentTimeMillis + TimeUnit.DAYS.toMillis(2),
                    ),
                ),
                brandsByToken = mapOf(
                    brandToken to SearchFlashSaleBrand(name = "Filtered Brand"),
                ),
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                    pageCount = 1,
                ),
            ),
        )

        // Request with matching filter keys should return the expected flash sale
        val responseWithFilters = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = filterKeys,
            ),
        )
        assertThat(responseWithFilters.layoutComponents).isNotNull()
        assertThat(responseWithFilters.layoutComponents!!.components).hasSize(1)

        // Request without filter keys should return no-results component (no match in mock: empty flash sales)
        val responseWithoutFilters = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            ),
        )
        assertThat(responseWithoutFilters.layoutComponents!!.components.single().headerComponent)
            .isInstanceOf<HeaderComponent>()

        // Request with different filter keys should return no-results component (no match in mock: empty flash sales)
        val responseWithDifferentFilters = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf("different_filter"),
            ),
        )
        assertThat(responseWithDifferentFilters.layoutComponents!!.components.single().headerComponent)
            .isInstanceOf<HeaderComponent>()
    }

    @Test
    fun `multiple flash sale tiles have correct positions and flow layout`() {
        val brandToken = "b_multi_brand"
        val currentTimeMillis = clock.currentTimeMillis()

        val flashSales = listOf(
            createSearchFlashSale(
                token = "fs_1",
                brandToken = brandToken,
                expireAt = currentTimeMillis + TimeUnit.DAYS.toMillis(3),
            ),
            createSearchFlashSale(
                token = "fs_2",
                brandToken = brandToken,
                expireAt = currentTimeMillis + TimeUnit.DAYS.toMillis(1),
            ),
            createSearchFlashSale(
                token = "fs_3",
                brandToken = brandToken,
                expireAt = currentTimeMillis + TimeUnit.HOURS.toMillis(12),
            ),
        )
        val brands = mapOf(brandToken to SearchFlashSaleBrand(name = "Multi Brand"))

        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                flashSales = flashSales,
                brandsByToken = brands,
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                    pageCount = 1,
                ),
            ),
        )

        val response = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                ),
            ),
        )

        assertThat(response.layoutComponents).isNotNull()
        val components = response.layoutComponents!!.components
        assertThat(components).hasSize(3)

        // Verify tile positions are sequential
        val tilePositions = components.map { it.tileWrapperComponent!!.tile!!.loggingData!!.tilePosition }
        assertThat(tilePositions).containsExactly(0, 1, 2)

        // Verify tile tokens match
        val tileTokens = components.map { it.tileWrapperComponent!!.tile!!.loggingData!!.instanceIdentifier }
        assertThat(tileTokens).containsExactly("fs_1", "fs_2", "fs_3")

        // Verify flow layout is configured
        assertThat(response.layoutComponents!!.layout).isNotNull()
        assertThat(response.layoutComponents!!.layout!!.flowLayout).isNotNull()
    }

    @Test
    fun `can fetch flash sales filters`() {
        val filterSections = listOf(
            FilterSection(
                fieldName = FilterSection.FieldName.SORTING,
                displayName = "Sort by",
                options = listOf(
                    FilterOption(
                        key = "featured",
                        displayName = "Featured",
                    ),
                    FilterOption(
                        key = "newest",
                        displayName = "Newest",
                    ),
                    FilterOption(
                        key = "ending_soon",
                        displayName = "Ending Soon",
                    ),
                ),
            ),
            FilterSection(
                fieldName = FilterSection.FieldName.CATEGORY,
                displayName = "Category",
                options = listOf(
                    FilterOption(
                        key = "category_home_decor",
                        displayName = "Home Decor",
                    ),
                ),
            ),
        )

        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                filterSections = filterSections,
                totalResults = 15,
                formattedTotalResults = "15",
            ),
        )

        val request = GetFlashSalesPageSDUIFiltersRequest(
            filterKeys = listOf("category_home_decor"),
        )

        val response = retailer.getFlashSalesFilters(request)

        assertThat(response.totalResultsCount).isEqualTo(15)
        assertThat(response.formattedTotalResultsCount).isEqualTo("15")
        assertThat(response.filterSections).hasSize(2)
        assertThat(response.filterSections.map { it.fieldName })
            .containsExactly(FilterSection.FieldName.SORTING, FilterSection.FieldName.CATEGORY)
    }

    @Test
    fun `returns empty filter sections when total results is zero`() {
        val filterSections = listOf(
            FilterSection(
                fieldName = FilterSection.FieldName.SORTING,
                displayName = "Sort by",
                options = listOf(
                    FilterOption(
                        key = "featured",
                        displayName = "Featured",
                    ),
                ),
            ),
        )

        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                filterSections = filterSections,
                totalResults = 0,
                formattedTotalResults = "0",
            ),
        )

        val request = GetFlashSalesPageSDUIFiltersRequest(
            filterKeys = listOf("category_home_decor"),
        )

        val response = retailer.getFlashSalesFilters(request)

        assertThat(response.totalResultsCount).isEqualTo(0)
        assertThat(response.formattedTotalResultsCount).isEqualTo("0")
        assertThat(response.filterSections).isEmpty()
    }

    @Test
    fun `logs error when total results is null in filters response`() {
        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                filterSections = listOf(),
                totalResults = null,
                formattedTotalResults = null,
            ),
        )

        val request = GetFlashSalesPageSDUIFiltersRequest()

        retailer.getFlashSalesFilters(request)

        with(TestErrorAppender.takeLastEntryContaining { it.message == "Failed to fetch flash sales filters" }!!) {
            assertThat(metadata["faire.filterSections"] as? List<*>).isEmpty()
            assertThat(metadata["faire.totalResults"]).isEqualTo("null")
            assertThat(metadata["faire.formattedTotalResults"]).isEqualTo("null")
        }
    }

    @Test
    fun `flash sale tile displays all expected content`() {
        val flashSaleToken = "fs_tile_test"
        val brandToken = "b_tile_test"
        val brandName = "Artisan Collective"
        val currentTimeMillis = clock.currentTimeMillis()

        searchServiceClient.setFlashSalesResponse(
            FlashSalesSearchResponse(
                flashSales = listOf(
                    createSearchFlashSale(
                        token = flashSaleToken,
                        brandToken = brandToken,
                        discountPercentage = 40L,
                        originalPrice = moneyOf(10000L, CurrencyUnit.USD),
                        expireAt = currentTimeMillis + TimeUnit.DAYS.toMillis(2),
                        items = listOf(
                            createSearchFlashSaleItem(quantity = 5L),
                            createSearchFlashSaleItem(quantity = 3L),
                        ),
                    ),
                ),
                brandsByToken = mapOf(brandToken to SearchFlashSaleBrand(name = brandName)),
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                    pageCount = 1,
                ),
            ),
        )

        val response = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 1),
            ),
        )

        val tile = response.layoutComponents!!.components.single()
            .tileWrapperComponent!!.tile!!
        val flashSaleTile = tile.sduiFlashSaleTile!!

        // Verify logging data and navigation
        assertThat(tile.loggingData?.instanceIdentifier).isEqualTo(flashSaleToken)
        assertThat(tile.loggingData?.tilePosition).isEqualTo(0)
        assertThat(tile.onClick.single().navigate!!.link).contains(flashSaleToken)

        // Verify brand name
        assertThat(flashSaleTile.collectionName?.slateTextSegments?.firstOrNull()?.content).isEqualTo(brandName)

        // Verify price-related fields
        assertThat(flashSaleTile.priceText).isNotNull()
        assertThat(flashSaleTile.originalPriceText).isNotNull()
        assertThat(flashSaleTile.discountText).isNotNull()

        // Verify time remaining badge
        assertThat(flashSaleTile.tileBadge).isNotNull()
        assertThat(flashSaleTile.tileBadge!!.displayToUser).isTrue()
        assertThat(flashSaleTile.tileBadge!!.style?.badgeMessage).isNotNull()

        // Verify item count
        assertThat(flashSaleTile.itemCountText).isNotNull()
    }

    @Test
    fun `SEASONAL_SALE source has no banner and returns correct tiles`() {
        val flashSaleToken = "fs_warehouse"
        val brandToken = "b_warehouse_brand"
        val currentTimeMillis = clock.currentTimeMillis()
        val paginationData = RequestPaginationData(
            pageNumber = 1,
            pageSize = 20,
        )

        searchServiceClient.setFlashSalesResponseForRequest(
            request = FlashSalesSearchRequest(
                paginationData = paginationData,
                returnFilterSections = false,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
                returnRetrievalAndRankingDebugInfo = false,
            ),
            response = FlashSalesSearchResponse(
                flashSales = listOf(
                    createSearchFlashSale(
                        token = flashSaleToken,
                        brandToken = brandToken,
                        expireAt = currentTimeMillis + TimeUnit.DAYS.toMillis(2),
                    ),
                ),
                brandsByToken = mapOf(
                    brandToken to SearchFlashSaleBrand(name = "Warehouse Brand"),
                ),
                paginationData = PaginationData(
                    pageNumber = 1,
                    pageSize = 20,
                    pageCount = 1,
                ),
            ),
        )

        // Verify view layout has no banner for warehouse sale page
        val viewLayout = retailer.getFlashSalesViewLayout(
            source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
        ).viewLayout!!

        assertThat(viewLayout.content).hasSize(1)
        val filterableSection = viewLayout.content.single()
        assertThat(filterableSection.filterablePaginatedSection).isNotNull()
        assertThat(filterableSection.loggingData?.sectionPosition).isEqualTo(1)

        // Verify filtered components returns correct tiles
        val response = retailer.getFlashSalesFilteredComponents(
            GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
            ),
        )

        assertThat(response.layoutComponents).isNotNull()
        assertThat(response.layoutComponents!!.components).hasSize(1)
        val tile = response.layoutComponents!!.components.single()
            .tileWrapperComponent!!.tile!!
        assertThat(tile.loggingData?.instanceIdentifier).isEqualTo("fs_warehouse")
    }

    @Test
    fun `filters use SEASONAL_SALE source when specified`() {
        val filterSections = listOf(
            FilterSection(
                fieldName = FilterSection.FieldName.SORTING,
                displayName = "Sort by",
                options = listOf(
                    FilterOption(
                        key = "featured",
                        displayName = "Featured",
                    ),
                ),
            ),
        )

        searchServiceClient.setFlashSalesResponseForRequest(
            request = FlashSalesSearchRequest(
                filterKeys = listOf("category_home_decor"),
                returnFilterSections = true,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
            ),
            response = FlashSalesSearchResponse(
                filterSections = filterSections,
                totalResults = 5,
                formattedTotalResults = "5",
            ),
        )

        val response = retailer.getFlashSalesFilters(
            GetFlashSalesPageSDUIFiltersRequest(
                filterKeys = listOf("category_home_decor"),
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
            ),
        )

        assertThat(response.totalResultsCount).isEqualTo(5)
        assertThat(response.filterSections).hasSize(1)
    }

    private fun createSearchFlashSale(
        token: String,
        brandToken: String,
        discountPercentage: Long = 50L,
        originalPrice: FaireMoney? = moneyOf(10000L, CurrencyUnit.USD),
        expireAt: Long,
        items: List<SearchFlashSaleItem> = listOf(createSearchFlashSaleItem()),
    ): SearchFlashSale {
        return SearchFlashSale(
            token = token,
            brandToken = brandToken,
            discountPercentage = discountPercentage,
            originalPrice = originalPrice,
            expireAt = expireAt,
            items = items,
        )
    }

    private fun createSearchFlashSaleItem(
        quantity: Long = 1L,
    ): SearchFlashSaleItem {
        return SearchFlashSaleItem(
            productToken = "p_test_product",
            productImage = Image(
                url = "https://example.com/image.jpg",
                altText = "Product image",
            ),
            quantity = quantity,
        )
    }
}
