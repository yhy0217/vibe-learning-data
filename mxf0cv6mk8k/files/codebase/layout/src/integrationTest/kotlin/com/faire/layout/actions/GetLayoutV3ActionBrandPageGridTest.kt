package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.Clock
import com.faire.events.ContainerOrderJoinAssertions
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetBrandPageRefinementsRequest
import com.faire.proto.data.GetBrandPageRefinementsResponse
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.logging.Surface
import com.faire.retailers.EventSubscriptionEvent
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.test.Requirement
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
@MiskTest(startService = true)
internal class GetLayoutV3ActionBrandPageGridTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var activeBrand: BrandEvent
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        activeBrand = testSetupHelper.createBrand()
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `returns ViewLayout with one FilterablePaginatedSection when setting is on and brand is active`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, true)
        val viewLayout = retailerUser.getBrandPageGridSDUI(
            brandToken = activeBrand.token,
            surface = GetBrandPageSDUIFilteredComponentsRequest.Surface.LANDING,
        )
        assertThat(viewLayout.content).hasSize(1)
        assertThat(viewLayout.content[0].filterablePaginatedSection).isNotNull()
        assertThat(viewLayout.content[0].filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode)
            .isEqualTo(FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode.STATIC)
        assertThat(viewLayout.content[0].filterablePaginatedSection!!.pageFetchMode).isEqualTo(
            FilterablePaginatedSection.PageFetchMode(
                automatic = FilterablePaginatedSection.PageFetchMode.Automatic(),
            ),
        )
    }

    @Test
    fun `returns product tiles for brand page filtered components happy path`() {
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = activeBrand.token,
            productTokens = products.map { it.token },
        )

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )

        with(response) {
            assertThat(requestId).isNotBlank()
            assertThat(productTokens).containsExactlyElementsOf(products.map { it.token.id })
            assertThat(paginationData!!.pageNumber).isEqualTo(1L)
            assertThat(paginationData!!.pageSize).isEqualTo(24L)
            assertThat(paginationData!!.totalResults).isEqualTo(3L)

            val tileComponents = layoutComponents!!.components.filter {
                it.tileWrapperComponent?.tile != null
            }
            assertThat(tileComponents).hasSize(3)
            assertThat(tileComponents.map { it.tileWrapperComponent!!.tile!! }).allSatisfy { tile ->
                assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
            }
            assertThat(tileComponents.first().onView.mapNotNull { it.assignSetting?.settingName })
                .contains(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name)
            assertThat(
                tileComponents.drop(1).flatMap { component ->
                    component.onView.mapNotNull { it.assignSetting?.settingName }
                },
            ).doesNotContain(BRAND_PAGE_GRID_SDUI_ENABLED_260706.name)
        }
    }

    @Test
    fun `on the apps, brand page search tiles link to the PDP with the search so it can show Continue your search`() {
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = products.map { it.token })

        val links = actionScopedRequestInformationProvider.asMobileClient {
            gridTileLinks(query = "candles", filterKeys = listOf("category:Home Decor", "sorting:newest"))
        }

        assertThat(links).hasSize(2)
        assertThat(links).allSatisfy { link ->
            with(link.toHttpUrl()) {
                assertThat(queryParameter("bQ")).isEqualTo("candles")
                assertThat(queryParameterValues("bF")).containsExactly("category:Home Decor", "sorting:newest")
                assertThat(queryParameter("requestId")).isNotBlank()
            }
        }
    }

    @Test
    fun `brand grid keeps legacy evaluate tiles when only the search renderable setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        val products = (1..2).map { testSetupHelper.createProductForBrand(activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = activeBrand.token,
            productTokens = products.map { it.token },
        )

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )

        val tiles = response.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile }
        assertThat(tiles).hasSize(2)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
        }
    }

    @Test
    fun `brand grid emits renderable tiles when the evaluate renderable setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val products = (1..2).map { testSetupHelper.createProductForBrand(activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = activeBrand.token,
            productTokens = products.map { it.token },
        )

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )

        val tiles = response.layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile }
        assertThat(tiles).hasSize(2)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.layout).isNotNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
    }

    @Test
    fun `brand grid tiles for a sold out single option product carry the option to subscribe to back in stock`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, true)
        val product = testSetupHelper.createProductForBrand(
            activeBrand.token,
            state = Product.State.SALES_PAUSED,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = activeBrand.token,
            state = Product.State.SALES_PAUSED,
        )
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = listOf(product.token))

        with(getOnlyGridLeanProductTile()) {
            assertThat(quickAdd!!.quickAddOption!!.optionToken).isEqualTo(option.token.id)
            assertThat(this.product!!.isSubscribedToBackInStockNotification).isFalse()
        }

        eventBus.simulatePublish(
            EventSubscriptionEvent(
                version = 1,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                eventIdentifier = option.token.id,
                recipientIdentifier = retailerUser.userToken.id,
                completedAt = null,
                deletedByRecipient = false,
                createdAt = clock.currentDateTime(),
            ),
        )

        assertThat(getOnlyGridLeanProductTile().product!!.isSubscribedToBackInStockNotification).isTrue()
    }

    @Test
    @Requirement("BPIS-29")
    fun `returns product tiles through the feed compiler when infinite scroll is enabled`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, true)
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = activeBrand.token,
            productTokens = products.map { it.token },
        )

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 100L,
        )

        with(response) {
            val tileTokens = layoutComponents!!.components.mapNotNull {
                it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier
            }
            assertThat(tileTokens).containsExactlyElementsOf(products.map { it.token.id })
            assertThat(productTokens).containsExactlyElementsOf(products.map { it.token.id })
            assertThat(paginationData!!.pageSize).isEqualTo(60L)
            assertThat(paginationData!!.totalResults).isEqualTo(3L)
            assertThat(pageFetchMode!!.automatic).isNotNull()
        }
        assertThat(searchServiceClient.getAllPreviousSearchBrandProductsRequests()).hasSize(1)
    }

    @Test
    @Requirement("CPL-1-1", "CPL-12-1")
    fun `records container order for brand page grid pages served by the feed compiler`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, true)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = products.map { it.token })
        impressionTester.clear()

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )

        assertThat(impressionTester.getImpressionRequests().map { it.requestId }).contains(response.requestId)
        assertThat(impressionTester.getContainerPositions()).isNotEmpty().allSatisfy { row ->
            assertThat(row.rootDataFetchId).isEqualTo(response.requestId)
            assertThat(row.pageNumber).isEqualTo(1)
            assertThat(row.surface).isEqualTo(Surface.BRAND_PAGE)
        }
    }

    @Test
    @Requirement("CPL-1-1", "CPL-6-1", "CPL-7-1", "CPL-12-1", "CPL-13-1")
    fun `records container order for brand page grid page 1 joined to its product impressions`() {
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = products.map { it.token })
        impressionTester.clear()

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )

        val containerOrderRows = impressionTester.getContainerPositions()
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isNotEmpty()
        assertThat(productImpressions.map { it.productToken }.distinct()).hasSameSizeAs(productImpressions)
        assertThat(productImpressions.sortedBy { it.position }.map { it.productToken })
            .containsExactlyElementsOf(response.productTokens)
        assertThat(productImpressions.map { it.position })
            .containsExactlyInAnyOrderElementsOf(1..productImpressions.size)
        assertThat(productImpressions).allSatisfy { impression ->
            with(impression) {
                assertThat(requestId).isEqualTo(response.requestId)
                assertThat(productSurfaceContainer).isEqualTo(ProductSurfaceContainer.BRAND_PAGE_PRODUCTS)
            }
        }
        assertThat(containerOrderRows).allSatisfy { row ->
            with(row) {
                assertThat(rootDataFetchId).isEqualTo(response.requestId)
                assertThat(pageNumber).isEqualTo(1)
                assertThat(surface).isEqualTo(Surface.BRAND_PAGE)
                assertThat(containerId).isNotBlank()
            }
        }
        assertThat(containerOrderRows.map { it.layoutViewport }.distinct()).containsExactlyInAnyOrder(
            WebClientSize.MOBILE,
            WebClientSize.TABLET,
            WebClientSize.DESKTOP,
            WebClientSize.XLARGE_DESKTOP,
        )
        containerOrderRows.groupBy { it.layoutViewport }.values.forEach { viewportRows ->
            assertThat(viewportRows.map { it.containerPosition }).containsExactlyElementsOf(1..viewportRows.size)
        }
        ContainerOrderJoinAssertions.assertProductImpressionsJoinContainerOrderRows(
            containerOrderRows = containerOrderRows,
            productImpressions = productImpressions,
            productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
        )
    }

    @Test
    @Requirement("CPL-7-1", "CPL-12-1", "CPL-14-1", "CPL-18-1")
    fun `records container order for brand page grid page 2 with its own page number and page-local positions`() {
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = products.map { it.token })
        impressionTester.clear()

        val pageOne = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 2L,
        )
        val pageTwo = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 2L,
            pageSize = 2L,
        )

        val containerOrderRows = impressionTester.getContainerPositions()
        val pageOneRows = containerOrderRows.filter { it.rootDataFetchId == pageOne.requestId }
        val pageTwoRows = containerOrderRows.filter { it.rootDataFetchId == pageTwo.requestId }
        assertThat(pageOne.requestId).isNotEqualTo(pageTwo.requestId)
        assertThat(pageOneRows).isNotEmpty().allSatisfy { row ->
            assertThat(row.pageNumber).isEqualTo(1)
        }
        assertThat(pageTwoRows).isNotEmpty().allSatisfy { row ->
            assertThat(row.pageNumber).isEqualTo(2)
        }
        pageTwoRows.groupBy { it.layoutViewport }.values.forEach { viewportRows ->
            assertThat(viewportRows.map { it.containerPosition to it.componentCount })
                .containsExactly(1 to pageTwo.productTokens.size)
        }
    }

    @Test
    fun `returns product tile for fully out of stock product on brand page filtered components`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken = activeBrand.token,
            state = Product.State.SALES_PAUSED,
            allowSalesWhenOutOfStock = false,
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = activeBrand.token,
            state = Product.State.SALES_PAUSED,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )

        searchServiceClient.overrideProductsByBrand(
            brand = activeBrand.token,
            productTokens = listOf(product.token),
        )

        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )

        with(response) {
            assertThat(productTokens).containsExactly(product.token.id)

            val tileComponents = layoutComponents?.components.orEmpty().filter {
                it.tileWrapperComponent?.tile != null
            }
            assertThat(tileComponents).hasSize(1)
            assertThat(paginationData!!.totalResults).isEqualTo(tileComponents.size.toLong())
            assertThat(tileComponents.single().tileWrapperComponent!!.tile!!.productTile!!.variant)
                .isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
        }
    }

    @Test
    fun `throws bad request for filtered components when brandToken is missing`() {
        assertThatThrownBy {
            retailerUser.getBrandPageFilteredComponents(brandToken = null, pageNumber = 1L)
        }.isBadRequest()
    }

    @Test
    fun `returns empty refinements response when search returns no refinements`() {
        val response = retailerUser.getBrandPageRefinements(brandToken = activeBrand.token)

        assertThat(response.menu!!.sections).isEmpty()
        assertThat(response.bar!!.refinementPills).isEmpty()
        assertThat(response.totalResultsCount).isNull()
        assertThat(response.formattedTotalResultsCount).isNull()
        assertThat(response.selectedKeyCount).isEqualTo(0)
    }

    @Test
    fun `returns refinement sections in menu and pills in bar with counts`() {
        val refinementSections = listOf(
            RefinementSection(
                singleSelect = RefinementSection.SingleSelect(),
                fieldName = FilterSection.FieldName.WHOLESALE_PRICE,
                displayHeader = "Price",
            ),
        )
        val containerPills = listOf(
            RefinementPill(
                toggle = RefinementPill.Toggle(
                    key = "top_shop",
                    displayName = "Top Shop",
                    state = RefinementPill.State.SELECTED,
                ),
                fieldName = FilterSection.FieldName.TOP_SHOP,
            ),
        )

        searchServiceClient.setBrandPageRefinementsResponse(
            request = GetBrandPageRefinementsRequest(
                brandToken = activeBrand.token.id,
                retailerToken = retailerUser.token.id,
                query = "candles",
                filterKeys = listOf("top_shop"),
            ),
            response = GetBrandPageRefinementsResponse(
                refinementContainer = RefinementContainer(
                    refinementSections = refinementSections,
                    refinementPills = containerPills,
                ),
                totalProductsCount = 42L,
                formattedTotalProductsCount = "42",
                selectedKeyCount = 1,
            ),
        )

        val response = retailerUser.getBrandPageRefinements(
            brandToken = activeBrand.token,
            query = "candles",
            filterKeys = listOf("top_shop"),
        )

        with(response) {
            assertThat(bar!!.refinementPills).isEqualTo(containerPills)
            val firstSection = menu!!.sections.first()
            assertThat(firstSection.fieldName).isEqualTo(FilterSection.FieldName.QUICK_TOGGLES)
            assertThat(firstSection.refinementPillList!!.refinementPills).isEqualTo(containerPills)
            assertThat(firstSection.viewports).containsExactly(WebClientSize.MOBILE, WebClientSize.TABLET)
            assertThat(menu!!.sections.drop(1)).isEqualTo(refinementSections)
            assertThat(totalResultsCount).isEqualTo(42L)
            assertThat(formattedTotalResultsCount).isEqualTo("42")
            assertThat(selectedKeyCount).isEqualTo(1)
        }
    }

    @Test
    fun `throws not found for refinements when setting is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, false)

        assertThatThrownBy {
            retailerUser.getBrandPageRefinements(brandToken = activeBrand.token)
        }.isNotFound()
    }

    @Test
    @Requirement("BPIS-33")
    fun `serves grid shell, filtered components, and refinements to the brand's own user when setting is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, false)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = products.map { it.token })
        stubBrandPreviewRefinements()
        val brandUser = brandUserTesterFactory.create(brandToken = activeBrand.token)

        val viewLayout = brandUser.getBrandPageGridSDUI(brandToken = activeBrand.token)
        val filteredComponents = brandUser.getBrandPageFilteredComponents(brandPreviewFilteredComponentsRequest())
        val refinements = brandUser.getBrandPageRefinements(brandPreviewRefinementsRequest())

        assertThat(viewLayout.content.single().filterablePaginatedSection).isNotNull()
        assertBrandPreviewProducts(filteredComponents, products.map { it.token.id })
        assertThat(refinements.totalResultsCount).isEqualTo(2L)
    }

    @Test
    @Requirement("BPIS-33")
    fun `serves grid shell, filtered components, and refinements to an admin editing as the brand when setting is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, false)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = activeBrand.token) }
        searchServiceClient.overrideProductsByBrand(brand = activeBrand.token, productTokens = products.map { it.token })
        stubBrandPreviewRefinements()
        val adminUser = adminUserTesterFactory.create(editingAsBrandToken = activeBrand.token)

        val viewLayout = adminUser.getBrandPageGridSDUI(brandToken = activeBrand.token)
        val filteredComponents = adminUser.getBrandPageFilteredComponents(brandPreviewFilteredComponentsRequest())
        val refinements = adminUser.getBrandPageRefinements(brandPreviewRefinementsRequest())

        assertThat(viewLayout.content.single().filterablePaginatedSection).isNotNull()
        assertBrandPreviewProducts(filteredComponents, products.map { it.token.id })
        assertThat(refinements.totalResultsCount).isEqualTo(2L)
    }

    @Test
    @Requirement("BPIS-33")
    fun `throws not found when a brand user requests another brand's grid and setting is off`() {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, false)
        val otherBrandUser = brandUserTesterFactory.create(brandToken = testSetupHelper.createBrand().token)

        assertThatThrownBy {
            otherBrandUser.getBrandPageGridSDUI(brandToken = activeBrand.token)
        }.isNotFound()
    }

    @Test
    fun `throws bad request for refinements when brandToken is missing`() {
        assertThatThrownBy {
            retailerUser.getBrandPageRefinements(brandToken = null)
        }.isBadRequest()
    }

    private fun stubBrandPreviewRefinements() {
        searchServiceClient.setBrandPageRefinementsResponse(
            request = GetBrandPageRefinementsRequest(
                brandToken = activeBrand.token.id,
                clientSize = SearchMakerProductsRequest.ClientSize.DESKTOP,
            ),
            response = GetBrandPageRefinementsResponse(
                totalProductsCount = 2L,
                formattedTotalProductsCount = "2",
            ),
        )
    }

    private fun brandPreviewFilteredComponentsRequest(): GetBrandPageSDUIFilteredComponentsRequest {
        return GetBrandPageSDUIFilteredComponentsRequest(
            brandToken = activeBrand.token.id,
            paginationData = RequestPaginationData(pageNumber = 1L, pageSize = 24L),
            clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP,
        )
    }

    private fun brandPreviewRefinementsRequest(): GetBrandPageSDUIRefinementsRequest {
        return GetBrandPageSDUIRefinementsRequest(
            brandToken = activeBrand.token.id,
            clientSize = GetBrandPageSDUIRefinementsRequest.ClientSize.DESKTOP,
        )
    }

    private fun assertBrandPreviewProducts(
        response: GetBrandPageSDUIFilteredComponentsResponse,
        expectedProductTokens: List<String>,
    ) {
        with(response) {
            assertThat(productTokens).containsExactlyElementsOf(expectedProductTokens)
            assertThat(paginationData!!.totalResults).isEqualTo(expectedProductTokens.size.toLong())
            assertThat(paginationData!!.pageCount).isEqualTo(1L)
            val tiles = layoutComponents!!.components.mapNotNull { it.tileWrapperComponent?.tile }
            assertThat(tiles).hasSize(expectedProductTokens.size).allSatisfy { tile ->
                assertThat(tile.renderableProductTile).isNotNull()
            }
        }
    }

    /** PDP links on the brand page grid's product tiles (navigate actions; only the apps get them). */
    private fun gridTileLinks(query: String?, filterKeys: List<String>): List<String> {
        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
            query = query,
            filterKeys = filterKeys,
        )
        return response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile }
            .flatMap { tile -> tile.onClick.mapNotNull { it.navigate?.link } }
    }

    private fun getOnlyGridLeanProductTile(): LeanProductTile {
        val response = retailerUser.getBrandPageFilteredComponents(
            brandToken = activeBrand.token,
            pageNumber = 1L,
            pageSize = 24L,
        )
        return response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product }
            .single()
    }
}
