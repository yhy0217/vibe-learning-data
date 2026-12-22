package com.faire.flash_sales

import com.faire.common.RetailerToken
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.ImpressionsRecorder
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.Component
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.FlashSalesSearchRequest
import com.faire.proto.data.FlashSalesSearchResponse
import com.faire.proto.data.GetFlashSalesPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetFlashSalesPageSDUIFiltersRequest
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.PaginationData
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SearchFlashSale
import com.faire.proto.data.SearchFlashSaleBrand
import com.faire.proto.data.Spacing
import com.faire.proto.layout.LayoutRetailer
import com.faire.search.SearchFlashSalesClient
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FLASH_SALES)
internal class FlashSalesPageFetcherTest {

    private val mockBannerProvider = mockk<FlashSalesPageBannerProvider>()
    private val mockBannerComponent = mockk<Component>()
    private val mockFlashSalesPageBuilder = mockk<FlashSalesPageBuilder>()
    private val mockImpressionsRecorder = mockk<ImpressionsRecorder>()
    private val mockSearchFlashSalesClient = mockk<SearchFlashSalesClient>()
    private val mockActionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val mockRetailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockStringTranslator = mockk<StringTranslator>()
    private val mockWarehouseSaleManager = mockk<WarehouseSaleManager>()
    private val mockWireCache = mockk<WireCache>()
    private val mockSettings = mockk<Settings>()
    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>()

    private lateinit var fetcher: FlashSalesPageFetcher

    @BeforeEach
    fun setUp() {
        every { mockBannerProvider.createBanner(requestId = any(), isWarehouseSale = any()) } returns mockBannerComponent
        every { mockActionScopedRequestInformation.getIfInScope()?.isMobileApp } returns false
        every { mockRetailerTokenProvider.getIfInScope() } returns RetailerToken("r_test_retailer".toToken())
        every { mockSessionDataProvider.get() } returns null
        every { mockStringTranslator.get(any()) } returns "translated"
        every { mockStringTranslator.get(any<String>(), any<Any>()) } returns "translated"
        every {
            mockImpressionsRecorder.recordFlashSales(
                flashSales = any(),
                request = any<FlashSalesSearchRequest>(),
                path = any(),
                requestId = any(),
            )
        } returns Unit

        // Default: warehouse sale is off
        every { mockWarehouseSaleManager.isSaleOn() } returns false
        every { mockSettings.get(SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER) } returns false
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(any()) } returns false

        mockkObject(ComponentContainerDefinitionConverter)
        every {
            ComponentContainerDefinitionConverter.getComponentContainerDefinition(any())
        } returns null

