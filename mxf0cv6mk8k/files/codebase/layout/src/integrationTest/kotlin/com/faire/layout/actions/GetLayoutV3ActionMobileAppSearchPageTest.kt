package com.faire.layout.actions

import com.faire.app.AppHeaders
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionsRecorder
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_BRAND_DETAILS_261126
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.OrderedComponents.Companion.componentWidth
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentsInRenderedOrder
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.BrandDetailsComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsResponse
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.data.TileWrapperComponent
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.search.settings.SearchProductPageSettings
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionMobileAppSearchPageTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, false)
        settingsMutator.writeSingleValue(SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
    }

    @Test
    fun `mobile app returns BrandInformationComponent with correct layout`() {
        setUpBrandQuerySearch()

        // Find the BrandInformationComponent in the components list returned above the filter bar
        val aboveFilter = fetchSearchOnAndroid().aboveFilterBarLayoutComponents!!
        val components = aboveFilter.components
        val brandInfoIndex = components.indexOfFirst { it.brandInformationComponent != null }

        assertThat(brandInfoIndex).withFailMessage("BrandInformationComponent not found in aboveFilterBar components")
            .isGreaterThanOrEqualTo(0)
        assertThat(components.none { it.brandDetailsComponent != null }).isTrue()

        // Verify layout references this component index at 100% width for mobile
        val layoutConfigs = aboveFilter.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!

        val mobileLayoutEntry = layoutConfigs.mobileAndAbove.single { it.componentIndex == brandInfoIndex }
        assertThat(mobileLayoutEntry.componentWidth).isEqualTo(100.0f)

        // Tablet should also reference the same component index at 100% width on mobile app surface
        val tabletLayoutEntry = layoutConfigs.tabletAndAbove.single { it.componentIndex == brandInfoIndex }
        assertThat(tabletLayoutEntry.componentWidth).isEqualTo(100.0f)
    }

    @Test
    fun `mobile app returns BrandDetailsComponent in place of BrandInformationComponent when enabled`() {
        setUpBrandQuerySearch()
        val legacyComponents = fetchSearchOnAndroid().aboveFilterBarLayoutComponents!!.components
        val legacyIndex = legacyComponents.indexOfFirst { it.brandInformationComponent != null }
        val legacyBrandName = legacyComponents[legacyIndex].brandInformationComponent!!.brandMetadata!!.brandNameString
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, true)

        val aboveFilter = fetchSearchOnAndroid().aboveFilterBarLayoutComponents!!

        val components = aboveFilter.components
        assertThat(components.none { it.brandInformationComponent != null }).isTrue()
        val brandDetailsIndex = components.indexOfFirst { it.brandDetailsComponent != null }
        assertThat(brandDetailsIndex).isEqualTo(legacyIndex)
        val brandDetailsHeader = components[brandDetailsIndex]
        assertThat(brandDetailsHeader.loggingData!!.componentName)
            .isEqualTo("SEARCH_PRODUCT_BRAND_QUERY_HEADER_COMPONENT")
        with(brandDetailsHeader.brandDetailsComponent!!) {
            assertThat(layout).isEqualTo(BrandDetailsComponent.Layout.INLINE)
            assertThat(brandName).isEqualTo(legacyBrandName)
            assertThat(primaryBrandInfo.mapNotNull { it.topShopLabel }).hasSize(1)
        }
        val layoutConfigs = aboveFilter.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
        assertThat(layoutConfigs.mobileAndAbove.single { it.componentIndex == brandDetailsIndex }.componentWidth)
            .isEqualTo(100.0f)
        assertThat(layoutConfigs.tabletAndAbove.single { it.componentIndex == brandDetailsIndex }.componentWidth)
            .isEqualTo(100.0f)
    }

    @Test
    fun `mobile app search page sdui endpoint forwards all request parameters to search service`() {
        val brand = testSetupHelper.createBrand()
        val products = List(11) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(4) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        // page 1
        val pageOneResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // pagination
        with(pageOneResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1L)
            assertThat(pageSize).isEqualTo(10L)
            assertThat(totalResults).isEqualTo(11L)
            assertThat(pageCount).isEqualTo(2L)
        }

        val orderedComponents = pageOneResponse.layoutComponents!!.getComponentsInRenderedOrder()
        with(orderedComponents) {
            val productTiles = mobileAndAbove.mapNotNull { it.tileWrapperComponent?.tile?.productTile }
            assertThat(
                productTiles.map { productTile ->
                    productTile.product!!.product!!.token to productTile.product!!.product!!.name
                },
            ).containsExactlyElementsOf(products.take(10).map { it.token.id to it.name })
            assertThat(
                productTiles.map { productTile ->
                    productTile.brandInfo!!.token to productTile.brandInfo!!.name
                },
            ).containsExactlyElementsOf(List(10) { brand.token.id to brand.name })

            // 10 product tiles + 1 irrelevant carousel + 1 title for continued product grid = 12 components
            assertComponentCount(
                mobile = 12,
                tablet = 12,
                desktop = 0,
                xLarge = 0,
            )
        }

        // page 2
        val pageTwoResponse = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 2L,
            )
        }

        // pagination
        with(pageTwoResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(10L)
            assertThat(totalResults).isEqualTo(11L)
            assertThat(pageCount).isEqualTo(2L)
        }
        val orderedPageTwoComponents = pageTwoResponse.layoutComponents!!.getComponentsInRenderedOrder()
        with(orderedPageTwoComponents) {
            val productTiles = mobileAndAbove.mapNotNull { it.tileWrapperComponent?.tile?.productTile }
            assertThat(
                productTiles.map { productTile ->
                    productTile.product!!.product!!.token to productTile.product!!.product!!.name
                },
            ).containsExactlyElementsOf(products.drop(10).map { it.token.id to it.name })
            assertThat(
                productTiles.map { productTile ->
                    productTile.brandInfo!!.token to productTile.brandInfo!!.name
                },
            ).containsExactly(brand.token.id to brand.name)

            assertComponentCount(
                mobile = 1,
                tablet = 1,
                desktop = 0,
                xLarge = 0,
            )
        }
    }

    @Test
    fun `not page 1 empty page returns empty layout`() {
        val brand = testSetupHelper.createBrand()
        val products = List(10) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        with(
            actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
                retailerUser.getSearchPageSDUIFilteredComponents(
                    query = "test",
                    filterKeys = listOf(),
                    pageNumber = 2L,
                )
            },
        ) {
            // Components is not empty because we still have the empty page header
            // But the layout is empty which dictates that there are no components to render.
            assertThat(layoutComponents!!.components).isNotEmpty()
            assertThat(layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!.mobileAndAbove).isEmpty()
            assertThat(layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!.tabletAndAbove).isEmpty()
            assertThat(paginationData).isNull()
        }

        // We expect errors to log since we do not display empty page message when user scroll to last page on mobile.
        TestErrorAppender.removeMessagesContaining("Component unused in SDUI Layout")
    }

    @Test
    fun `mobile search page uses discovery product tiles`() {
        val brand = testSetupHelper.createBrand()
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        // Make request as mobile app
        val mobileResponse = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // Verify that mobile response uses SduiProductTile
        val productTileComponents = mobileResponse.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile != null }

        for (component in productTileComponents) {
            assertThat(component.loggingData!!.componentName)
                .isEqualTo("SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS")

            val tile = component.tileWrapperComponent!!.tile!!

            // Verify it's using productTile (SduiProductTile) not productWithBrandInfoTile
            assertThat(tile.productTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()

            // Verify the tile structure
            with(tile.productTile!!) {
                assertThat(product).isNotNull()
                assertThat(variant).isEqualTo(ProductTileVariant.DISCOVERY_TILE)
                assertThat(brandInfo).isNotNull()
                assertThat(brandInfo!!.token).isEqualTo(brand.token.id)
                assertThat(brandInfo!!.name).isEqualTo(brand.name)
            }

            // Verify onClick events are set for mobile apps
            assertThat(tile.onClick).hasSize(1)
            val onClickAction = tile.onClick[0]
            assertThat(onClickAction.navigate).isNotNull()
            assertThat(onClickAction.navigate!!.link).contains("/product/")
        }

        // Verify product tokens match
        assertThat(
            productTileComponents.map { it.tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!.token },
        ).containsExactlyElementsOf(products.map { it.token.id })
    }

    @Test
    fun `mobile search page uses renderable product tiles when setting is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, true)

        val brand = testSetupHelper.createBrand()
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val mobileResponse = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        val productTileComponents = mobileResponse.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile != null }

        for (component in productTileComponents) {
            assertThat(component.loggingData!!.componentName)
                .isEqualTo("SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS")

            val tile = component.tileWrapperComponent!!.tile!!

            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()

            with(tile.renderableProductTile!!) {
                assertThat(layout).isNotNull()
                assertThat(metadata).isNotNull()
                assertThat(metadata!!.productToken).isNotNull()
            }

            assertThat(tile.onClick).hasSize(1)
            val onClickAction = tile.onClick[0]
            assertThat(onClickAction.navigate).isNotNull()
            assertThat(onClickAction.navigate!!.link).contains("/product/")
        }

        assertThat(
            productTileComponents.map { it.tileWrapperComponent!!.tile!!.renderableProductTile!!.metadata!!.productToken },
        ).containsExactlyElementsOf(products.map { it.token.id })
    }

    @Test
    fun `mobile app irrelevant product carousel uses condensed SDUI tiles with navigate onClick`() {
        val brand = testSetupHelper.createBrand()
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // Verify horizontal line components are NOT present for mobile apps
        val horizontalLineComponents = response.layoutComponents!!.components.filter { component ->
            component.loggingData?.componentName?.contains("search_horizontal_line") == true &&
                component.loggingData?.componentName?.contains("relevance_carousel") == true
        }
        assertThat(horizontalLineComponents).isEmpty()

        // Verify irrelevant carousel IS present
        val irrelevantCarousel = response.layoutComponents!!.components.single {
            it.loggingData?.componentName == ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name
        }

        val tiles = irrelevantCarousel.carouselComponent!!.tiles

        for (tile in tiles) {
            assertThat(tile.productTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()

            with(tile.productTile!!) {
                assertThat(variant).isEqualTo(ProductTileVariant.CONDENSED)
                assertThat(product).isNotNull()
                assertThat(brandInfo).isNotNull()
            }

            // Default onClick navigation should be configured for mobile
            assertThat(tile.onClick).isNotEmpty()
            val firstAction = tile.onClick[0]
            assertThat(firstAction.navigate).isNotNull()
            assertThat(firstAction.navigate!!.link).contains("/product/")
        }

        // Verify header component IS present
        val headerComponent = response.layoutComponents!!.components.filter {
            it.loggingData?.componentName == "irrelevance_differentiation_results_header"
        }
        assertThat(headerComponent).hasSize(1)
    }

    @Test
    fun `mobile search page only marks first 4 product tiles as required for interactivity`() {
        val brand = testSetupHelper.createBrand()
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        // Make request as mobile app
        val mobileResponse = actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // Get all product tile components
        val productTileComponents = mobileResponse.layoutComponents!!.components
            .filter { it.tileWrapperComponent?.tile?.productTile != null }

        // Verify first 4 tiles are required for interactivity
        productTileComponents.take(4).forEach { component ->
            assertThat(component.isRequiredForInteractivity)
                .withFailMessage("First 4 product tiles should be required for interactivity")
                .isTrue()
        }

        // Verify remaining tiles are not required for interactivity
        productTileComponents.drop(4).forEach { component ->
            assertThat(component.isRequiredForInteractivity)
                .withFailMessage("Product tiles after first 4 should not be required for interactivity")
                .isFalse()
        }
    }

    @Test
    fun `mobile app flow layout pagination with irrelevance carousel has correct structure`() {
        val brand = testSetupHelper.createBrand()
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val irrelevantProducts = List(4) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }

        // Pagination validation
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(10L)
            assertThat(totalResults).isEqualTo(7L)
            assertThat(pageCount).isEqualTo(1L)
        }

        val orderedComponents = response.layoutComponents!!.getComponentsInRenderedOrder()

        // Verify horizontal line dividers are NOT present for mobile apps
        val horizontalLineComponents = orderedComponents.mobileAndAbove.filter { component ->
            component.loggingData?.componentName?.contains("search_horizontal_line") == true &&
                component.loggingData?.componentName?.contains("relevance_carousel") == true
        }
        assertThat(horizontalLineComponents).isEmpty()

        // Verify irrelevant carousel IS present on mobile (control - carousel shown on all viewports)
        val irrelevantCarousel = orderedComponents.mobileAndAbove.single { component ->
            component.loggingData?.componentName == ProductTileScreenContainer.SEARCH_PRODUCT_RESULTS_IRRELEVANCE_PRODUCTS.name
        }
        assertThat(irrelevantCarousel.carouselComponent).isNotNull()
        assertThat(irrelevantCarousel.carouselComponent!!.tiles).hasSize(4)

        // Verify irrelevant carousel header IS present
        val irrelevantHeader = orderedComponents.mobileAndAbove.single { component ->
            component.loggingData?.componentName == "irrelevance_differentiation_results_header"
        }
        assertThat(irrelevantHeader.headerComponent).isNotNull()

        // Verify layout structure using assertComponentWidths
        // Expected mobile layout (no horizontal dividers):
        // Mobile app uses 2-column layout (50% width) for product tiles
        // - 4 product tiles (2 rows of 2)
        // - irrelevant carousel (full width, control - shown on all viewports)
        // - header for continued product grid (full width)
        // - 3 more product tiles
        //
        // Tablet uses 5-column layout (20% width) for product tiles
        // - All 7 product tiles
        // - irrelevant carousel (full width, control - shown on all viewports)
        // - header for continued product grid (full width)
        orderedComponents.assertComponentWidths(
            mobile = listOf(
                componentWidth<TileWrapperComponent>(50F), // product 1
                componentWidth<TileWrapperComponent>(50F), // product 2
                componentWidth<TileWrapperComponent>(50F), // product 3
                componentWidth<TileWrapperComponent>(50F), // product 4
                componentWidth<CarouselComponent>(100F), // irrelevant carousel (control - all viewports)
                componentWidth<HeaderComponent>(100F), // continued grid header
                componentWidth<TileWrapperComponent>(50F), // product 5
                componentWidth<TileWrapperComponent>(50F), // product 6
                componentWidth<TileWrapperComponent>(50F), // product 7
            ),
            tablet = listOf(
                componentWidth<TileWrapperComponent>(20F), // product 1
                componentWidth<TileWrapperComponent>(20F), // product 2
                componentWidth<TileWrapperComponent>(20F), // product 3
                componentWidth<TileWrapperComponent>(20F), // product 4
                componentWidth<TileWrapperComponent>(20F), // product 5
                componentWidth<TileWrapperComponent>(20F), // product 6
                componentWidth<TileWrapperComponent>(20F), // product 7
                componentWidth<CarouselComponent>(100F), // irrelevant carousel (control - all viewports)
                componentWidth<HeaderComponent>(100F), // continued grid header
            ),
            desktop = listOf(), // Mobile app does not use desktop layout
            xLarge = listOf(), // Mobile app does not use xLarge layout
        )

        // Verify column spacing for mobile
        with(response.layoutComponents!!.layout!!.flowLayout!!.columnSpacing!!) {
            assertThat(mobileAndAbove).isEqualTo(Spacing.XXS)
            assertThat(tabletAndAbove).isEqualTo(Spacing.R)
        }
    }

    private fun setUpBrandQuerySearch() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0, isCurrentlyTopShop = true)

        // Main grid products (not important for this test beyond making the response non-empty)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        // Brand search products to trigger the brand header section
        val brandSearchProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { productEvent ->
                TestQueryProduct(token = productEvent.token, impressionId = impressionsRecorder.generateImpressionId())
            },
        )
    }

    private fun fetchSearchOnAndroid(): GetSearchPageSDUIFilteredComponentsResponse {
        return actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUser.getSearchPageSDUIFilteredComponents(
                query = "test",
                filterKeys = listOf(),
                pageNumber = 1L,
            )
        }
    }
}
