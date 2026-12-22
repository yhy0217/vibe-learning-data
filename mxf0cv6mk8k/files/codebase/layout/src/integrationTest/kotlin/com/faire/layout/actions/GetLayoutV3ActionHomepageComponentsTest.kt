package com.faire.layout.actions

import com.faire.address.Country
import com.faire.app.AppHeaders.APP_OS_ANDROID
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.CoreLayoutSetting.CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.LayoutHomeFeedSettings.HOMEFEED_FPS_PAGE_SIZE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Action
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FlowLayout
import com.faire.proto.data.GetSDUIFilteredComponentsResponse
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.PaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.WebClientSize
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

private const val HOME_FEED_TEST_PAGE_SIZE = 10L // should match the value in RetailerUserTester

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class GetLayoutV3ActionHomepageComponentsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUserTester: RetailerUserTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var clock: TestClock

    private lateinit var testProductTokenList: List<Token<PRODUCT>>
    private lateinit var testBrandTokenList: List<Token<BRAND>>

    @BeforeEach
    fun beforeEach() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)

        // Create a retailer with FCO enabled
        retailerUserTester = retailerUserTesterFactory.create(
            lastOrderAt = clock.currentDateTime(),
        )

        setUpTestProducts()
    }

    @Test
    fun `home feed emits renderable product tiles when the home experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)

        val components = getMobileHomepageFPSResponse(pageNumber = 1).layoutComponents!!.components

        assertThat(components).isNotEmpty()
        assertThat(components).allSatisfy { component ->
            val tile = component.tileWrapperComponent!!.tile!!
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            with(tile.renderableProductTile!!) {
                assertThat(layout).isNotNull()
                assertThat(media!!.aspectRatio)
                    .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.SQUARE)
                assertThat(brandInfo).isNotNull()
                assertThat(testProductTokenList.map { it.toString() })
                    .contains(metadata!!.productToken)
            }
        }
    }

    @Test
    fun `home feed content availability depends on FCO`() {
        val nonFcoRetailer = retailerUserTesterFactory.create()

        // Non-FCO retailer should get content.
        val nonFcoHomeFeedTreatment = nonFcoRetailer.getHomepagePaginatedComponents(pageNumber = 1)
        assertThat(nonFcoHomeFeedTreatment.layoutComponents).isNotNull()

        // FCO retailer should get content
        val webFPS = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        assertThat(webFPS.layoutComponents).isNotNull()
    }

    @Test
    fun `home components endpoint returns market feed during active market`() {
        setupActiveMarketTakeover()

        val response = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)

        assertThat(response.layoutComponents).isNotNull()
        assertThat(response.layoutComponents!!.components).isNotEmpty()
    }

    @Test
    fun `request pagination data are validated`() {
        assertThatThrownBy {
            getMobileHomepageFPSResponse(pageNumber = 0)
        }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Page number must be greater than 0")
    }

    @Test
    fun `response contains headerComponent if isInitial page`() {
        val response = getMobileHomepageFPSResponse(pageNumber = null)

        with(response.aboveFilterBarLayoutComponents?.layout?.stackLayout) {
            assertThat(this).isNotNull()
            assertThat(this?.rowSpacing?.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(this?.rowSpacing?.tabletAndAbove).isEqualTo(Spacing.L)
        }

        // Verify all components are TileWrapperComponents
        assertThat(response.aboveFilterBarLayoutComponents?.components).isNotEmpty()
        assertThat(response.aboveFilterBarLayoutComponents?.components).hasSize(1)
        with(response.aboveFilterBarLayoutComponents?.components?.get(0)!!) {
            assertThat(loggingData!!.componentName).isEqualTo("homepage_home_feed")
            assertThat(loggingData!!.requestId).isNotNull()
            assertThat(loggingData!!.componentType).isEqualTo("HEADER_COMPONENT")
            assertThat(loggingData!!.componentContainerDefinition?.productContainerDefinition?.productContainerVariant).isEqualTo(
                ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            )
            assertThat(style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(style!!.responsiveTopSpacing!!.tabletAndAbove).isEqualTo(Spacing.R)
            assertThat(style!!.horizontalSpacing).isEqualTo(Spacing.R)
            assertThat(loggingData!!.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer).isEqualTo(
                ProductSurfaceContainer.HOME_FEED,
            )
            assertThat(headerComponent).isNotNull()

            assertThat(headerComponent?.titleElement).isNotNull()
            assertThat(headerComponent?.titleElement?.slateTextSegments).isNotEmpty()
            assertThat(headerComponent?.titleElement?.slateTextSegments?.get(0)?.content).isEqualTo("Ideas for you")
            assertThat(headerComponent?.titleElement?.slateTextSegments?.get(0)?.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(headerComponent?.titleElement?.slateTextSegments?.get(0)?.color).isEqualTo(
                ColorTokenKey.CORE_TEXT_PRIMARY,
            )

            assertThat(headerComponent?.title).isNotNull()
            assertThat(headerComponent?.title?.text).isEqualTo("Ideas for you")
            assertThat(headerComponent?.title?.style?.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(headerComponent?.title?.style?.color).isEqualTo(
                ColorTokenKey.CORE_TEXT_PRIMARY,
            )
        }
    }

    @Test
    fun `response doesnt contain headerComponent if isInitial page is false`() {
        val response = getMobileHomepageFPSResponse(pageNumber = 2)
        assertThat(response.aboveFilterBarLayoutComponents).isNull()
    }

    @Test
    fun `response contains TileWrapperComponents with proper structure and pagination`() {
        // Test with null page number (initial request)
        val initialResponse = getMobileHomepageFPSResponse(pageNumber = null)
        with(initialResponse) {
            assertThat(layoutComponents!!.components).isNotEmpty()
            layoutComponents!!.components.forEach { component ->
                validateTileComponent(component, isMobileApp = true, isCondensedTileXpEnabled = true)
            }
        }

        // Test with paginated requests
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 10)
        val firstPageResponse = getMobileHomepageFPSResponse(pageNumber = 1)
        val secondPageResponse = getMobileHomepageFPSResponse(pageNumber = 2)

        with(secondPageResponse) {
            assertThat(layoutComponents!!.components).isNotEmpty()
            layoutComponents!!.components.forEach { component ->
                validateTileComponent(component)
            }
        }

        // Verify products don't overlap between pages
        val firstPageTokens = extractProductTokensFromResponse(firstPageResponse)
        val secondPageTokens = extractProductTokensFromResponse(secondPageResponse)
        assertThat(firstPageTokens.intersect(secondPageTokens)).isEmpty()
    }

    @Test
    fun `response contains correct layout for different page sizes`() {
        // Test default mobile page size (12)
        val defaultResponse = getMobileHomepageFPSResponse(pageNumber = 1)
        validateResponseLayout(defaultResponse, expectedPageSize = 12, isMobileApp = true, isCondensedXpEnabled = true)

        // Test Android page size (6)
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 6)
        val androidResponse = getMobileHomepageFPSResponse(pageNumber = 1)
        validateResponseLayout(androidResponse, expectedPageSize = 6, isMobileApp = true, isCondensedXpEnabled = true)
    }

    @Test
    fun `when condensed xp is not enabled response returns correct product tile type`() {
        settingsMutator.writeSingleValue(CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402, false)
        // Test default mobile page size (12)
        val defaultResponse = getMobileHomepageFPSResponse(pageNumber = 1)
        validateResponseLayout(defaultResponse, expectedPageSize = 12, isMobileApp = true, isCondensedXpEnabled = false)

        // Test Android page size (6)
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 6)
        val androidResponse = getMobileHomepageFPSResponse(pageNumber = 1)
        validateResponseLayout(androidResponse, expectedPageSize = 6, isMobileApp = true, isCondensedXpEnabled = false)
    }

    @Test
    fun `web response has correct page size and layout`() {
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 10)
        val webResponse = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        validateResponseLayout(webResponse, expectedPageSize = 10, isMobileApp = false)
    }

    @Test
    fun `web with condensed xp disabled returns discovery tiles without responsive variant`() {
        settingsMutator.writeSingleValue(CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402, false)
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 10)
        val webResponse = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        validateResponseLayout(
            response = webResponse,
            expectedPageSize = 10,
            isMobileApp = false,
            isCondensedXpEnabled = false,
        )
        val tileWrapperComponents = webResponse.layoutComponents!!.components.filter { it.tileWrapperComponent != null }
        assertThat(tileWrapperComponents).hasSize(10)
        assertThat(tileWrapperComponents.map { it.viewports }.distinct()).containsExactly(listOf())
    }

    @Test
    fun `web first tile assigns condensed homepage xp on mweb viewport`() {
        settingsMutator.writeSingleValue(CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402, false)
        val webResponse = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        val firstTile = webResponse.layoutComponents!!.components.first { it.tileWrapperComponent != null }
        val condensedAssign = firstTile.onView.single {
            it.assignSetting?.settingName == CONDENSED_HOMEPAGE_TILES_ON_MOBILE_260402.name
        }.assignSetting!!
        assertThat(condensedAssign.viewports).containsExactly(WebClientSize.MOBILE)
    }

    @Test
    fun `debugging info gets returned correctly`() {
        // Test basic debug info availability
        val basicResponse = actionScopedRequestInformationProvider.asMobileClient(appVersion = "25.42.0") {
            retailerUserTester.getHomepagePaginatedComponentsWithDebugInfo(pageNumber = 1)
        }
        assertThat(basicResponse.retrievalDebugInfoQueries).isNotNull()
        assertThat(basicResponse.retrievalDebugInfoQueries).isNotEmpty()

        // Test paginated debug info with employee retailer
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 10)
        val employeeRetailer = retailerUserTesterFactory.create(
            isEmployee = true,
            lastOrderAt = clock.currentDateTime(),
        )

        val firstPageResponse = employeeRetailer.getHomepagePaginatedComponentsWithDebugInfo(pageNumber = 1)
        validateDebugInfoResponse(
            response = firstPageResponse,
            expectedSize = 10,
            expectedTokens = testProductTokenList.take(10).map {
                it.id
            },
        )

        val secondPageResponse = employeeRetailer.getHomepagePaginatedComponentsWithDebugInfo(pageNumber = 2)
        val expectedSecondPageSize = testProductTokenList.size - 10
        validateDebugInfoResponse(
            response = secondPageResponse,
            expectedSize = expectedSecondPageSize,
            expectedTokens = testProductTokenList.drop(10).map {
                it.id
            },
        )
    }

    @Test
    fun `all pages of a single feed share the same request id`() {
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 10)

        val firstPageResponse = getMobileHomepageFPSResponse(pageNumber = 1)
        val firstPageRequestId = firstPageResponse.layoutComponents!!.components.first().loggingData!!.requestId
        val secondPageResponse = getMobileHomepageFPSResponse(pageNumber = 2)
        val secondPageRequestId = secondPageResponse.layoutComponents!!.components.first().loggingData!!.requestId
        assertThat(firstPageRequestId).isEqualTo(secondPageRequestId)
    }

    // This test is flaky
    @Disabled
    @Test
    fun `different devices of the same account will not change each others feed content`() {
        settingsMutator.writeSingleValue(HOMEFEED_FPS_PAGE_SIZE, 10)

        // Create two different retailer user testers to simulate different devices/sessions
        val device1User = retailerUserTesterFactory.create(lastOrderAt = clock.currentDateTime())
        val device2User = retailerUserTesterFactory.create(lastOrderAt = clock.currentDateTime())

        val device1Page1 = actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS) {
            device1User.getHomepagePaginatedComponents(pageNumber = 1)
        }
        val device1Page1RequestId = device1Page1.layoutComponents!!.components.first().loggingData!!.requestId

        val device2Page1 = actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_ANDROID) {
            device2User.getHomepagePaginatedComponents(pageNumber = 1)
        }
        val device2Page1RequestId = device2Page1.layoutComponents!!.components.first().loggingData!!.requestId

        val device1Page2 = actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS) {
            device1User.getHomepagePaginatedComponents(pageNumber = 2)
        }
        val device1Page2RequestId = device1Page2.layoutComponents!!.components.first().loggingData!!.requestId

        // Device 1's page 1 and page 2 should have the same request ID (from cache)
        assertThat(device1Page1RequestId).isEqualTo(device1Page2RequestId)
        // Device 1 and Device 2 should have different request IDs (different users/sessions)
        assertThat(device1Page1RequestId).isNotEqualTo(device2Page1RequestId)
    }

    @Test
    fun `homepage mobile - grid immersion setting disabled returns default spacing`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        val response = getMobileHomepageFPSResponse(pageNumber = 1)

        // Verify default column spacing (XS for mobile), row spacing is always SPACING_NONE
        with(response.layoutComponents!!.layout!!.flowLayout!!) {
            assertThat(columnSpacing!!.mobileAndAbove).isEqualTo(Spacing.XS)
            assertThat(rowSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(rowSpacing!!.tabletAndAbove).isEqualTo(Spacing.SPACING_NONE)
        }
    }

    @Test
    fun `homepage mobile - grid immersion setting assignment is propagated to first tile`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)
        val response = getMobileHomepageFPSResponse(pageNumber = 1)

        // First tile should have setting assignment in Component.onView
        val firstComponent = response.layoutComponents!!.components.first()
        val settingAssignments = firstComponent.onView.mapNotNull { it.assignSetting?.settingName }
        assertThat(settingAssignments).contains(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)

        // Other tiles should not have the setting assignment
        response.layoutComponents!!.components.drop(1).forEach { component ->
            val settings = component.onView.mapNotNull { it.assignSetting?.settingName }
            assertThat(settings).doesNotContain(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)
        }
    }

    @Test
    fun `homepage DISCOVER tiles have caseSizeText null and availabilityInfo set`() {
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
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
        searchServiceClient.clearRecommendedProducts()
        searchServiceClient.addRecommendedRpcProducts(
            listOf(
                RpcProduct(token = product.token.id, productCandidateId = "id_${product.token.id}"),
            ),
        )

        val response = getMobileHomepageFPSResponse(pageNumber = 1)

        val productTile = response.layoutComponents!!.components
            .mapNotNull { it.tileWrapperComponent?.tile?.productTile }
            .first()

        assertThat(productTile.product?.caseSizeText).isNull()
        assertThat(productTile.product?.availabilityInfo).isEqualTo("Only 2 left")
    }

    private fun validateFlowLayoutSpacing(flowLayout: FlowLayout) {
        assertThat(
            flowLayout.rowSpacing,
        ).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.SPACING_NONE,
                tabletAndAbove = Spacing.SPACING_NONE,
                desktopAndAbove = Spacing.SPACING_NONE,
            ),
        )

        assertThat(
            flowLayout.columnSpacing,
        ).isEqualTo(
            ResponsiveSpacing(
                mobileAndAbove = Spacing.XXS,
                tabletAndAbove = Spacing.R,
                desktopAndAbove = Spacing.R,
            ),
        )
    }

    private fun validatePaginationData(
        pageNumber: Long,
        pageSize: Long = 10L,
        paginationData: PaginationData,
        totalResults: Long = 1500L,
    ) {
        assertThat(paginationData).isEqualTo(
            PaginationData(
                pageNumber = pageNumber,
                pageSize = pageSize,
                pageCount = totalResults / pageSize,
                totalResults = totalResults,
            ),
        )
    }

    private fun validateTileComponent(
        testTileComponent: Component,
        isCondensedTileXpEnabled: Boolean = true,
        isMobileApp: Boolean = true,
    ) {
        with(testTileComponent) {
            assertThat(tileWrapperComponent).isNotNull()
            assertThat(loggingData).isNotNull()
            assertThat(loggingData!!.componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
            assertThat(loggingData!!.componentName).isEqualTo("homepage_home_feed")

            // Verify tile structure
            val tile = tileWrapperComponent!!.tile
            assertThat(tile).isNotNull()
            assertThat(tile!!.productTile).isNotNull()

            // Since products are shuffled, verify the product token is from our expected list
            val actualProductToken = tile.productTile!!.product!!.product!!.token!!
            assertThat(testProductTokenList.map { it.toString() }).contains(actualProductToken)

            // Find the matching brand token for this product token
            val productIndex = testProductTokenList.indexOfFirst { it.toString() == actualProductToken }
            val expectedBrandToken = testBrandTokenList[productIndex]

            when {
                isMobileApp && isCondensedTileXpEnabled -> {
                    assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.CONDENSED)
                    assertThat(tile.productTile!!.responsiveVariant).isNull()
                }
                isMobileApp && !isCondensedTileXpEnabled -> {
                    assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
                    assertThat(tile.productTile!!.responsiveVariant).isNull()
                }
                isCondensedTileXpEnabled -> {
                    assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
                    assertThat(tile.productTile!!.responsiveVariant).isEqualTo(
                        Tile.ResponsiveProductTileVariant(
                            mobileAndAbove = Tile.ProductTileVariant.CONDENSED,
                            tabletAndAbove = Tile.ProductTileVariant.DISCOVERY_TILE,
                        ),
                    )
                }
                else -> {
                    assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
                    assertThat(tile.productTile!!.responsiveVariant).isNull()
                }
            }
            assertThat(tile.productTile!!.brandInfo!!.token).isEqualTo(expectedBrandToken.toString())
            assertThat(tile.loggingData).isNotNull()
            assertThat(tile.loggingData!!.instanceIdentifier).isEqualTo(actualProductToken)
            // Since products are shuffled, tile position should be within the valid range for this page
            // but we can't predict the exact position
            assertThat(tile.loggingData!!.tilePosition).isGreaterThan(0)
            if (isMobileApp) {
                assertThat(tile.onClick).isEqualTo(
                    listOf(
                        Action(
                            navigate = NavigateAction(
                                link = "https://www.faire.com/product/$actualProductToken",
                            ),
                        ),
                    ),
                )
            } else {
                // Verify no click actions for web client; FE ProductLink owns navigation.
                assertThat(tile.onClick).isEmpty()
            }

            // Validate bottom spacing based on viewport and condensed XP
            assertThat(style).isNotNull()
            assertThat(style!!.responsiveBottomSpacing).isNotNull()
            val responsiveSpacing = style!!.responsiveBottomSpacing!!
            val expectedMobileSpacing = if (isCondensedTileXpEnabled) Spacing.S else Spacing.XXS
            assertThat(responsiveSpacing.mobileAndAbove).isEqualTo(expectedMobileSpacing)
            assertThat(responsiveSpacing.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveSpacing.desktopAndAbove).isEqualTo(Spacing.L)
        }
    }

    private fun getMobileHomepageFPSResponse(pageNumber: Long?, pageSize: Long = HOME_FEED_TEST_PAGE_SIZE): GetSDUIFilteredComponentsResponse {
        return actionScopedRequestInformationProvider.asMobileClient(appVersion = "25.42.0") {
            retailerUserTester.getHomepagePaginatedComponents(pageNumber = pageNumber, pageSize = pageSize)
        }
    }

    private fun extractProductTokensFromResponse(response: GetSDUIFilteredComponentsResponse): Set<String> {
        return response.layoutComponents?.components?.mapNotNull { component ->
            component.tileWrapperComponent?.tile?.productTile?.product?.product?.token
        }?.toSet() ?: setOf()
    }

    private fun validateDebugInfoResponse(
        response: GetSDUIFilteredComponentsResponse,
        expectedSize: Int,
        expectedTokens: List<String>,
    ) {
        // Verify debug info is returned
        assertThat(response.retrievalDebugInfoQueries).isNotNull()
        assertThat(response.retrievalDebugInfoQueries).isNotEmpty()

        // Verify products are correct and have debug info
        assertThat(response.layoutComponents!!.components).hasSize(expectedSize)
        assertThat(
            response.layoutComponents!!.components.map {
                it.tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!.token
            },
        ).containsExactlyInAnyOrderElementsOf(expectedTokens)

        response.layoutComponents!!.components.forEach { component ->
            val tile = component.tileWrapperComponent!!.tile!!.productTile!!
            assertThat(tile.product!!.retrievalAndRankingDebugInfo).isNotNull()
            with(tile.product!!.retrievalAndRankingDebugInfo!!) {
                assertThat(retrievalDebugInfo!!.selectedSource!!.rank).isGreaterThan(0)
                assertThat(rankingDebugInfo!!.steps.single().positionAfterStep).isGreaterThan(0)
            }
        }
    }

    private fun setUpTestProducts() {
        val testProducts = List(12) {
            val testBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
            )
        }
        val testProductTokens = testProducts.map { it.token }
        testProductTokenList = testProductTokens
        testBrandTokenList = testProducts.map { it.brandToken }
        searchServiceClient.addRecommendedRpcProducts(testProductTokens.map { RpcProduct(token = it.id, productCandidateId = "id_$it") })
    }

    private fun setupActiveMarketTakeover() {
        val now = clock.currentDateTime()
        testSetupHelper.createPromotionalEvent(
            startAt = now.minusHours(1),
            endAt = now.plusDays(1),
            marketListLaunchTime = now.minusDays(2),
        )
        clock.setNow(now)
    }

    /**
     * todo(Victoria) update this to be 4 columns for tablet and 6 for XL Desktop
     */
    private fun validateResponseLayout(
        response: GetSDUIFilteredComponentsResponse,
        expectedPageSize: Long,
        isMobileApp: Boolean,
        isCondensedXpEnabled: Boolean = true,
        expectedTotalResults: Long = 1500L,
    ) {
        with(response) {
            assertThat(layoutComponents!!.layout).isNotNull()
            assertThat(layoutComponents!!.components).isNotEmpty()

            validateFlowLayoutSpacing(layoutComponents!!.layout!!.flowLayout!!)
            validatePaginationData(
                pageNumber = 1L,
                pageSize = expectedPageSize,
                paginationData = paginationData!!,
                totalResults = expectedTotalResults,
            )

            val tileWrapperComponents = layoutComponents!!.components.filter { it.tileWrapperComponent != null }
            for (component in tileWrapperComponents) {
                validateTileComponent(
                    testTileComponent = component,
                    isCondensedTileXpEnabled = isCondensedXpEnabled,
                    isMobileApp = isMobileApp,
                )
            }
        }

        if (isMobileApp) {
            assertMobileAppResponsiveComponentLayoutConfigs(response, expectedPageSize.toInt())
        } else {
            assertWebResponsiveComponentLayoutConfigs(
                response = response,
                pageSize = expectedPageSize.toInt(),
            )
        }
    }

    private fun assertWebResponsiveComponentLayoutConfigs(
        response: GetSDUIFilteredComponentsResponse,
        pageSize: Int,
    ) {
        val expectedComponentIndices = List(pageSize) { it }

        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                expectedComponentIndices,
            )
            assertThat(mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(pageSize) { 50f },
            )
            assertThat(tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                expectedComponentIndices,
            )
            assertThat(tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(pageSize) { 20f },
            )
            assertThat(desktopAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                expectedComponentIndices,
            )
            assertThat(desktopAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(pageSize) { 20f },
            )
            assertThat(xLargeAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                expectedComponentIndices,
            )
            assertThat(xLargeAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(pageSize) { 16.6f },
            )
        }
    }

    private fun assertMobileAppResponsiveComponentLayoutConfigs(
        response: GetSDUIFilteredComponentsResponse,
        pageSize: Int,
    ) {
        with(response.layoutComponents!!.layout!!.flowLayout!!.responsiveComponentLayoutConfigs!!) {
            assertThat(mobileAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(pageSize) { it },
            )
            assertThat(mobileAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(pageSize) { 50f },
            )
            assertThat(tabletAndAbove.map { it.componentIndex }).containsExactlyElementsOf(
                List(pageSize) { it },
            )
            assertThat(tabletAndAbove.map { it.componentWidth }).containsExactlyElementsOf(
                List(pageSize) { 25f },
            )
        }
    }
}