        fetcher = FlashSalesPageFetcher(
            flashSalesPageBannerProvider = mockBannerProvider,
            flashSalesPageBuilder = mockFlashSalesPageBuilder,
            impressionsRecorder = mockImpressionsRecorder,
            searchFlashSalesClient = mockSearchFlashSalesClient,
            actionScopedRequestInformation = mockActionScopedRequestInformation,
            retailerTokenProvider = mockRetailerTokenProvider,
            sessionDataProvider = mockSessionDataProvider,
            stringTranslator = mockStringTranslator,
            warehouseSaleManager = mockWarehouseSaleManager,
            wireCache = mockWireCache,
            settings = mockSettings,
            headerCommunityComponentResolver = headerCommunityComponentResolver,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Nested
    inner class GetViewLayout {
        @Test
        fun `returns ViewLayout with correct top-level properties`() {
            val result = fetcher.getViewLayout()

            assertThat(result.id).isNotEmpty()
            assertThat(result.loggingData?.viewDisplayPage).isEqualTo(DisplayPageType.FLASH_SALES_PAGE)
            assertThat(result.loggingData?.containerIdentifier).isEqualTo("flash_sales_page")
            assertThat(result.content).hasSize(2)
            val ids = result.content.map { it.id }
            assertThat(ids[0]).isNotEqualTo(ids[1])
            assertThat(ids).allMatch { it!!.isNotEmpty() }
        }

        @Test
        fun `banner section has correct structure and styling`() {
            val flashSaleBanner = mockk<Component>()
            every {
                mockBannerProvider.createBanner(requestId = any(), isWarehouseSale = false)
            } returns flashSaleBanner

            val result = fetcher.getViewLayout()

            val bannerSection = result.content[0]
            assertThat(bannerSection.layoutSection).isNotNull()
            assertThat(bannerSection.loggingData?.sectionType).isEqualTo(LayoutSection::class.java.simpleName)
            assertThat(bannerSection.loggingData?.sectionPosition).isEqualTo(1)
            assertThat(bannerSection.layoutSection?.components).hasSize(1)
            assertThat(bannerSection.layoutSection?.components?.first()).isEqualTo(flashSaleBanner)
            assertThat(bannerSection.isRequiredForInteractivity).isFalse()
            assertThat(bannerSection.style?.responsiveHorizontalPadding?.mobileAndAbove)
                .isEqualTo(Spacing.SPACING_NONE)
        }

        @Test
        fun `filterable paginated section has correct structure and styling`() {
            val result = fetcher.getViewLayout()

            val filterableSection = result.content[1]
            assertThat(filterableSection.filterablePaginatedSection).isNotNull()
            assertThat(filterableSection.loggingData?.sectionType)
                .isEqualTo(FilterablePaginatedSection::class.java.simpleName)
            assertThat(filterableSection.loggingData?.sectionPosition).isEqualTo(2)
            assertThat(filterableSection.isRequiredForInteractivity).isTrue()
            assertThat(filterableSection.filterablePaginatedSection?.interPageSpacing?.mobileAndAbove)
                .isEqualTo(Spacing.XS)
            val filterBarConfig = filterableSection.filterablePaginatedSection?.filterBarConfiguration
            assertThat(filterBarConfig).isNotNull()
            assertThat(filterBarConfig?.loggingData?.componentType)
                .isEqualTo("FilterBarComponent")
            assertThat(filterBarConfig?.loggingData?.componentName).isEqualTo("FILTER_BAR_COMPONENT")
            assertThat(filterBarConfig?.filterBarMode)
                .isEqualTo(FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STICKY)
        }

        @Test
        fun `filterable paginated section runs edge to edge on the app when grid immersion is enabled`() {
            val retailerSessionData = mockk<RetailerSessionData>()
            every { mockSessionDataProvider.get() } returns retailerSessionData
            every { mockActionScopedRequestInformation.getIfInScope()?.isMobileApp } returns true
            every { mockSettings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns true

            val result = fetcher.getViewLayout()

            assertThat(result.content[1].style?.responsiveHorizontalPadding)
                .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
        }

        @Test
        fun `filterable paginated section is padded on the app when grid immersion is disabled`() {
            val retailerSessionData = mockk<RetailerSessionData>()
            every { mockSessionDataProvider.get() } returns retailerSessionData
            every { mockActionScopedRequestInformation.getIfInScope()?.isMobileApp } returns true
            every { mockSettings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false

            val result = fetcher.getViewLayout()

            assertThat(result.content[1].style?.responsiveHorizontalPadding).isEqualTo(
                ResponsiveSpacing(
                    mobileAndAbove = Spacing.R,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.SPACING_NONE,
                ),
            )
        }

        @Test
        fun `filterable paginated section is padded on web even when grid immersion is enabled`() {
            val retailerSessionData = mockk<RetailerSessionData>()
            every { mockSessionDataProvider.get() } returns retailerSessionData
            every { mockSettings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns true

            val result = fetcher.getViewLayout()

            assertThat(result.content[1].style?.responsiveHorizontalPadding?.mobileAndAbove).isEqualTo(Spacing.R)
        }

        @Test
        fun `returns ViewLayout without banner when query is populated`() {
            val result = fetcher.getViewLayout(query = "candles")

            assertThat(result.content).hasSize(1)
            val filterableSection = result.content[0]
            with(filterableSection) {
                assertThat(filterablePaginatedSection).isNotNull()
                assertThat(layoutSection).isNull()
            }
        }

        @Test
        fun `returns ViewLayout with banner when query is blank`() {
            val result = fetcher.getViewLayout(query = "")

            assertThat(result.content).hasSize(2)
            val bannerSection = result.content[0]
            assertThat(bannerSection.layoutSection).isNotNull()
            assertThat(bannerSection.layoutSection?.components?.first()).isEqualTo(mockBannerComponent)
        }

        @Test
        fun `filterable section position is 1 when query is populated and banner is excluded`() {
            val result = fetcher.getViewLayout(query = "search term")

            assertThat(result.content).hasSize(1)
            val filterableSection = result.content[0]
            assertThat(filterableSection.loggingData?.sectionPosition).isEqualTo(1)
        }

        @Test
        fun `shows no banner when source is SEASONAL_SALE`() {
            val result = fetcher.getViewLayout(source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE)

            assertThat(result.content).hasSize(1)
            assertThat(result.content[0].filterablePaginatedSection).isNotNull()
            assertThat(result.content[0].loggingData?.sectionPosition).isEqualTo(1)
        }

        @Test
        fun `shows flash sale banner when sale is off`() {
            val flashSaleBanner = mockk<Component>()
            every {
                mockBannerProvider.createBanner(requestId = any(), isWarehouseSale = false)
            } returns flashSaleBanner

            val result = fetcher.getViewLayout()

            assertThat(result.content[0].layoutSection?.components?.first()).isEqualTo(flashSaleBanner)
        }

        @Test
        fun `shows warehouse sale banner when sale is on and retailer is eligible`() {
            val retailerToken = "r_test_retailer".toToken<TokenType.RETAILER>()
            val layoutRetailer = LayoutRetailer(
                token = retailerToken.id,
                ownerUserToken = "u_test_owner",
                countryCode = "USA",
                createdAtMillis = 1609459200000L,
            )
            every { mockRetailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)
            every { mockWarehouseSaleManager.isSaleOn() } returns true
            every { mockSettings.get(SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER) } returns true
            every { mockWireCache.getRetailer(retailerToken) } returns layoutRetailer
            every {
                mockWarehouseSaleManager.isRetailerEligibleForWarehouseSale(
                    retailerOwnerUserToken = any(),
                    retailerCountry = any(),
                    retailerCreatedAt = any(),
                    restrictNewRetailers = false,
                )
            } returns true

            val warehouseBanner = mockk<Component>()
            every {
                mockBannerProvider.createBanner(requestId = any(), isWarehouseSale = true)
            } returns warehouseBanner

            val result = fetcher.getViewLayout()

            assertThat(result.content).hasSize(2)
            assertThat(result.content[0].layoutSection?.components?.first()).isEqualTo(warehouseBanner)
        }

        @Test
        fun `shows no banner when sale is on but killswitch is off`() {
            every { mockWarehouseSaleManager.isSaleOn() } returns true
            every { mockSettings.get(SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER) } returns false

            val result = fetcher.getViewLayout()

            assertThat(result.content).hasSize(1)
            assertThat(result.content[0].filterablePaginatedSection).isNotNull()
        }

        @Test
        fun `shows no banner when sale is on but retailer is not eligible`() {
            val retailerToken = "r_test_retailer".toToken<TokenType.RETAILER>()
            val layoutRetailer = LayoutRetailer(
                token = retailerToken.id,
                ownerUserToken = "u_test_owner",
                countryCode = "USA",
                createdAtMillis = 1609459200000L,
            )
            every { mockRetailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)
            every { mockWarehouseSaleManager.isSaleOn() } returns true
            every { mockSettings.get(SEASONAL_WAREHOUSE_SALE_SHOW_CATNAV_BANNER) } returns true
            every { mockWireCache.getRetailer(retailerToken) } returns layoutRetailer
            every {
                mockWarehouseSaleManager.isRetailerEligibleForWarehouseSale(
                    retailerOwnerUserToken = any(),
                    retailerCountry = any(),
                    retailerCreatedAt = any(),
                    restrictNewRetailers = false,
                )
            } returns false

            val result = fetcher.getViewLayout()

            assertThat(result.content).hasSize(1)
            assertThat(result.content[0].filterablePaginatedSection).isNotNull()
        }
    }

    @Nested
    inner class GetFilteredComponents {
        private val paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20)
        private val flashSale = SearchFlashSale(token = "fs_test", brandToken = "b_test")
        private val brand = SearchFlashSaleBrand(name = "Test Brand")
        private val responsePaginationData = PaginationData(pageNumber = 1, pageSize = 20, pageCount = 5)
        private val mockLayoutComponents = mockk<LayoutComponents>()

        @Test
        fun `passes flash sales and brands to page builder`() {
            val searchResponse = FlashSalesSearchResponse(
                flashSales = listOf(flashSale),
                brandsByToken = mapOf("b_test" to brand),
                paginationData = responsePaginationData,
            )
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns searchResponse
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(
                    flashSales = listOf(flashSale),
                    brands = mapOf("b_test" to brand),
                    isMobileApp = false,
                    requestId = any(),
                )
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            val result = fetcher.getFilteredComponents(request)

            assertThat(result.layoutComponents).isEqualTo(mockLayoutComponents)
        }

        @Test
        fun `records flash sale impressions when results are present`() {
            var capturedRecordPath: String? = null
            var capturedRecordFlashSales: Collection<SearchFlashSale>? = null
            var capturedRecordRequestId: String? = null

            every {
                mockImpressionsRecorder.recordFlashSales(
                    flashSales = any(),
                    request = any<FlashSalesSearchRequest>(),
                    path = any(),
                    requestId = any(),
                )
            } answers {
                capturedRecordFlashSales = firstArg()
                capturedRecordPath = thirdArg()
                capturedRecordRequestId = arg(3)
            }

            val searchResponse = FlashSalesSearchResponse(
                flashSales = listOf(flashSale),
                brandsByToken = mapOf("b_test" to brand),
                paginationData = responsePaginationData,
            )
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns searchResponse
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any())
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf("category:home", "sorting:newest"),
            )

            fetcher.getFilteredComponents(request)

            assertThat(capturedRecordFlashSales).containsExactly(flashSale)
            assertThat(capturedRecordPath).startsWith("/sdui/flash-sale/search")
            assertThat(capturedRecordRequestId).isNotNull().isNotEmpty()
        }

        @Test
        fun `does not record impressions when search returns empty results`() {
            var recordFlashSalesCalled = false

            every {
                mockImpressionsRecorder.recordFlashSales(
                    flashSales = any(),
                    request = any<FlashSalesSearchRequest>(),
                    path = any(),
                    requestId = any(),
                )
            } answers {
                recordFlashSalesCalled = true
            }

            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse()

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            fetcher.getFilteredComponents(request)

            assertThat(recordFlashSalesCalled).isFalse()
        }

        @Test
        fun `does not record impressions when all flash sales have null tokens`() {
            var recordFlashSalesCalled = false

            every {
                mockImpressionsRecorder.recordFlashSales(
                    flashSales = any(),
                    request = any<FlashSalesSearchRequest>(),
                    path = any(),
                    requestId = any(),
                )
            } answers {
                recordFlashSalesCalled = true
            }

            val searchResponse = FlashSalesSearchResponse(
                flashSales = listOf(
                    SearchFlashSale(token = null, brandToken = "b_test"),
                    SearchFlashSale(token = "fs_test", brandToken = null),
                ),
                brandsByToken = mapOf("b_test" to brand),
                paginationData = responsePaginationData,
            )
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns searchResponse
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any())
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            fetcher.getFilteredComponents(request)

            assertThat(recordFlashSalesCalled).isFalse()
        }

        @Test
        fun `builds event path with page number, categories, and sort order`() {
            var capturedPath: String? = null

            every {
                mockImpressionsRecorder.recordFlashSales(
                    flashSales = any(),
                    request = any<FlashSalesSearchRequest>(),
                    path = any(),
                    requestId = any(),
                )
            } answers {
                capturedPath = thirdArg()
            }

            val searchResponse = FlashSalesSearchResponse(
                flashSales = listOf(flashSale),
                brandsByToken = mapOf("b_test" to brand),
                paginationData = responsePaginationData,
            )
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns searchResponse
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any())
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = RequestPaginationData(pageNumber = 3, pageSize = 20),
                filterKeys = listOf("category:home", "category:kitchen", "sorting:newest"),
            )

