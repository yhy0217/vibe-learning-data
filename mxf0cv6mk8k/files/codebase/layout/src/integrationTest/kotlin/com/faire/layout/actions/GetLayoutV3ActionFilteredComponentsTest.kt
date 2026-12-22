package com.faire.layout.actions

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.category.NavigationTreeTestFixtures.LayoutOrder
import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.EventSchemaTester
import com.faire.events.TestEventRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.assertNormalSDUIComponent
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.server_driven_ui_converters.components.SDUIHeaderComponentConverter.Companion.CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ClearFilterAction
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement.Type.SIMPLE_TEXT_BANNER
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.NavigationCatNavFilter
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.NavigationTreeNode.NodeContentType
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.TextStyleType.PARAGRAPH
import com.faire.proto.event.EventSchema
import com.faire.scenario.TestScenarioRunner
import com.faire.search.ProductCatNavApiInteractionRecorder.Companion.CATEGORIES_PRODUCT_CAT_NAV_EMPTY_STATE_EVENT
import com.faire.search.RetailerCatnavEngagementEvent
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import com.faire.search.options.MakerValueOption
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 *  These tests are ported from monolith's LayoutApiV2FilteredComponentsTest.
 *
 *  The test function names here match the ones in LayoutApiV2FilteredComponentsTest so we can track what test
 *  coverage is ported.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionFilteredComponentsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var filterFactory: SupportedCatNavFilterKeyFactory

    @Inject
    private lateinit var eventSchemaTester: EventSchemaTester

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var categoryTreeTestHelper: LayoutCategoryTreeTestHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var adminUserTester: AdminUserTester
    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUserTester = retailerUserTesterFactory.create()
        adminUserTester = adminUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)

        // categoryTestUtils.createCategoriesForTest()
    }

    @Test
    fun `get filtered component endpoint returns correct layout for taxonomy category pages with sidebar collapsed`() {
        val categoryPathIdentifier = "women|apparel|outerwear"
        val products = setUpProducts(64)
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )

        val pageOneResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel",
            pageNumber = 1L,
            pageSize = 10L, // This does not matter, as the page size is overridden on backend
        )
        with(pageOneResponse) {
            assertThat(layoutComponents!!.components).hasSize(60)
            val tiles = layoutComponents!!.components
            assertThat(tiles.map { it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier })
                .containsExactlyElementsOf(products.map { it.id }.take(60)) // 60 products for taxonomy category pages
            assertThat(tiles.take(5).map { it.isRequiredForInteractivity }).containsOnly(true)
            assertThat(tiles.drop(5).map { it.isRequiredForInteractivity }).containsOnly(false)
            val layoutConfigs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(60) { it }, // component index is 0 to 60 in sequence
            )
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(60) { 50f }, // 60 components with 50% width
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(60) { it },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(60) { 25f }, // 60 components with 25% width
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(60) { it },
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(60) { 20f }, // 60 components with 20% width
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(60) { it },
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(60) { 16.6f }, // 60 components with 16.6% width
            )
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1,
                    pageSize = 60,
                    totalResults = 64,
                    pageCount = 2,
                ),
            )
            assertThat(retrievalDebugInfoQueries).isEmpty()
        }

        val pageTwoResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel",
            pageNumber = 2L,
            pageSize = 10L, // This does not matter, as the page size is overridden on backend
        )
        with(pageTwoResponse) {
            assertThat(layoutComponents!!.components).hasSize(4)
            val tiles = layoutComponents!!.components
            assertThat(
                tiles.map { it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier },
            ).containsExactlyElementsOf(
                products.map { it.id }.drop(60),
            )
            val layoutConfigs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(4) { it }, // component index is 0 to 4 in sequence
            )
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(4) { 50f }, // 1 components with 100% width, 4 components with 50% width
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(4) { it },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(4) { 25f },
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(4) { it },
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(4) { 20f },
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(4) { it },
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(4) { 16.6f },
            )
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 2,
                    pageSize = 60,
                    totalResults = 64,
                    pageCount = 2,
                ),
            )
            assertThat(retrievalDebugInfoQueries).isEmpty()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    @Disabled("Maybe we need setupBrowseHubNodes to pass")
    fun `get filtered component returns correct layout for hub category pages with sidebar collapsed`() {
        categoryTreeTestHelper.setupBrowseHubNodes()
        val products = setUpProducts(productNumber = 10, enableInsiderFreeShipping = true)

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "halloween_shop",
            pageNumber = 1L,
            pageSize = 1, // This does not matter, as the page size is overridden on backend
        )

        with(response) {
            assertThat(layoutComponents!!.components).hasSize(10)
            val tiles = layoutComponents!!.components
            assertThat(tiles.map { it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier })
                .containsExactlyElementsOf(products.map { it.id })
            assertThat(tiles.take(5).map { it.isRequiredForInteractivity }).containsOnly(true)
            assertThat(tiles.drop(5).map { it.isRequiredForInteractivity }).containsOnly(false)
            val layoutConfigs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it }, // component index is 0 to 10 in sequence
            )
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 50f }, // 10 components with 50% width
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 25f }, // 10 components with 25% width
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 20f }, // 10 components with 20% width
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 20f }, // 10 components with 20% width
            )
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1,
                    pageSize = 36,
                    totalResults = 10,
                    pageCount = 1,
                ),
            )
            assertThat(retrievalDebugInfoQueries).isEmpty()
        }
    }

    @Test
    fun `empty response without filters`() {
        val webEmptyResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel|outerwear",
            pageNumber = 1L,
            pageSize = 10L,
        )
        assertCatNavProductSearchEmptyState(
            component = webEmptyResponse.layoutComponents!!.components.single {
                it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString()
            },
            withFilters = false,
        )

        with(webEmptyResponse.layoutComponents!!) {
            assertThat(components.single().loggingData?.componentType).isEqualTo("SIMPLE_TEXT_BANNER")
            val layoutConfigs = layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                listOf(0),
            )
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                listOf(100f),
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                listOf(0),
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                listOf(100f),
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                listOf(0),
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                listOf(100f),
            )
        }
    }

    @Test
    fun `empty response with filters`() {
        val makerValueFilter = filterFactory.withMakerValue(MakerValueOption.EcoFriendly)
        // web
        val webEmptyResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel|outerwear",
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf(makerValueFilter.filterKey),
        )
        assertCatNavProductSearchEmptyState(
            component = webEmptyResponse.layoutComponents!!.components.single {
                it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString()
            },
            withFilters = true,
        )
    }

    @Test
    fun `filtered components with market filters`() {
        val marketToggleFilterKey = "maker_special:toggle" // Hard coded so it was able to run before the code change.
        // promotionalEventTestUtils.createPromotionalEvent()
        val products = setUpProducts(10)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(marketToggleFilterKey),
            results = products,
        )
        val getFiltersResponse = retailerUserTester.getSDUIFilters(
            categoryPathIdentifier,
            filterKeys = listOf(marketToggleFilterKey),
        )
        assertThat(getFiltersResponse.totalResultsCount).isEqualTo(10)
        val getComponentResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel|outerwear",
            filterKeys = listOf(marketToggleFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        with(getComponentResponse) {
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1L,
                    pageSize = 60,
                    totalResults = 10,
                    pageCount = 1L,
                ),
            )
            val requestId = layoutComponents!!.components.first().loggingData?.requestId
            val tiles = layoutComponents!!.components
            assertThat(tiles).allSatisfy { tile ->
                tile.assertNormalSDUIComponent(expectedRequestId = requestId, isColumnSection = false)
                assertThat(tile.loggingData?.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
                assertThat(tile.tileWrapperComponent).isNotNull()
            }
            assertThat(tiles.map { it.tileWrapperComponent?.tile?.loggingData?.instanceIdentifier })
                .containsExactlyElementsOf(products.map { it.id })
        }
    }

    @Test
    fun `results are recorded`() {
        eventSchemaTester.createEventSchemaDynamoTable()
        eventSchemaTester.createEventSchema(
            eventKey = CATEGORIES_PRODUCT_CAT_NAV_EMPTY_STATE_EVENT,
            productArea = "CATEGORIES",
            name = "Category Empty State V2",
            action = EventSchema.Action.ACTION_UNKNOWN,
            parameters = listOf(
                EventSchema.TokenParameter("token1", "label1"),
                EventSchema.TokenParameter("token2", "label2"),
                EventSchema.TokenParameter("token3", "label3"),
            ),
        )

        setUpProducts(20)

        // Has products
        retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel",
            pageNumber = 1L,
            pageSize = 10L,
        )

        assertThat(eventRecorder.lastRecordedEvent()?.eventKey).isNull()

        with(eventBus.takeEvents<RetailerCatnavEngagementEvent>().single()) {
            assertThat(retailerToken).isEqualTo(retailerUserTester.token.id)
            assertThat(categoryPathIdentifier).isEqualTo("women|apparel")
        }

        // Empty product
        retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "home_living|bedding|pillows",
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(eventRecorder.lastRecordedEvent()!!) {
            assertThat(eventKey).isEqualTo(CATEGORIES_PRODUCT_CAT_NAV_EMPTY_STATE_EVENT)
            assertThat(token1).isEqualTo("home_living|bedding|pillows")
            assertThat(token2).isEqualTo("")
            assertThat(token3).isEqualTo("1")
        }

        val catnavEngagementEvent = eventBus.takeEvents<RetailerCatnavEngagementEvent>().single()
        with(catnavEngagementEvent) {
            assertThat(retailerToken).isEqualTo(retailerUserTester.token.id)
            assertThat(categoryPathIdentifier).isEqualTo("home_living|bedding|pillows")
        }
    }

    @Test
    fun `get filtered components work with gtin filter`() {
        val gtinToggleFilterKey = "gtin:has_gtins"
        val products = setUpProducts(10)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(gtinToggleFilterKey),
            results = products,
        )

        val getFiltersResponse = retailerUserTester.getSDUIFilters(
            categoryPathIdentifier,
            filterKeys = listOf(gtinToggleFilterKey),
        )
        assertThat(getFiltersResponse.totalResultsCount).isEqualTo(10)

        val getComponentResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(gtinToggleFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(getComponentResponse.paginationData!!.totalResults).isEqualTo(10)
    }

    @Test
    fun `get filtered components works with new to you filter`() {
        val newToYouFilterKey = "new_to_you:is_new_to_you"
        val products = setUpProducts(10)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )

        val emptyResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(newToYouFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(emptyResponse.paginationData!!.totalResults).isEqualTo(0)

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(newToYouFilterKey),
            results = products,
        )
        val nonEmptyResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(newToYouFilterKey),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(nonEmptyResponse.paginationData!!.totalResults).isEqualTo(10)
    }

    @Test
    fun `get filtered components mobile app`() {
        val products = setUpProducts(11)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )

        val pageOneResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = categoryPathIdentifier,
                filterKeys = listOf(),
                pageNumber = 1L,
                pageSize = 99, // Does not matter
            )
        }
        with(pageOneResponse.layoutComponents!!) {
            val productTiles = components.mapNotNull { it.tileWrapperComponent?.tile?.productTile }
            assertThat(
                productTiles.map { productWithBrandInfoTile ->
                    productWithBrandInfoTile.product!!.product!!.token
                },
            ).containsExactlyElementsOf(products.take(10).map { it.id })

            // Verify that mobile product tiles use the expected container style
            assertThat(productTiles.map { productTile -> productTile.product?.containerStyle })
                .containsOnly(LeanProductTile.ContainerStyle.IMMERSIVE)
            val events = components.flatMap { it.onView }.mapNotNull { it.logEvent }
            assertThat(events.map { it.eventName }).containsOnly("categories-product_batch-view")
            // First param is request id, same for all tile events
            assertThat(events.mapToSet { it.parameters.first() }).hasSize(1)
            // Second param is product token, should be the same as tile
            assertThat(events.map { it.parameters.last() }).containsExactlyElementsOf(
                products.take(10).map { it.id },
            )

            val pageOneLayout = layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(pageOneLayout.xLargeAndAbove).isEmpty()
            assertThat(pageOneLayout.desktopAndAbove).isEmpty()
            assertThat(pageOneLayout.tabletAndAbove).hasSize(10)
            assertThat(pageOneLayout.mobileAndAbove).hasSize(10)
        }
        with(pageOneResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(10) // Overridden on backend
            assertThat(totalResults).isEqualTo(11)
            assertThat(pageCount).isEqualTo(2)
        }

        val pageTwoResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = categoryPathIdentifier,
                filterKeys = listOf(),
                pageNumber = 2L,
                pageSize = 99, // Does not matter
            )
        }
        with(pageTwoResponse.layoutComponents!!) {
            val productTiles = components.mapNotNull { it.tileWrapperComponent?.tile?.productTile }
            assertThat(
                productTiles.map { productWithBrandInfoTile ->
                    productWithBrandInfoTile.product!!.product!!.token
                },
            ).containsExactlyElementsOf(products.drop(10).map { it.id })
            // Verify container style is consistent for subsequent pages as well
            assertThat(productTiles.map { productTile -> productTile.product?.containerStyle })
                .containsOnly(LeanProductTile.ContainerStyle.IMMERSIVE)

            val pageOneLayout = layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(pageOneLayout.xLargeAndAbove).isEmpty()
            assertThat(pageOneLayout.desktopAndAbove).isEmpty()
            assertThat(pageOneLayout.tabletAndAbove).hasSize(1)
            assertThat(pageOneLayout.mobileAndAbove).hasSize(1)
        }
        with(pageTwoResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2)
            assertThat(pageSize).isEqualTo(10) // Overridden on backend
            assertThat(totalResults).isEqualTo(11)
            assertThat(pageCount).isEqualTo(2)
        }
    }

    @Test
    fun `do not show catalog info on cat nav`() {
        val products = setUpProducts(2)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )

        assertThat(
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = categoryPathIdentifier,
                filterKeys = listOf(),
                pageNumber = 1L,
                pageSize = 10,
            )
                .layoutComponents!!
                .components
                .mapNotNull { component ->
                    val productWithBrandInfoTile = component.tileWrapperComponent?.tile?.productWithBrandInfoTile
                        ?: return@mapNotNull null
                    productWithBrandInfoTile.product!!.product!!.token to productWithBrandInfoTile.brand!!.catalogSize
                },
        ).containsExactlyInAnyOrder(
            products[0].id to null,
            products[1].id to null,
        )
    }

    @Test
    fun `category page DISCOVER scope settings to assign on view`() {
        val products = setUpProducts(3)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
            pageNumber = 1L,
            pageSize = 10,
        )

        val productTiles = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile }

        assertThat(productTiles).hasSize(3)
    }

    @Test
    fun `category page DISCOVER tiles have caseSizeText null and availabilityInfo set`() {
        val brand = testSetupHelper.createBrand(madeInCountry = Country.USA)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Bomber Jacket - Women's",
            categories = listOf("women", "women|apparel", "women|apparel|outerwear"),
            unitMultiplier = 1L,
            minOrderQuantity = 1L,
            createProductOption = false,
        )
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
        )
        testSetupHelper.setProductOptionAvailableQuantity(
            productOption,
            InventoryQuantity.Quantity(2),
        )
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = listOf(product.token),
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
            pageNumber = 1L,
            pageSize = 10,
        )

        val productTile = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile }
            .single()

        assertThat(productTile.product?.caseSizeText).isNull()
        assertThat(productTile.product?.availabilityInfo).isEqualTo("Only 2 left")
    }

    @Test
    fun `settingToAssignOnGridView are propagated to grid component onView`() {
        val products = setUpProducts(2)
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf("SETTING_1", "SETTING_2"))

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(
            response.layoutComponents!!.components.first()
                .onView.mapNotNull { it.assignSetting?.settingName },
        ).contains("SETTING_1", "SETTING_2")
        assertThat(
            response.layoutComponents!!.components.drop(1)
                .flatMap { component -> component.onView.mapNotNull { it.assignSetting?.settingName } },
        ).doesNotContain("SETTING_1", "SETTING_2")
    }

    @Test
    fun `settingToAssignOnGridView are propagated to empty grid component onView`() {
        val categoryPathIdentifier = "women|apparel|outerwear"
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = listOf(),
        )
        searchServiceClient.overrideSettingsToAssignOnGridView(setOf("SETTING_1", "SETTING_2"))

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = categoryPathIdentifier,
            filterKeys = listOf(),
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(
            response.layoutComponents!!.components.single { it.loggingData?.componentType == SIMPLE_TEXT_BANNER.toString() }
                .onView.mapNotNull { it.assignSetting?.settingName },
        ).containsExactly("SETTING_1", "SETTING_2")
    }

    private fun assertCatNavProductSearchEmptyState(
        component: Component,
        withFilters: Boolean,
    ) {
        with(component) {
            // Interactivity

            assertThat(isRequiredForInteractivity).isTrue()
            // logging
            assertThat(loggingData!!.componentInstanceIdentifier).isNull()
            assertThat(loggingData!!.componentType).isEqualTo(SIMPLE_TEXT_BANNER.toString())
            assertThat(loggingData!!.componentName).isEqualTo(CATEGORY_PAGE_EMPTY_FILTERABLE_PRODUCT_GRID)
            assertThat(loggingData!!.requestId).hasSize(25)

            // component
            assertThat(layoutElement).isNull()
            assertThat(headerComponent).isNotNull()

            // title
            val headerTitle = headerComponent!!.title!!
            assertThat(headerTitle.style!!.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerTitle.style!!.decorator).isEqualTo(TextElement.TextDecorator.EMPHASIS)
            assertThat(headerTitle.style!!.type).isEqualTo(PARAGRAPH)
            assertThat(headerTitle.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            if (withFilters) {
                assertThat(headerTitle.text).isEqualTo("No results match these filters")
            } else {
                assertThat(headerTitle.text).isEqualTo("No results available")
            }

            val headerTitleElement = headerComponent!!.titleElement!!
            assertThat(headerTitleElement.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(headerTitleElement.slateTextSegments).hasSize(1)
            assertThat(headerTitleElement.slateTextSegments[0].color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerTitleElement.slateTextSegments[0].type).isEqualTo(TextStyleType.PARAGRAPH)
            if (withFilters) {
                assertThat(headerTitleElement.slateTextSegments[0].content).isEqualTo("No results match these filters")
            } else {
                assertThat(headerTitleElement.slateTextSegments[0].content).isEqualTo("No results available")
            }

            // subtitle
            val headerSubTitle = headerComponent!!.subTitle!!
            assertThat(headerSubTitle.style!!.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerSubTitle.style!!.type).isEqualTo(PARAGRAPH)
            assertThat(headerSubTitle.style!!.textJustification).isEqualTo(TextJustification.CENTER)
            if (withFilters) {
                assertThat(headerSubTitle.text).isEqualTo("Adjust or clear your filters to see more results.")
                assertThat(headerSubTitle.suffixCTA).isEqualTo("Clear filters")
                assertThat(headerSubTitle.suffixCTAOnClick.single().clearFilter).isEqualTo(ClearFilterAction())
            } else {
                assertThat(headerSubTitle.text).isEqualTo("Try visiting other categories to discover more products.")
                assertThat(headerSubTitle.suffixCTA).isNull()
                assertThat(headerSubTitle.suffixCTAOnClick).isEmpty()
            }
            val headerSubTitleElement = headerComponent!!.subTitleElement!!
            assertThat(headerSubTitleElement.textJustification).isEqualTo(TextJustification.CENTER)
            assertThat(headerSubTitleElement.slateTextSegments[0].color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerSubTitleElement.slateTextSegments[0].type).isEqualTo(PARAGRAPH)
            if (withFilters) {
                assertThat(headerSubTitleElement.slateTextSegments).hasSize(2)
                assertThat(headerSubTitleElement.slateTextSegments[0].content)
                    .isEqualTo("Adjust or clear your filters to see more results.")
                assertThat(headerSubTitleElement.slateTextSegments[1].content).isEqualTo("\nClear filters")
                assertThat(headerSubTitleElement.slateTextSegments[1].textOnClick.single().clearFilter).isEqualTo(ClearFilterAction())
            } else {
                assertThat(headerSubTitleElement.slateTextSegments).hasSize(1)
                assertThat(headerSubTitleElement.slateTextSegments[0].content)
                    .isEqualTo("Try visiting other categories to discover more products.")
            }

            // style
            assertThat(style!!.bottomSpacing).isEqualTo(Spacing.XXXL)
            assertThat(style!!.topSpacing).isEqualTo(Spacing.XXXL)

            // on view
            assertThat(onView).isEmpty()
        }
    }

    private fun setUpProducts(
        productNumber: Int,
        enableInsiderFreeShipping: Boolean = false,
    ): List<Token<PRODUCT>> {
        // Add first order commission bps to avoid being skipped in layout generation
        val usMidPricePointBrand = testSetupHelper.createBrand(madeInCountry = Country.USA)

        val canMidPricePointBrand = testSetupHelper.createBrand(madeInCountry = Country.CAN)

        // Make them showroom brands.
        testSetupHelper.setBrandAudience(usMidPricePointBrand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.setBrandAudience(canMidPricePointBrand.token, isElevatedMidPricePointPlus = true)

        val categories = listOf(
            "women",
            "women|apparel",
            "women|apparel|outerwear",
        )
        // Set up MPP+ products
        val womenOutwearProducts = (1..productNumber).map {
            testSetupHelper.createProductForBrand(
                brandToken = canMidPricePointBrand.token,
                taxonomyType = "Bomber Jacket - Women's",
                name = "MPP+ women outwear product",
                categories = categories,
            ).token
        }

        // Products for new products carousel
        for (categoryPathIdentifier in categories) {
            searchServiceClient.overrideProducts(
                categoryPathIdentifier = categoryPathIdentifier,
                results = womenOutwearProducts,
            )
        }

        // Override the created products to Halloween Shop for testing browse page elements
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = "halloween_shop",
            results = womenOutwearProducts,
        )

        // Override the created products for plus size
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = "plus_size|outerwear",
            results = womenOutwearProducts,
        )

        if (enableInsiderFreeShipping) {
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailerUserTester.token,
                brandToken = usMidPricePointBrand.token,
                freeShippingReason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
            )
            testSetupHelper.addInsiderBenefitsForRetailer(
                retailerToken = retailerUserTester.token,
                brandToken = canMidPricePointBrand.token,
                freeShippingReason = FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING,
            )
        }
        return womenOutwearProducts
    }

    @Test
    fun `retrieval debug info queries are populated when returnDebugInfo is true`() {
        val categoryPathIdentifier = "women|apparel|outerwear"
        val products = setUpProducts(10)
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = products,
        )

        // Test with returnDebugInfo = true
        val responseWithDebugInfo = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel",
            pageNumber = 1L,
            pageSize = 10L,
            returnDebugInfo = true,
        )

        with(responseWithDebugInfo) {
            assertThat(layoutComponents!!.components).hasSize(10)
            // Debug info queries should be populated when returnDebugInfo is true
            assertThat(retrievalDebugInfoQueries).isNotEmpty()
        }

        // Test with returnDebugInfo = false (default behavior)
        val responseWithoutDebugInfo = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = "women|apparel",
            pageNumber = 1L,
            pageSize = 10L,
            returnDebugInfo = false,
        )

        with(responseWithoutDebugInfo) {
            assertThat(layoutComponents!!.components).hasSize(10)
            // Debug info queries should be empty when returnDebugInfo is false
            assertThat(retrievalDebugInfoQueries).isEmpty()
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `color option aware search does not activate for catnav requests without color filters`() {
        val categoryPathIdentifier = "women|apparel|outerwear"
        val brand = testSetupHelper.createBrand()
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val redSwatchImage = testSetupHelper.createImage()
        val blueSwatchImage = testSetupHelper.createImage()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            images = listOf(heroImage),
        )

        // Create color variations with swatch images AND option images
        testSetupHelper.createVariationMapAndOptions(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = SimpleProductVariationMapEntry.COLOR_VARIATION_NAME,
                    values = listOf("Red", "Blue"),
                    valueImages = listOf(redSwatchImage, blueSwatchImage),
                ),
            ),
            createImage = true,
        )

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(),
            results = listOf(product.token),
        )

        val response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = categoryPathIdentifier,
                pageNumber = 1L,
                pageSize = 10L,
            )
        }

        val productTileComponents = response.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile?.productTile != null }

        assertThat(productTileComponents).hasSize(1)

        val tileComponent = productTileComponents.first()
        val productTile = tileComponent.tileWrapperComponent?.tile?.productTile!!

        // Verify swatches are populated
        val swatchesAndOptions = productTile.product?.optionsDetails?.swatchDetails?.swatchesAndOptions
        assertThat(swatchesAndOptions).isNotEmpty()

        // Without color filters, selectedProductOptionToken should not be set
        assertThat(productTile.product?.selectedProductOptionToken).isNull()
        // bestImage should be the original product image (not overridden by swatch)
        assertThat(productTile.product?.bestImage?.url).isEqualTo(heroImage.url)

        // Verify onClick action does NOT contain productOptionToken query parameter
        val onClickUrl = tileComponent.tileWrapperComponent?.tile?.onClick?.first()?.navigate?.link
        assertThat(onClickUrl).doesNotContain("productOptionToken")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `color option aware search works for catnav requests with color filter`() {
        val categoryPathIdentifier = "women|apparel|outerwear"
        val brand = testSetupHelper.createBrand()
        val heroImage = testSetupHelper.createImage(type = Image.Type.HERO)
        val redSwatchImage = testSetupHelper.createImage()
        val blueSwatchImage = testSetupHelper.createImage()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            images = listOf(heroImage),
        )

        // Create color variations with swatch images AND option images
        testSetupHelper.createVariationMapAndOptions(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = SimpleProductVariationMapEntry.COLOR_VARIATION_NAME,
                    values = listOf("Red", "Blue"),
                    valueImages = listOf(redSwatchImage, blueSwatchImage),
                ),
            ),
            createImage = true,
        )

        val colorFilterKey = "product_attribute:ta-color-attributes-in-discovery:tv-color-attributes-in-discovery-red"

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf(colorFilterKey),
            results = listOf(product.token),
        )

        val response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = categoryPathIdentifier,
                pageNumber = 1L,
                pageSize = 10L,
                filterKeys = listOf(colorFilterKey),
            )
        }

        val productTileComponents = response.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile?.productTile != null }

        assertThat(productTileComponents).hasSize(1)

        val tileComponent = productTileComponents.first()
        val productTile = tileComponent.tileWrapperComponent?.tile?.productTile!!

        // Verify swatches are populated
        val swatchesAndOptions = productTile.product?.optionsDetails?.swatchDetails?.swatchesAndOptions
        assertThat(swatchesAndOptions).isNotEmpty()

        // With color filter, selectedProductOptionToken should be set to the matching color option
        assertThat(productTile.product?.selectedProductOptionToken).isNotNull()
    }

    @Test
    fun `get filtered components work for trending products category`() {
        val trendingNavigationNode = NavigationNode(
            node = NavigationTreeNode(
                pathIdentifier = TRENDING_PRODUCTS,
                displayName = CategoryNames.TRENDING_PRODUCTS,
                urlId = CategoryNames.TRENDING_PRODUCTS,
                nodeContentType = NodeContentType.PRODUCT,
                filters = listOf(NavigationCatNavFilter.NavigationCatNavFilterKey.TRENDING),
                layoutOrder = LayoutOrder.TRENDING_PRODUCTS_NAVIGATION_NODE.layoutOrderNumber(),
            ),
        )

        testSetupHelper.createNavigationTreeNodes(
            listOf(trendingNavigationNode),
        )

        val products = setUpProducts(10)
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = TRENDING_PRODUCTS,
            results = products,
        )

        val getComponentResponse = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = TRENDING_PRODUCTS,
            pageNumber = 1L,
            pageSize = 10,
        )
        assertThat(getComponentResponse.paginationData!!.totalResults).isEqualTo(10)
    }
}
