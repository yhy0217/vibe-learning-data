package com.faire.layout.actions

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.MarketSpecialsRecommenderHelper
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.Image
import com.faire.proto.data.MarketListButtonState
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys.SHIPS_FROM_PREFIX
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests for SDUIBrowsePageComposer brand-first category results functionality.
 *
 * These tests verify that the browse page composer returns brand tiles instead of product tiles
 * for non-product-based categories.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class GetLayoutV3ActionBrandFilteredComponentsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setup() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `get filtered component endpoint returns large brand tiles on web with small brand tiles migration on`() {
        settingsMutator.writeSingleValue(APP_SMALL_BRAND_TILES_MIGRATION_261022, true)
        val brands = setUpBrands(5)
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(response) {
            assertThat(layoutComponents!!.components).isNotEmpty()

            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(5)

            // Verify the brand tile tokens match our mocked brands
            val brandTileTokens = brandTileWrapperComponents.map { it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token }
            assertThat(brandTileTokens).containsExactlyElementsOf(brands.map { it.id })

            // Verify the brand tiles are the correct variant
            val brandTileVariants = brandTileWrapperComponents.map { it.tileWrapperComponent!!.tile!!.brandTile!!.variant }
            assertThat(brandTileVariants).containsOnly(Tile.SduiBrandTileVariant.LARGE_BRAND_TILE)

            // Verify component structure and logging data
            for (component in brandTileWrapperComponents) {
                assertThat(component.loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
                assertThat(component.loggingData!!.requestId).isNotNull()
            }

            // Verify interactivity requirements
            assertThat(brandTileWrapperComponents.take(5).map { it.isRequiredForInteractivity }).containsOnly(true)
        }
    }

    @Test
    fun `get filtered component endpoint returns large brand tiles on mobile with small brand tiles migration off`() {
        settingsMutator.writeSingleValue(APP_SMALL_BRAND_TILES_MIGRATION_261022, false)
        val brands = setUpBrands(3)
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = CategoryPathIdentifiers.TRENDING,
                pageNumber = 1L,
                pageSize = 10L,
            )
        }

        with(response) {
            assertThat(layoutComponents!!.components).isNotEmpty()

            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(3)

            val brandTileTokens = brandTileWrapperComponents.map { it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token }
            assertThat(brandTileTokens).containsExactlyElementsOf(brands.map { it.id })

            val brandTileVariants = brandTileWrapperComponents.map { it.tileWrapperComponent!!.tile!!.brandTile!!.variant }
            assertThat(brandTileVariants).containsOnly(Tile.SduiBrandTileVariant.LARGE_BRAND_TILE)

            val layoutConfigs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(3) { it },
            )
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(3) { 100f },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(3) { it },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(3) { 100f },
            )
            assertThat(layoutConfigs.desktopAndAbove).isNullOrEmpty()
            assertThat(layoutConfigs.xLargeAndAbove).isNullOrEmpty()
            assertThat(layoutComponents!!.layout!!.flowLayout!!.rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
        }
    }

    @Test
    fun `get filtered component endpoint returns small brand tiles on mobile with small brand tiles migration on`() {
        settingsMutator.writeSingleValue(APP_SMALL_BRAND_TILES_MIGRATION_261022, true)
        val brands = setUpBrands(3)
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        val response = actionScopedRequestInformationProvider.asMobileClient {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = CategoryPathIdentifiers.TRENDING,
                pageNumber = 1L,
                pageSize = 10L,
            )
        }

        with(response) {
            val brandTiles = layoutComponents!!.components
                .filter { it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT" }
                .map { it.tileWrapperComponent!!.tile!!.brandTile!! }
            assertThat(brandTiles.map { it.brand!!.token }).containsExactlyElementsOf(brands.map { it.id })
            assertThat(brandTiles.map { it.variant }).containsOnly(Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE)

            val layoutConfigs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(List(3) { it })
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(List(3) { 50f })
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(List(3) { it })
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(List(3) { 20f })
            assertThat(layoutConfigs.desktopAndAbove).isNullOrEmpty()
            assertThat(layoutConfigs.xLargeAndAbove).isNullOrEmpty()
        }
    }

    @Test
    fun `get filtered component endpoint returns empty state when no brands are available`() {
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = listOf(),
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(response) {
            val emptyState = layoutComponents!!.components.single { it.loggingData?.componentType == "SIMPLE_TEXT_BANNER" }
            assertThat(emptyState.headerComponent).isNull()
            assertThat(emptyState.headerCommunityComponent!!.text!!.title!!.slateTextSegments.single().content)
                .isEqualTo("No results available")

            assertThat(layoutComponents!!.components).noneMatch { it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT" }
        }
    }

    @Test
    fun `get filtered component endpoint returns empty state when no brands match filters`() {
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf("location:can"),
            brandTokens = listOf(), // No brands match the filter
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf("location:can"),
        )

        with(response) {
            val emptyState = layoutComponents!!.components.single { it.loggingData?.componentType == "SIMPLE_TEXT_BANNER" }
            assertThat(emptyState.headerComponent).isNull()
            assertThat(emptyState.headerCommunityComponent!!.text!!.title!!.slateTextSegments.single().content)
                .isEqualTo("No results match these filters")
        }
    }

    @Test
    fun `get filtered component endpoint handles pagination correctly with brand tiles`() {
        val brands = setUpBrands(11)
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        // Test page 1
        val page1Response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = CategoryPathIdentifiers.TRENDING,
                filterKeys = listOf(),
                pageNumber = 1L,
                pageSize = 99, // Does not matter
            )
        }

        with(page1Response) {
            assertThat(layoutComponents!!.components).isNotEmpty()
            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(10)

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(1)
            assertThat(pagination.pageSize).isEqualTo(10)
            assertThat(pagination.totalResults).isEqualTo(11)
            assertThat(pagination.pageCount).isEqualTo(2)
        }

        // Test page 2
        val page2Response = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_ANDROID) {
            retailerUserTester.getSDUIFilteredComponents(
                pathIdentity = CategoryPathIdentifiers.TRENDING,
                filterKeys = listOf(),
                pageNumber = 2L,
                pageSize = 99, // Does not matter
            )
        }

        with(page2Response) {
            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(1)

            val pagination = paginationData!!
            assertThat(pagination.pageNumber).isEqualTo(2)
            assertThat(pagination.pageSize).isEqualTo(10)
            assertThat(pagination.totalResults).isEqualTo(11)
            assertThat(pagination.pageCount).isEqualTo(2)
        }
    }

    @Test
    fun `get filtered component endpoint handles filters correctly with brand tiles`() {
        val brands = setUpBrands(5)
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf("location:can"),
            brandTokens = brands,
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf("location:can"),
        )

        with(response) {
            assertThat(layoutComponents!!.components).isNotEmpty()

            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(5)
        }
    }

    @Test
    fun `get filtered component endpoint returns correct layout for brand tiles with FPS flow`() {
        val brands = setUpBrands(10)
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(response) {
            assertThat(layoutComponents!!.components).hasSize(10)
            val tiles = layoutComponents!!.components
            assertThat(tiles.map { it.tileWrapperComponent?.tile?.brandTile?.brand?.token })
                .containsExactlyElementsOf(brands.map { it.id })
            assertThat(tiles.take(5).map { it.isRequiredForInteractivity }).containsOnly(true)
            assertThat(tiles.drop(5).map { it.isRequiredForInteractivity }).containsOnly(false)
            val layoutConfigs = layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 50f },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 25f },
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 20f },
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(10) { it },
            )
            assertThat(layoutConfigs.xLargeAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(10) { 16.6f },
            )
            assertThat(paginationData).isEqualTo(
                PaginationData(
                    pageNumber = 1,
                    pageSize = 60,
                    totalResults = 10,
                    pageCount = 1,
                ),
            )
            assertThat(layoutComponents!!.layout!!.flowLayout!!.rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(retrievalDebugInfoQueries).isEmpty()
        }
    }

    @Test
    fun `get filtered component endpoint includes correct brand logging actions in getFilteredComponentsWithLayout`() {
        val brands = setUpBrands(3)
        val pathIdentifier = CategoryPathIdentifiers.TRENDING
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = pathIdentifier,
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(response) {
            assertThat(layoutComponents!!.components).isNotEmpty()

            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(3)

            val requestId = brandTileWrapperComponents.first().loggingData!!.requestId
            assertThat(requestId).isNotNull()

            // Verify onView actions contain brand batch view event
            for ((index, component) in brandTileWrapperComponents.withIndex()) {
                val brandToken = component.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token
                val expectedBrandToken = brands[index].id
                assertThat(expectedBrandToken).isEqualTo(brandToken)

                // Verify onView contains brand batch view event as the first action
                val onViewActions = component.onView
                assertThat(onViewActions).isNotEmpty()

                val brandBatchViewAction = onViewActions.firstOrNull { it.logEvent != null }
                assertThat(brandBatchViewAction).isNotNull()
                val viewLogEvent = brandBatchViewAction!!.logEvent!!
                assertThat(viewLogEvent.eventName).isEqualTo("categories-brand_batch-view")
                assertThat(viewLogEvent.parameters).hasSize(2)
                assertThat(viewLogEvent.parameters[0]).isEqualTo(requestId)
                assertThat(viewLogEvent.parameters[1]).isEqualTo(expectedBrandToken)

                // Verify onClick contains brand tile click event
                // The brand tile click action is appended to existing onClick actions
                val onClickActions = component.tileWrapperComponent!!.tile!!.onClick
                assertThat(onClickActions).isNotEmpty()

                val brandTileClickAction = onClickActions.lastOrNull { it.logEvent != null }
                assertThat(brandTileClickAction).isNotNull()
                val clickLogEvent = brandTileClickAction!!.logEvent!!
                assertThat(clickLogEvent.eventName).isEqualTo("brands-brand_tile-click")
                assertThat(clickLogEvent.parameters).hasSize(3)
                assertThat(clickLogEvent.parameters[0]).isEqualTo("CATEGORY_BRAND_RESULTS_GRID|$pathIdentifier")
                assertThat(clickLogEvent.parameters[1]).isEqualTo(requestId)
                assertThat(clickLogEvent.parameters[2]).isEqualTo(expectedBrandToken)
            }
        }
    }

    @Test
    fun `get filtered component endpoint passes productImages through to brand tiles`() {
        val brand1 = testSetupHelper.createBrand(
            madeInCountry = Country.CAN,
            name = "Brand 1",
        )
        val brand2 = testSetupHelper.createBrand(
            madeInCountry = Country.CAN,
            name = "Brand 2",
        )

        val productImage1 = Image(token = "i_image1")
        val productImage2 = Image(token = "i_image2")
        val productImage3 = Image(token = "i_image3")

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = listOf(brand1.token, brand2.token),
        )

        searchServiceClient.overrideBrandProductImages(
            brandProductImagesMap = mapOf(
                brand1.token to listOf(productImage1, productImage2),
                brand2.token to listOf(productImage3),
            ),
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(response) {
            assertThat(layoutComponents!!.components).isNotEmpty()

            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(2)

            // Verify brand1 has productImages
            val brand1Component = brandTileWrapperComponents.firstOrNull {
                it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token == brand1.token.id
            }
            assertThat(brand1Component).isNotNull()
            val brand1BrandTile = brand1Component!!.tileWrapperComponent!!.tile!!.brandTile!!.brand!!
            assertThat(brand1BrandTile.productImages).hasSize(2)
            assertThat(brand1BrandTile.productImages.map { it.token }).containsExactlyInAnyOrder("i_image1", "i_image2")

            // Verify brand2 has productImages
            val brand2Component = brandTileWrapperComponents.firstOrNull {
                it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token == brand2.token.id
            }
            assertThat(brand2Component).isNotNull()
            val brand2BrandTile = brand2Component!!.tileWrapperComponent!!.tile!!.brandTile!!.brand!!
            assertThat(brand2BrandTile.productImages).hasSize(1)
            assertThat(brand2BrandTile.productImages.map { it.token }).containsExactly("i_image3")
        }
    }

    @Test
    fun `get filtered component endpoint handles brands without productImages`() {
        val brand = testSetupHelper.createBrand(
            madeInCountry = Country.CAN,
            name = "Brand Without Images",
        )

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = listOf(brand.token),
        )

        // Don't override productImages, so brand will have empty productImages

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        )

        with(response) {
            assertThat(layoutComponents!!.components).isNotEmpty()

            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(1)

            val brandTile = brandTileWrapperComponents.first().tileWrapperComponent!!.tile!!.brandTile!!.brand!!
            assertThat(brandTile.productImages).isEmpty()
        }
    }

    @Test
    fun `get filtered component endpoint returns correct brands when ships_from filter is applied`() {
        // Create brands with different shipping countries
        val canadianBrand1 = testSetupHelper.createBrand(
            shipsFromCountry = Country.CAN,
            name = "Canadian Brand 1",
        )
        val canadianBrand2 = testSetupHelper.createBrand(
            shipsFromCountry = Country.CAN,
            name = "Canadian Brand 2",
        )
        val usaBrand = testSetupHelper.createBrand(
            shipsFromCountry = Country.USA,
            name = "USA Brand",
        )

        val shipsFromCanadaKey = "${SHIPS_FROM_PREFIX}${Country.CAN.name.lowercase()}"

        // Mock the search service to return only Canadian brands when the filter is applied
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(shipsFromCanadaKey),
            brandTokens = listOf(canadianBrand1.token, canadianBrand2.token),
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf(shipsFromCanadaKey),
        )

        with(response) {
            val brandTileWrapperComponents = layoutComponents!!.components.filter {
                it.loggingData?.componentType == "TILE_WRAPPER_COMPONENT"
            }
            assertThat(brandTileWrapperComponents).hasSize(2)

            // Verify that only Canadian brands are returned
            val returnedBrandTokens = brandTileWrapperComponents.map {
                it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token
            }
            assertThat(returnedBrandTokens).containsExactlyInAnyOrder(
                canadianBrand1.token.id,
                canadianBrand2.token.id,
            )

            // Verify that USA brand is not returned
            assertThat(returnedBrandTokens).doesNotContain(usaBrand.token.id)
        }
    }

    @Test
    fun `brand first catnav records brand impressions in layout`() {
        val brands = setUpBrands(2)

        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = brands,
        )

        val response = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        )

        val layoutComponents = response.layoutComponents!!.components
        assertThat(layoutComponents).hasSize(2)
        assertThat(layoutComponents.map { it.tileWrapperComponent!!.tile!!.brandTile!!.brand!!.token })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.id })

        val expectedImpressionIdByBrandToken = layoutComponents.associate { component ->
            val brand = component.tileWrapperComponent!!.tile!!.brandTile!!.brand!!
            brand.token!! to brand.impressionId!!
        }

        val expectedPath = "/api/v2/search/brands/category/trending"
        val impressionRequest = impressionTester.getImpressionRequests()
            .single { it.path == expectedPath }
        assertThat(impressionRequest.requestId).isEqualTo(
            layoutComponents.first().loggingData?.requestId,
        )
        with(impressionRequest) {
            assertThat(requestId).isNotNull()
            assertThat(path).isEqualTo(expectedPath)
            assertThat(retailerToken).isEqualTo(retailerUserTester.token.id)
            assertThat(createdAt).isNotNull()
            assertThat(productSurfaceContainers.isNullOrBlank()).isTrue()
            assertThat(productContainerVariants.isNullOrBlank()).isTrue()
            assertThat(brandSurfaceContainers!!.split(", "))
                .hasSize(brands.size)
                .containsOnly(BrandSurfaceContainer.CATEGORY_BRAND_RESULTS_BRANDS.name)
            assertThat(brandContainerVariants!!.split(", "))
                .hasSize(brands.size)
                .containsOnly(BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY.name)
        }

        val brandImpressions = impressionTester.getBrandImpressions()
        assertThat(brandImpressions).hasSize(2)
        assertThat(brandImpressions.map { it.brandToken })
            .containsExactlyInAnyOrderElementsOf(brands.map { it.id })
        assertThat(brandImpressions.map { it.position }).containsExactlyInAnyOrder(1, 2)
        for (impression in brandImpressions) {
            assertThat(impression.requestId).isEqualTo(impressionRequest.requestId)
            assertThat(impression.dataFetchCandidateId).isEqualTo(expectedImpressionIdByBrandToken[impression.brandToken])
            assertThat(impression.retailerToken).isEqualTo(retailerUserTester.token.id)
            assertThat(impression.path).isEqualTo(expectedPath)
            assertThat(impression.createdAt).isNotNull()
            assertThat(impression.brandSurfaceContainer).isEqualTo(BrandSurfaceContainer.CATEGORY_BRAND_RESULTS_BRANDS)
            assertThat(impression.brandContainerVariant).isEqualTo(BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY)
        }
    }

    @Test
    fun `market list button state is ON_MARKET_LIST or NOT_ON_MARKET_LIST on brand-first category page with market filter`() {
        val (brandToken1, brandToken2) = setUpBrands(2)
        val filterKey = MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(filterKey),
            brandTokens = listOf(brandToken1, brandToken2),
        )
        val now = testSetupHelper.serviceEventFixture.clock.currentDateTime()
        testSetupHelper.createPromotionalEvent(
            overrideLegacyEventType = PromotionalEventType.FAIRE_MARKET_JULY_2024,
            startAt = now.minusHours(1),
            endAt = now.plusDays(6),
            marketListLaunchTime = now.minusHours(1),
        )
        retailerUserTester.addBrandsToMarketList(setOf(brandToken1), PromotionalEventType.FAIRE_MARKET_JULY_2024)

        val brandTilesByToken = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf(filterKey),
        ).layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.brandTile?.brand }
            .associateBy { it.token!! }

        assertThat(brandTilesByToken[brandToken1.id]?.marketListButtonState).isEqualTo(MarketListButtonState.ON_MARKET_LIST)
        assertThat(brandTilesByToken[brandToken2.id]?.marketListButtonState).isEqualTo(MarketListButtonState.NOT_ON_MARKET_LIST)
    }

    @Test
    fun `market list button state is HIDE_BUTTON without market filter`() {
        val brandToken = setUpBrands(1).first()
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(),
            brandTokens = listOf(brandToken),
        )

        val brandTilesByToken = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
        ).layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.brandTile?.brand }
            .associateBy { it.token!! }

        assertThat(brandTilesByToken[brandToken.id]?.marketListButtonState).isEqualTo(MarketListButtonState.HIDE_BUTTON)
    }

    @Test
    fun `market list button state is HIDE_BUTTON when no active promotional event`() {
        val brandToken = setUpBrands(1).first()
        val filterKey = MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS.first()
        searchServiceClient.overrideBrands(
            categoryPathIdentifier = CategoryPathIdentifiers.TRENDING,
            filterKeys = listOf(filterKey),
            brandTokens = listOf(brandToken),
        )

        val brandTilesByToken = retailerUserTester.getSDUIFilteredComponents(
            pathIdentity = CategoryPathIdentifiers.TRENDING,
            pageNumber = 1L,
            pageSize = 10L,
            filterKeys = listOf(filterKey),
        ).layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.brandTile?.brand }
            .associateBy { it.token!! }

        assertThat(brandTilesByToken[brandToken.id]?.marketListButtonState).isEqualTo(MarketListButtonState.HIDE_BUTTON)
    }

    private fun setUpBrands(brandNumber: Int): List<Token<BRAND>> {
        return (1..brandNumber).map { idx ->
            testSetupHelper.createBrand(
                madeInCountry = Country.CAN,
                name = "Test brand $idx",
            ).token
        }
    }
}