            fetcher.getFilteredComponents(request)

            assertThat(capturedPath)
                .isEqualTo("/sdui/flash-sale/search/page-number/3/categories/home/kitchen/sort-by/newest")
        }

        @Test
        fun `returns generic no-results component when search returns empty without query or filters`() {
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse()
            every { mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any()) } returns null

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            val result = fetcher.getFilteredComponents(request)

            with(result.layoutComponents!!.components.single()) {
                assertThat(headerComponent).isNotNull()
                assertThat(headerComponent?.subTitle?.text).isEmpty()
                assertThat(headerComponent?.subTitle?.suffixCTA).isNull()
            }
        }

        @Test
        @Suppress("DEPRECATION")
        fun `returns query no-results component when search returns empty with query but no filters`() {
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse()
            every { mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any()) } returns null

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                pageIdentifier = PageIdentifier(
                    searchQuery = PageIdentifier.SearchQuery(query = "candles"),
                ),
            )

            val result = fetcher.getFilteredComponents(request)

            with(result.layoutComponents!!.components.single()) {
                assertThat(headerComponent).isNotNull()
                assertThat(headerComponent?.subTitle?.suffixCTA).isNull()
            }
        }

        @Test
        fun `returns no-results component with clear filters CTA when search returns empty with filters`() {
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse()
            every { mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any()) } returns null

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf("category:home"),
            )

            val result = fetcher.getFilteredComponents(request)

            with(result.layoutComponents!!.components.single()) {
                assertThat(headerComponent).isNotNull()
                assertThat(headerComponent?.subTitle?.suffixCTA).isEqualTo("translated")
                assertThat(headerComponent?.subTitle?.suffixCTAOnClick).hasSize(1)
                assertThat(headerComponent?.subTitle?.suffixCTAOnClick?.first()?.clearFilter)
                    .isEqualTo(ClearFilterAction())
            }
        }

        @Test
        fun `returns community no-results component with clear filters action when header community component is enabled`() {
            val retailerSessionData = mockk<RetailerSessionData>()
            every { mockSessionDataProvider.get() } returns retailerSessionData
            every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(retailerSessionData) } returns true
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse()

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                filterKeys = listOf("category:home"),
            )

            val result = fetcher.getFilteredComponents(request)

            with(result.layoutComponents!!.components.single()) {
                assertThat(headerComponent).isNull()
                assertThat(loggingData!!.componentName).isEqualTo("NO_RESULTS_HEADER_COMPONENT")
                val headerText = headerCommunityComponent!!.text!!
                assertThat(headerText.title!!.slateTextSegments.single().content).isEqualTo("translated")
                assertThat(headerText.subtitle).isEqualTo("translated")
                assertThat(headerText.subtitleActionLabel).isEqualTo("translated")
                assertThat(headerText.subtitleActionOnClick).containsExactly(Action(clearFilter = ClearFilterAction()))
            }
        }

        @Test
        fun `returns null layout components when search returns results but builder drops them all`() {
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse(
                flashSales = listOf(flashSale),
                brandsByToken = mapOf("b_test" to brand),
            )
            every { mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any()) } returns null

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            val result = fetcher.getFilteredComponents(request)

            assertThat(result.layoutComponents).isNull()
        }

        @Test
        fun `passes isMobileApp true when request is from mobile app`() {
            every { mockActionScopedRequestInformation.getIfInScope()?.isMobileApp } returns true
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse(
                flashSales = listOf(flashSale),
                brandsByToken = mapOf("b_test" to brand),
            )
            // Only match when isMobileApp = true; will fail if called with false
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(
                    flashSales = listOf(flashSale),
                    brands = mapOf("b_test" to brand),
                    isMobileApp = true,
                    requestId = any(),
                )
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            val result = fetcher.getFilteredComponents(request)

            assertThat(result.layoutComponents).isEqualTo(mockLayoutComponents)
        }

        @Test
        fun `returns empty retrieval debug info queries when returnDebugInfo is not set`() {
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse()
            every { mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any()) } returns null

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            val result = fetcher.getFilteredComponents(request)

            assertThat(result.retrievalDebugInfoQueries).isEmpty()
        }

        @Test
        fun `uses SEASONAL_SALE source when specified in request`() {
            var capturedSearchRequest: FlashSalesSearchRequest? = null
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } answers {
                capturedSearchRequest = firstArg()
                FlashSalesSearchResponse(
                    flashSales = listOf(flashSale),
                    brandsByToken = mapOf("b_test" to brand),
                    paginationData = responsePaginationData,
                )
            }
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any())
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
            )

            fetcher.getFilteredComponents(request)

            assertThat(capturedSearchRequest?.source)
                .isEqualTo(FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE)
        }

        @Test
        fun `defaults to LANDING_PAGE source when not specified in request`() {
            var capturedSearchRequest: FlashSalesSearchRequest? = null
            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } answers {
                capturedSearchRequest = firstArg()
                FlashSalesSearchResponse()
            }

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
            )

            fetcher.getFilteredComponents(request)

            assertThat(capturedSearchRequest?.source)
                .isEqualTo(FlashSalesSearchRequest.FlashSalesSearchSource.LANDING_PAGE)
        }

        @Test
        fun `uses warehouse sale event path prefix for SEASONAL_SALE source`() {
            var capturedPath: String? = null
            every {
                mockImpressionsRecorder.recordFlashSales(
                    flashSales = any(),
                    request = any<FlashSalesSearchRequest>(),
                    path = any(),
                    requestId = any(),
                )
            } answers {
                capturedPath = thirdArg()
            }

            every { mockSearchFlashSalesClient.fetchFlashSales(any()) } returns FlashSalesSearchResponse(
                flashSales = listOf(flashSale),
                brandsByToken = mapOf("b_test" to brand),
                paginationData = responsePaginationData,
            )
            every {
                mockFlashSalesPageBuilder.buildLayoutComponents(any(), any(), any(), any())
            } returns mockLayoutComponents

            val request = GetFlashSalesPageSDUIFilteredComponentsRequest(
                paginationData = paginationData,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
            )

            fetcher.getFilteredComponents(request)

            assertThat(capturedPath).startsWith("/sdui/warehouse-sale/search")
        }
    }

    @Nested
    inner class GetFilters {
        private val filterKeys = listOf("filter_key_1", "filter_key_2")
        private val filterSection = FilterSection(fieldName = FilterSection.FieldName.SORTING)

        @Test
        fun `returns filter sections from search response`() {
            val searchResponse = FlashSalesSearchResponse(
                filterSections = listOf(filterSection),
                totalResults = 10,
                formattedTotalResults = "10",
            )
            every { mockSearchFlashSalesClient.fetchFlashSalesFilters(any()) } returns searchResponse

            val request = GetFlashSalesPageSDUIFiltersRequest(filterKeys = filterKeys)

            val result = fetcher.getFilters(request)

            assertThat(result.filterSections).containsExactly(filterSection)
            assertThat(result.totalResultsCount).isEqualTo(10)
            assertThat(result.formattedTotalResultsCount).isEqualTo("10")
        }

        @Test
        fun `returns empty filter sections when total results is zero`() {
            val searchResponse = FlashSalesSearchResponse(
                filterSections = listOf(filterSection),
                totalResults = 0,
                formattedTotalResults = "0",
            )
            every { mockSearchFlashSalesClient.fetchFlashSalesFilters(any()) } returns searchResponse

            val request = GetFlashSalesPageSDUIFiltersRequest(filterKeys = filterKeys)

            val result = fetcher.getFilters(request)

            assertThat(result.filterSections).isEmpty()
            assertThat(result.totalResultsCount).isEqualTo(0)
        }

        @Test
        fun `returns filter sections when total results is null`() {
            val searchResponse = FlashSalesSearchResponse(
                filterSections = listOf(filterSection),
                totalResults = null,
            )
            every { mockSearchFlashSalesClient.fetchFlashSalesFilters(any()) } returns searchResponse

            val request = GetFlashSalesPageSDUIFiltersRequest(filterKeys = filterKeys)

            val result = fetcher.getFilters(request)

            assertThat(result.filterSections).containsExactly(filterSection)
            assertThat(result.totalResultsCount).isNull()
        }

        @Test
        fun `uses SEASONAL_SALE source when specified in filters request`() {
            var capturedSearchRequest: FlashSalesSearchRequest? = null
            every { mockSearchFlashSalesClient.fetchFlashSalesFilters(any()) } answers {
                capturedSearchRequest = firstArg()
                FlashSalesSearchResponse(
                    filterSections = listOf(filterSection),
                    totalResults = 10,
                    formattedTotalResults = "10",
                )
            }

            val request = GetFlashSalesPageSDUIFiltersRequest(
                filterKeys = filterKeys,
                source = FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE,
            )

            fetcher.getFilters(request)

            assertThat(capturedSearchRequest?.source)
                .isEqualTo(FlashSalesSearchRequest.FlashSalesSearchSource.SEASONAL_SALE)
        }

        @Test
        fun `defaults to LANDING_PAGE source when not specified in filters request`() {
            var capturedSearchRequest: FlashSalesSearchRequest? = null
            every { mockSearchFlashSalesClient.fetchFlashSalesFilters(any()) } answers {
                capturedSearchRequest = firstArg()
                FlashSalesSearchResponse(
                    filterSections = listOf(filterSection),
                    totalResults = 10,
                    formattedTotalResults = "10",
                )
            }

            val request = GetFlashSalesPageSDUIFiltersRequest(filterKeys = filterKeys)

            fetcher.getFilters(request)

            assertThat(capturedSearchRequest?.source)
                .isEqualTo(FlashSalesSearchRequest.FlashSalesSearchSource.LANDING_PAGE)
        }
    }
}
