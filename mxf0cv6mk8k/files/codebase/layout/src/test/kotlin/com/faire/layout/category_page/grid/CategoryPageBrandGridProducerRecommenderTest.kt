package com.faire.layout.category_page.grid

import com.faire.category.CategoryTree
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.BrandForEnrichment
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.CoreLayoutSetting.APP_SMALL_BRAND_TILES_MIGRATION_261022
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_page_composers.CategoryPageTileLoggingEvents
import com.faire.layout_compiler.TileBatch
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.search.BrandsCatNavClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_LINK = "/brand/test"
private const val SEARCH_IMPRESSION_ID = "search-impression-id"
private val PRODUCT_IMAGE = Image(url = "https://example.com/product.jpg")

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageBrandGridProducerRecommenderTest {
    private val settings = mockk<Settings>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val urlFactory = mockk<UrlFactory>()
    private val sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val navigationTree = mockk<CategoryTree>()

    private val recommender = CategoryPageBrandGridProducerRecommender(
        settings = settings,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        sduiNavigationLinkResolver = sduiNavigationLinkResolver,
        impressionPathResolver = GridFixtures.impressionPathResolver(),
    )

    @BeforeEach
    fun setUp() {
        every { navigationTree.findCategoryByPathIdentifier(GridFixtures.BRAND_CATEGORY) } returns
            Category(pathIdentifier = GridFixtures.BRAND_CATEGORY, isProductBased = false)
        every { urlFactoryBuilderProvider.get() } returns mockk {
            every { build(viewOnTheWeb = true) } returns urlFactory
        }
        every { urlFactory.brandPage(any<String>(), any(), any()) } returns "https://faire.com/brand/test".toHttpUrl()
        every { sduiNavigationLinkResolver.resolveLink(any()) } returns BRAND_LINK
        every { settings.get(GridFixtures.RETAILER_SESSION_DATA, APP_SMALL_BRAND_TILES_MIGRATION_261022) } returns false
    }

    @Test
    fun `produces returns null without a search input or brand results`() {
        val context = context()
        val searchInput = GridFixtures.searchInput(categoryPathIdentifier = GridFixtures.BRAND_CATEGORY, isBrandBased = true)

        assertThat(recommender.produces(context, null, brandsResponse(count = 1))).isNull()
        assertThat(recommender.produces(context, searchInput, null)).isNull()
        assertThat(recommender.produces(context, searchInput, brandsResponse(count = 0))).isNull()
    }

    @Test
    fun `produces gathers brands with their search impression ids, search product images and page inputs`() {
        val searchInput = GridFixtures.searchInput(
            categoryPathIdentifier = GridFixtures.BRAND_CATEGORY,
            pageNumber = 2L,
            isBrandBased = true,
        )

        val data = recommender.produces(context(), searchInput, brandsResponse(count = 2))
            as CategoryPageBrandGridData

        assertThat(data).isEqualTo(
            CategoryPageBrandGridData(
                recommenderClassName = CategoryPageBrandGridProducerRecommender::class.simpleName,
                recoveryKeys = listOf(
                    BrandForEnrichment(token = brandToken(0), impressionId = SEARCH_IMPRESSION_ID),
                    BrandForEnrichment(token = brandToken(1)),
                ),
                productImagesByBrandToken = mapOf(brandToken(0) to listOf(PRODUCT_IMAGE)),
                searchInput = searchInput,
                requestId = GridFixtures.SEARCH_REQUEST_ID,
            ),
        )
    }

    @Test
    fun `produces generates a request id when search returns none`() {
        val searchInput = GridFixtures.searchInput(categoryPathIdentifier = GridFixtures.BRAND_CATEGORY, isBrandBased = true)

        val data = recommender.produces(
            context(),
            searchInput,
            brandsResponse(count = 1).copy(requestId = null),
        ) as CategoryPageBrandGridData

        assertThat(data.requestId).isNotBlank().isNotEqualTo(GridFixtures.SEARCH_REQUEST_ID)
    }

    @Test
    fun `convert builds the same web tile wrapper the legacy composer builds`() {
        val data = gridData(count = 1)

        val component = recommender.convert(context(), data, batch(data)).single()

        val expected = Component(
            id = component.id,
            isRequiredForInteractivity = true,
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = OnClickEventNames.CATEGORY_BRAND_RESULTS_BRANDS,
                requestId = GridFixtures.SEARCH_REQUEST_ID,
                impressionPath = GridFixtures.BRAND_IMPRESSION_PATH,
                componentContainerDefinition = ComponentContainerDefinition(
                    brandContainerDefinition = BrandContainerDefinition(
                        brandSurfaceContainer = BrandSurfaceContainer.CATEGORY_BRAND_RESULTS_BRANDS,
                        brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    loggingData = TileLoggingData(instanceIdentifier = brandToken(0).id, tilePosition = 1),
                    brandTile = Tile.SduiBrandTile(
                        brand = enrichedBrandTile(0),
                        variant = Tile.SduiBrandTileVariant.LARGE_BRAND_TILE,
                    ),
                    onClick = listOf(legacyBrandClick(0)),
                ),
            ),
            onView = listOf(
                Action(
                    logEvent = LoggingAction(
                        eventName = CategoryPageTileLoggingEvents.BRANDS_BATCH_VIEW,
                        parameters = listOf(GridFixtures.SEARCH_REQUEST_ID, brandToken(0).id),
                    ),
                ),
                Action(assignSetting = AssignSettingAction(settingName = CATNAV_REDESIGN_XP_261120.name)),
                Action(assignSetting = AssignSettingAction(settingName = MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)),
            ),
        )
        assertThat(component).isEqualTo(expected)
    }

    @Test
    fun `web assigns catnav redesign on the first brand tile only`() {
        val data = gridData(count = 2)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components[0].assignedSettingNames()).contains(CATNAV_REDESIGN_XP_261120.name)
        assertThat(components[1].assignedSettingNames()).isEmpty()
    }

    @Test
    fun `convert skips brands without an enriched tile and keeps positions contiguous`() {
        val data = gridData(count = 3)

        val components = recommender.convert(context(), data, batch(data, missingIndices = setOf(1)))

        assertThat(components.map { it.tile().loggingData!!.instanceIdentifier })
            .containsExactly(brandToken(0).id, brandToken(2).id)
        assertThat(components.map { it.tile().loggingData!!.tilePosition }).containsExactly(1, 2)
    }

    @Test
    fun `app uses large brand tiles and navigates with the search attribution`() {
        val data = gridData(count = 2)

        val components = recommender.convert(context(isMobileApp = true), data, batch(data))

        assertThat(components.map { it.tile().brandTile!!.variant }).containsOnly(Tile.SduiBrandTileVariant.LARGE_BRAND_TILE)
        assertThat(components[0].tile().onClick).containsExactly(
            legacyBrandClick(0),
            Action(navigate = NavigateAction(link = BRAND_LINK)),
        )
        assertThat(components[0].assignedSettingNames()).containsExactly(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103.name)
    }

    @Test
    fun `app with small brand tiles enabled uses default brand tiles`() {
        every { settings.get(GridFixtures.RETAILER_SESSION_DATA, APP_SMALL_BRAND_TILES_MIGRATION_261022) } returns true
        val data = gridData(count = 2)

        val components = recommender.convert(context(isMobileApp = true), data, batch(data))

        assertThat(components.map { it.tile().brandTile!!.variant })
            .containsOnly(Tile.SduiBrandTileVariant.DEFAULT_BRAND_TILE)
    }

    @Test
    fun `web ignores the small brand tiles setting`() {
        every { settings.get(GridFixtures.RETAILER_SESSION_DATA, APP_SMALL_BRAND_TILES_MIGRATION_261022) } returns true
        val data = gridData(count = 1)

        val component = recommender.convert(context(), data, batch(data)).single()

        assertThat(component.tile().brandTile!!.variant).isEqualTo(Tile.SduiBrandTileVariant.LARGE_BRAND_TILE)
    }

    @Test
    fun `only the first five brand tiles are required for interactivity`() {
        val data = gridData(count = 6)

        val components = recommender.convert(context(), data, batch(data))

        assertThat(components.map { it.isRequiredForInteractivity }).containsExactly(true, true, true, true, true, false)
    }

    @Test
    fun `convert returns no components when no brand tiles were recovered`() {
        val data = gridData(count = 2)

        assertThat(recommender.convert(context(), data, TileBatch.EMPTY)).isEmpty()
    }

    private fun context(isMobileApp: Boolean = false): CategoryPageGridTestContext {
        return CategoryPageGridTestContext(
            isMobileApp = isMobileApp,
            navigationPath = GridFixtures.BRAND_CATEGORY,
            navigationTree = navigationTree,
            isBrandGrid = true,
        )
    }

    private fun brandToken(index: Int): Token<BRAND> = "b_$index".toToken()

    private fun enrichedBrandTile(index: Int): BrandTile {
        return BrandTile(
            token = brandToken(index).id,
            name = "Brand $index",
            productImages = listOf(PRODUCT_IMAGE),
        )
    }

    private fun legacyBrandClick(index: Int): Action {
        return Action(
            logEvent = LoggingAction(
                eventName = CategoryPageTileLoggingEvents.LEGACY_BRAND_TILE_CLICK,
                parameters = listOf(
                    "${OnClickEventNames.CATEGORY_PAGE_FILTERABLE_BRAND_GRID_LIST}|${GridFixtures.BRAND_CATEGORY}",
                    GridFixtures.SEARCH_REQUEST_ID,
                    brandToken(index).id,
                ),
            ),
        )
    }

    private fun brandsResponse(count: Int): BrandsCatNavClient.BrandsCatNavResponse {
        val brandTokens = (0 until count).map { brandToken(it) }
        return BrandsCatNavClient.BrandsCatNavResponse(
            brandTokens = brandTokens,
            brandTokenAndImpressionIds = brandTokens.take(1).map {
                BrandsCatNavClient.BrandTokenAndImpressionId(brandToken = it, impressionId = SEARCH_IMPRESSION_ID)
            },
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = GridFixtures.PAGE_SIZE,
                pageCount = 1L,
                totalResults = count.toLong(),
            ),
            requestId = GridFixtures.SEARCH_REQUEST_ID,
            brandProductImages = brandTokens.take(1).associateWith { listOf(PRODUCT_IMAGE) },
        )
    }

    private fun gridData(count: Int): CategoryPageBrandGridData {
        val brandTokens = (0 until count).map { brandToken(it) }
        return CategoryPageBrandGridData(
            recoveryKeys = brandTokens.map { BrandForEnrichment(token = it) },
            productImagesByBrandToken = mapOf(brandToken(0) to listOf(PRODUCT_IMAGE)),
            searchInput = GridFixtures.searchInput(categoryPathIdentifier = GridFixtures.BRAND_CATEGORY, isBrandBased = true),
            requestId = GridFixtures.SEARCH_REQUEST_ID,
        )
    }

    private fun batch(data: CategoryPageBrandGridData, missingIndices: Set<Int> = setOf()): TileBatch {
        return GridFixtures.tileBatch(
            brandTilesByToken = data.recoveryKeys.withIndex()
                .filter { (index, _) -> index !in missingIndices }
                .associate { (index, brand) -> brand.token to enrichedBrandTile(index) },
        )
    }
}
