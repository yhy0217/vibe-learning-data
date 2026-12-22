package com.faire.layout.category_page.grid

import com.faire.badges.CatNavBadgeRenderingConfigProvider
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationCatNavFilterKey
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.CatNavLayoutSetting.CATNAV_INFINITE_SCROLL_WEB_261014
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.CatNavLayoutSetting.CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109
import com.faire.layout.LayoutSetting.SDUI_BROWSE_DATA_LOGGING_PARALLELIZE
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.fromLeanProductTileBrandForProductTile
import com.faire.layout.server_driven_ui_page_composers.CategoryPageTileLoggingEvents
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentData
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ProductTileScreenContainer
import com.faire.proto.data.ProductWithBrandInfoTile
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.products.PromotedType
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.ProductCatNavApiInteractionRecorder
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.ExecutorService

private const val BRAND_TOKEN = "b_1"
private const val HINT_SEEN_COUNT = 0L
private const val PRODUCT_LINK = "/product/test"
private const val BRAND_FIRST_PATH = "women|apparel_2|brand_first"
private val NO_CAROUSEL = ProductTileImageCarouselExperimentData(
    isImageCarouselEnabled = false,
    firstCarouselTileIndex = -1,
    showHintOnFirstTile = false,
)

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageProductGridProducerRecommenderTest {
    private val settings = mockk<Settings>()
    private val productCatNavApiInteractionRecorder = mockk<ProductCatNavApiInteractionRecorder>(relaxed = true)
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactory = mockk<UrlFactory>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val containerStyleApplier = mockk<ProductTileContainerStyleApplier>()
    private val carouselExperimentFactory = mockk<ProductTileImageCarouselExperimentFactory>()
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()
    private val findSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>()
    private val navigationTreeService = mockk<NavigationTreeService>()
    private val catNavBadgeRenderingConfigProvider = mockk<CatNavBadgeRenderingConfigProvider>()
    private val navigationTree = mockk<CategoryTree>()
    private val executor = mockk<ExecutorService>()
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns null
    }

    private val recommender = CategoryPageProductGridProducerRecommender(
        productTileComponentsBuilder = CategoryPageProductTileComponentsBuilder(
            settings = settings,
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            sduiNavigationLinkResolver = sduiNavigationLinkResolver,
            containerStyleApplier = containerStyleApplier,
            carouselExperimentFactory = carouselExperimentFactory,
            renderableTileAdaptorResolver = renderableTileAdaptorResolver,
            findSimilarTilePostProcessor = findSimilarTilePostProcessor,
            impressionPathResolver = GridFixtures.impressionPathResolver(),
        ),
        catNavInteractionRecorder = CategoryPageCatNavInteractionRecorder(
            productCatNavApiInteractionRecorder = productCatNavApiInteractionRecorder,
            settings = settings,
            executor = executor,
            actionScopedRequestInformation = actionScopedRequestInformation,
        ),
        carouselExperimentFactory = carouselExperimentFactory,
        navigationTreeService = navigationTreeService,
        catNavBadgeRenderingConfigProvider = catNavBadgeRenderingConfigProvider,
    )

    @BeforeEach
    fun setUp() {
        every { navigationTree.findCategoryByPathIdentifier(GridFixtures.PRODUCT_CATEGORY) } returns
            Category(pathIdentifier = GridFixtures.PRODUCT_CATEGORY, isProductBased = true)
        every { urlFactoryBuilderProvider.get() } returns mockk {
            every { build(viewOnTheWeb = true) } returns urlFactory
        }
        every { urlFactory.productPage(any(), any(), any()) } returns "https://faire.com/product/test".toHttpUrl()
        every { sduiNavigationLinkResolver.resolveLink(any()) } returns PRODUCT_LINK
        every { containerStyleApplier.gridContainerStyle() } returns LeanProductTile.ContainerStyle.DEFAULT
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null
        every { findSimilarTilePostProcessor.hideForVisualOverwhelmTreatment(any()) } answers { firstArg() }
        every { settings.get(SDUI_BROWSE_DATA_LOGGING_PARALLELIZE) } returns false
        every { settings.get(GridFixtures.RETAILER_SESSION_DATA, CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109) } returns false
        every { carouselExperimentFactory.getHintSeenCount(any(), any()) } returns HINT_SEEN_COUNT
        every { carouselExperimentFactory.create(any(), any(), any(), any(), any()) } returns NO_CAROUSEL
    }

    @Test
    fun `produces returns null without a search input`() {
        assertThat(recommender.produces(context(), null, productsResponse(count = 2), GridFixtures.PAGE_SIZE)).isNull()
    }

    @Test
    fun `produces returns null when the product search is missing or empty`() {
        val context = context()

        assertThat(recommender.produces(context, GridFixtures.searchInput(), null, GridFixtures.PAGE_SIZE)).isNull()
        assertThat(recommender.produces(context, GridFixtures.searchInput(), productsResponse(count = 0), GridFixtures.PAGE_SIZE))
            .isNull()
    }

    @Test
    fun `produces gathers recovery keys, page inputs and search logging inputs`() {
        val context = context()
        val requestedSearchInput = GridFixtures.searchInput(filterKeys = listOf("maker_minimum:100"), pageNumber = 2L)

        val data = recommender.produces(
            context,
            requestedSearchInput,
            productsResponse(
                count = 3,
                promotedIndices = setOf(1),
                settingsToAssignOnGridView = setOf("SEARCH_SETTING"),
            ),
            GridFixtures.PAGE_SIZE,
        ) as CategoryPageProductGridData

        with(data) {
            assertThat(recoveryKeys.map { Triple(it.token.id, it.impressionId, it.isPromoted) }).containsExactly(
                Triple(productToken(0), "impression_0", null),
                Triple(productToken(1), "impression_1", true),
                Triple(productToken(2), "impression_2", null),
            )
            assertThat(recoveryKeys.map { it.promotedBy.isNotEmpty() }).containsExactly(false, true, false)
            assertThat(recoveryKeys.map { it.cachedRequestId to it.postSlottingCandidateSetId })
                .containsOnly("cached-request" to "candidate-set")
            assertThat(searchInput).isEqualTo(requestedSearchInput)
            assertThat(requestId).isEqualTo(GridFixtures.SEARCH_REQUEST_ID)
            assertThat(pageSize).isEqualTo(GridFixtures.PAGE_SIZE)
            assertThat(isInfiniteScrollEligible).isTrue()
            assertThat(isCatNavRedesignEligible).isTrue()
            assertThat(settingsToAssignOnGridView).containsExactly("SEARCH_SETTING")
            assertThat(promotedProductIndices).containsExactly(1)
            assertThat(imageCarouselHintSeenCount).isEqualTo(HINT_SEEN_COUNT)
        }
    }

    @Test
    fun `produces generates a request id when search returns none`() {
        val data = recommender.produces(
            context(),
            GridFixtures.searchInput(),
            productsResponse(count = 1, requestId = null),
            GridFixtures.PAGE_SIZE,
        ) as CategoryPageProductGridData

        assertThat(data.requestId).isNotBlank().isNotEqualTo(GridFixtures.SEARCH_REQUEST_ID)
    }

    @Test
    fun `badge rendering config comes from the catnav filters of the requested path`() {
        val filters = listOf(mockk<NavigationCatNavFilterKey>())
        every { navigationTreeService.getCatNavFiltersForPathIdentifier(GridFixtures.PRODUCT_CATEGORY) } returns filters
        every { catNavBadgeRenderingConfigProvider.get(filters.toSet()) } returns LegacyRenderingConfig.EVALUATE

        assertThat(recommender.badgeRenderingConfig(context())).isEqualTo(LegacyRenderingConfig.EVALUATE)
    }

    @Test
    fun `convert builds the same web tile wrapper the legacy composer builds`() {
        val data = gridData(count = 1)

        val component = recommender.convert(context(), data, batch(data)).single()

        val leanProductTile = leanProductTile(index = 0).copy(badgeList = BadgeList(badges = listOf()))
        val expected = Component(
            id = component.id,
            isRequiredForInteractivity = true,
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = ProductTileScreenContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS.name,
                requestId = GridFixtures.SEARCH_REQUEST_ID,
                impressionPath = GridFixtures.PRODUCT_IMPRESSION_PATH,
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.CATEGORY_PRODUCT_RESULTS_PRODUCTS,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    loggingData = TileLoggingData(instanceIdentifier = productToken(0), tilePosition = 1),
                    productWithBrandInfoTile = ProductWithBrandInfoTile(
                        product = leanProductTile,
                        brand = BrandTile.fromLeanProductTileBrandForProductTile(LeanProductTile.Brand(token = BRAND_TOKEN)),
                    ),
                ),
            ),
            onView = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = CategoryPageTileLoggingEvents.PRODUCTS_BATCH_VIEW,
                        parameters = listOf(GridFixtures.SEARCH_REQUEST_ID, productToken(0)),
                    ),
                ),
                Action(assignSetting = AssignSettingAction(settingName = MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)),
            ),
        )
        assertThat(component).isEqualTo(expected)
    }

    @Test
    fun `convert keeps recovery key order with page-local positions on later pages`() {
        val data = gridData(count = 3, pageNumber = 3L)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components.map { it.tile().loggingData!!.instanceIdentifier })
            .containsExactly(productToken(0), productToken(1), productToken(2))
        assertThat(components.map { it.tile().loggingData!!.tilePosition }).containsExactly(1, 2, 3)
        assertThat(components.map { it.loggingData!!.requestId }).containsOnly(GridFixtures.SEARCH_REQUEST_ID)
    }

    @Test
    fun `only the first five tiles are required for interactivity`() {
        val data = gridData(count = 6)

        assertThat(recommender.convert(context(), data, batch(data)).map { it.isRequiredForInteractivity })
            .containsExactly(true, true, true, true, true, false)
    }

    @Test
    fun `first tile carries the search settings, then immersion, and later tiles carry none`() {
        val data = gridData(count = 2, settingsToAssignOnGridView = setOf("SEARCH_SETTING"))

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components[0].assignedSettingNames())
            .containsExactly("SEARCH_SETTING", MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)
        assertThat(components[1].assignedSettingNames()).isEmpty()
    }

    @Test
    fun `app builds discovery product tiles with navigation and the condensed assignment`() {
        every { containerStyleApplier.gridContainerStyle() } returns LeanProductTile.ContainerStyle.IMMERSIVE
        val data = gridData(count = 2)

        val components = recommender.convert(context(isMobileApp = true), data, batch(data))

        with(components[0].tile().productTile!!) {
            assertThat(variant).isEqualTo(Tile.ProductTileVariant.DISCOVERY_TILE)
            assertThat(product!!.containerStyle).isEqualTo(LeanProductTile.ContainerStyle.IMMERSIVE)
            assertThat(brandInfo!!.token).isEqualTo(BRAND_TOKEN)
        }
        assertThat(components[0].tile().onClick).containsExactly(Action(navigate = NavigateAction(link = PRODUCT_LINK)))
        assertThat(components[0].assignedSettingNames()).containsExactly(
            CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109.name,
            MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name,
        )
    }

    @Test
    fun `app with condensed tiles enabled builds condensed product tiles`() {
        every { settings.get(GridFixtures.RETAILER_SESSION_DATA, CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109) } returns true
        val data = gridData(count = 2)

        val components = recommender.convert(context(isMobileApp = true), data, batch(data))

        assertThat(components.map { it.tile().productTile!!.variant }).containsOnly(Tile.ProductTileVariant.CONDENSED)
    }

    @Test
    fun `web ignores the condensed tiles setting`() {
        every { settings.get(GridFixtures.RETAILER_SESSION_DATA, CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109) } returns true
        val data = gridData(count = 1)

        val component = recommender.convert(context(), data, batch(data)).single()

        assertThat(component.tile().productTile).isNull()
        assertThat(component.tile().productWithBrandInfoTile).isNotNull()
        assertThat(component.assignedSettingNames()).doesNotContain(CONDENSED_TILES_ON_MOBILE_CAT_NAV_261109.name)
    }

    @Test
    fun `infinite scroll assignment lands on the twelfth tile of the first page only when eligible`() {
        val eligible = gridData(count = 13).copy(isInfiniteScrollEligible = true)
        val ineligible = gridData(count = 13)

        val eligibleComponents = recommender.convert(context(), eligible, batch(eligible))
        val ineligibleComponents = recommender.convert(context(), ineligible, batch(ineligible))

        val tilesWithAssignment = eligibleComponents.mapIndexedNotNull { index, component ->
            index.takeIf { CATNAV_INFINITE_SCROLL_WEB_261014.name in component.assignedSettingNames() }
        }
        assertThat(tilesWithAssignment).containsExactly(11)
        assertThat(ineligibleComponents.flatMap { it.assignedSettingNames() })
            .doesNotContain(CATNAV_INFINITE_SCROLL_WEB_261014.name)
    }

    @Test
    fun `infinite scroll assignment is not repeated on later pages`() {
        val data = gridData(count = 13, pageNumber = 2L).copy(isInfiniteScrollEligible = true)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components.flatMap { it.assignedSettingNames() })
            .doesNotContain(CATNAV_INFINITE_SCROLL_WEB_261014.name)
    }

    @Test
    fun `catnav redesign is assigned on the first tile when eligible`() {
        val data = gridData(count = 2, settingsToAssignOnGridView = setOf("SEARCH_SETTING"))
            .copy(isCatNavRedesignEligible = true)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components[0].assignedSettingNames()).containsExactly(
            "SEARCH_SETTING",
            CATNAV_REDESIGN_XP_261120.name,
            MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name,
        )
        assertThat(components[1].assignedSettingNames()).isEmpty()
    }

    @Test
    fun `catnav redesign is not assigned when not eligible`() {
        val data = gridData(count = 2)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components.flatMap { it.assignedSettingNames() }).doesNotContain(CATNAV_REDESIGN_XP_261120.name)
    }

    @Test
    fun `seasonal hub and hub subcategory are eligible for catnav redesign but not infinite scroll`() {
        val seasonalHubData = producedData(pathIdentifier = CategoryPathIdentifiers.HALLOWEEN_SHOP)
        val hubSubcategoryData = producedData(pathIdentifier = CategoryPathIdentifiers.HALLOWEEN_SHOP_KIDS_COSTUMES)

        assertThat(seasonalHubData.isCatNavRedesignEligible).isTrue()
        assertThat(seasonalHubData.isInfiniteScrollEligible).isFalse()
        assertThat(hubSubcategoryData.isCatNavRedesignEligible).isTrue()
        assertThat(hubSubcategoryData.isInfiniteScrollEligible).isFalse()
    }

    @Test
    fun `seasonal hub assigns catnav redesign on the first tile`() {
        val data = producedData(pathIdentifier = CategoryPathIdentifiers.HALLOWEEN_SHOP, count = 2)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components[0].assignedSettingNames()).contains(CATNAV_REDESIGN_XP_261120.name)
    }

    @Test
    fun `brand-first page is eligible for catnav redesign but not infinite scroll`() {
        val data = producedData(pathIdentifier = BRAND_FIRST_PATH, isProductBased = false)

        assertThat(data.isCatNavRedesignEligible).isTrue()
        assertThat(data.isInfiniteScrollEligible).isFalse()
    }

    @Test
    fun `native app, faire source and reorder hub pages are not eligible for catnav redesign`() {
        val eligibilityByPage = mapOf(
            "native app" to producedData(isMobileApp = true),
            "faire source" to producedData(pathIdentifier = CategoryPathIdentifiers.FAIRE_SOURCE),
            "reorder hub" to producedData(pathIdentifier = CategoryPathIdentifiers.REORDER_HUB),
        ).mapValues { (_, data) -> data.isCatNavRedesignEligible }

        assertThat(eligibilityByPage.filterValues { it }).isEmpty()
    }

    @Test
    fun `app never assigns catnav redesign`() {
        val appData = recommender.produces(
            context(isMobileApp = true),
            GridFixtures.searchInput(),
            productsResponse(count = 2),
            GridFixtures.PAGE_SIZE,
        ) as CategoryPageProductGridData

        val components = recommender.convert(context(isMobileApp = true), appData, batch(appData))

        assertThat(components.flatMap { it.assignedSettingNames() }).doesNotContain(CATNAV_REDESIGN_XP_261120.name)
    }

    @Test
    fun `image carousel is applied when enabled and a tile has multiple images`() {
        every { carouselExperimentFactory.create(any(), any(), any(), any(), any()) } returns
            carouselOnTile(firstCarouselTileIndex = 1)
        val data = gridData(count = 3)

        val components = recommender.convert(context(), data, batch(data, imageCounts = listOf(1, 2, 1)))

        assertThat(components.map { it.tile().productWithBrandInfoTile!!.product!!.imageCarousel }).doesNotContainNull()
        assertThat(components[1].assignedSettingNames()).contains(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
        assertThat(components[0].assignedSettingNames()).doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
    }

    @Test
    fun `image carousel assignment fires on the carousel tile when an earlier tile has no product`() {
        every { carouselExperimentFactory.create(any(), any(), any(), any(), any()) } returns
            carouselOnTile(firstCarouselTileIndex = 1)
        val data = gridData(count = 3)
        val tilesByImpressionId = data.recoveryKeys.indices.associate { index ->
            "impression_$index" to leanProductTile(index = index, imageCount = if (index == 2) 2 else 1)
        }
        val tileWithoutProduct = tilesByImpressionId.getValue("impression_0").let { tile ->
            tile.copy(product = tile.product!!.copy(token = null))
        }
        val batch = GridFixtures.tileBatch(
            leanProductTilesByImpressionId = tilesByImpressionId + ("impression_0" to tileWithoutProduct),
            leanProductTileBrands = mapOf(BRAND_TOKEN to LeanProductTile.Brand(token = BRAND_TOKEN)),
        )

        val components = recommender.convert(context(), data, batch)

        verify {
            carouselExperimentFactory.create(
                settings = any(),
                retailerSessionData = any(),
                leanProductTiles = match { tiles -> tiles.map { it.product?.token } == listOf(productToken(1), productToken(2)) },
                isFirstPage = any(),
                hintSeenCount = any(),
            )
        }
        assertThat(components).hasSize(2)
        assertThat(components.map { it.assignedSettingNames().contains(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name) })
            .containsExactly(false, true)
    }

    @Test
    fun `image carousel is not applied when no tile has multiple images`() {
        every { carouselExperimentFactory.create(any(), any(), any(), any(), any()) } returns
            carouselOnTile(firstCarouselTileIndex = -1)
        val data = gridData(count = 2)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components.map { it.tile().productWithBrandInfoTile!!.product!!.imageCarousel }).containsOnlyNulls()
        assertThat(components.flatMap { it.assignedSettingNames() })
            .doesNotContain(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602.name)
    }

    @Test
    fun `renderable tile adaptor replaces the legacy product tile when enabled`() {
        val renderableTile = RenderableProductTile(metadata = RenderableProductTileMetadata(productToken = productToken(0)))
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor> {
            every { adapt(any(), any()) } returns renderableTile
        }
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_CATEGORY_261005,
            )
        } returns adaptor
        val data = gridData(count = 1)

        val tile = recommender.convert(context(), data, batch(data)).single().tile()

        assertThat(tile.renderableProductTile).isEqualTo(renderableTile)
        assertThat(tile.productWithBrandInfoTile).isNull()
        assertThat(tile.productTile).isNull()
    }

    @Test
    fun `convert records catnav interactions for the recovered tiles`() {
        val data = gridData(count = 2, promotedProductIndices = listOf(1))

        recommender.convert(context(), data, batch(data))

        verify {
            productCatNavApiInteractionRecorder.recordInteractions(
                categoryPathIdentifier = GridFixtures.PRODUCT_CATEGORY,
                pageNumber = 1L,
                filterKeys = listOf("maker_minimum:100"),
                productTokenToBrandToken = mapOf(productToken(0) to BRAND_TOKEN, productToken(1) to BRAND_TOKEN),
                promotedProductsIndices = listOf(1),
                productTokens = listOf(productToken(0), productToken(1)),
                parallelExecutor = null,
            )
        }
    }

    @Test
    fun `convert records interactions in parallel when the setting is enabled`() {
        every { settings.get(SDUI_BROWSE_DATA_LOGGING_PARALLELIZE) } returns true
        val data = gridData(count = 1)

        recommender.convert(context(), data, batch(data))

        verify {
            productCatNavApiInteractionRecorder.recordInteractions(any(), any(), any(), any(), any(), any(), executor)
        }
    }

    @Test
    fun `convert returns no components when no tiles were recovered`() {
        val data = gridData(count = 2)

        assertThat(recommender.convert(context(), data, TileBatch.EMPTY)).isEmpty()
    }

    private fun context(isMobileApp: Boolean = false): CategoryPageGridTestContext {
        return CategoryPageGridTestContext(
            isMobileApp = isMobileApp,
            navigationPath = GridFixtures.PRODUCT_CATEGORY,
            navigationTree = navigationTree,
        )
    }

    private fun producedData(
        pathIdentifier: String = GridFixtures.PRODUCT_CATEGORY,
        isMobileApp: Boolean = false,
        isProductBased: Boolean = true,
        count: Int = 1,
    ): CategoryPageProductGridData {
        every { navigationTree.findCategoryByPathIdentifier(pathIdentifier) } returns
            Category(pathIdentifier = pathIdentifier, isProductBased = isProductBased)
        return recommender.produces(
            context(isMobileApp = isMobileApp),
            GridFixtures.searchInput(categoryPathIdentifier = pathIdentifier),
            productsResponse(count = count),
            GridFixtures.PAGE_SIZE,
        ) as CategoryPageProductGridData
    }

    private fun productToken(index: Int): String = "p_$index"

    private fun recoveryKey(index: Int): ProductForEnrichment {
        return ProductForEnrichment(
            token = productToken(index).toToken(),
            impressionId = "impression_$index",
        )
    }

    private fun productsResponse(
        count: Int,
        requestId: String? = GridFixtures.SEARCH_REQUEST_ID,
        promotedIndices: Set<Int> = setOf(),
        settingsToAssignOnGridView: Set<String> = setOf(),
    ): ProductsCatNavClient.ProductsCatNavResponse {
        return ProductsCatNavClient.ProductsCatNavResponse(
            productTokens = (0 until count).map { productToken(it).toToken() },
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = GridFixtures.PAGE_SIZE,
                pageCount = 1L,
                totalResults = count.toLong(),
            ),
            promotedTypesByIndex = promotedIndices.associateWith {
                PromotedTypeList(promotedTypes = listOf(PromotedType.ADS))
            },
            retrievalAndRankingDebugInfo = null,
            impressionIdByIndex = (0 until count).associateWith { "impression_$it" },
            requestId = requestId,
            cachedRequestId = "cached-request",
            settingsToAssignOnGridView = settingsToAssignOnGridView,
            postSlottingCandidateSetId = "candidate-set",
        )
    }

    private fun gridData(
        count: Int,
        pageNumber: Long = 1L,
        settingsToAssignOnGridView: Set<String> = setOf(),
        promotedProductIndices: List<Int> = listOf(),
    ): CategoryPageProductGridData {
        return CategoryPageProductGridData(
            recoveryKeys = (0 until count).map { recoveryKey(it) },
            searchInput = GridFixtures.searchInput(
                filterKeys = listOf("maker_minimum:100"),
                pageNumber = pageNumber,
            ),
            requestId = GridFixtures.SEARCH_REQUEST_ID,
            pageSize = GridFixtures.PAGE_SIZE,
            isInfiniteScrollEligible = false,
            isCatNavRedesignEligible = false,
            settingsToAssignOnGridView = settingsToAssignOnGridView,
            promotedProductIndices = promotedProductIndices,
            imageCarouselHintSeenCount = HINT_SEEN_COUNT,
        )
    }

    private fun leanProductTile(index: Int, imageCount: Int = 1): LeanProductTile {
        return LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = productToken(index),
                brandToken = BRAND_TOKEN,
                impressionId = "impression_$index",
            ),
            images = List(imageCount) { imageIndex -> Image(url = "https://example.com/$index/$imageIndex") },
        )
    }

    private fun batch(data: CategoryPageProductGridData, imageCounts: List<Int> = listOf()): TileBatch {
        return GridFixtures.tileBatch(
            leanProductTilesByImpressionId = data.recoveryKeys.indices.associate { index ->
                "impression_$index" to leanProductTile(index = index, imageCount = imageCounts.getOrElse(index) { 1 })
            },
            leanProductTileBrands = mapOf(BRAND_TOKEN to LeanProductTile.Brand(token = BRAND_TOKEN)),
        )
    }

    private fun carouselOnTile(firstCarouselTileIndex: Int): ProductTileImageCarouselExperimentData {
        return ProductTileImageCarouselExperimentData(
            isImageCarouselEnabled = true,
            firstCarouselTileIndex = firstCarouselTileIndex,
            showHintOnFirstTile = false,
        )
    }
}
