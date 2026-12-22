package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.category.CategoryTileImages
import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_HOME_DECOR
import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.browse_landing_page.BrowseTabCategoryBatchRanker
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtilsTestFactory
import com.faire.layout.browse_landing_page.BrowseTabTopGridImages
import com.faire.layout.server_driven_ui_page_composers.BrowseTabComponentOrdererUtil
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.localization.StringTranslator
import com.faire.navigation.ApparelRetailersOnCoreTreeAssignmentRecorder
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.TileLoggingData
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SOURCE_NAME = "BrowseTabC1C2ComponentsProducerRecommender"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabC1C2TreatmentGridTest {
    private val categoryRecommendationHelper = mockk<CategoryRecommendationHelper>()
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>()
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val browseTabComponentOrdererUtil = mockk<BrowseTabComponentOrdererUtil>()
    private val settings = mockk<Settings>()
    private val discoverySpeedBundleH127XpResolver = mockk<DiscoverySpeedBundleH127XpResolver>(relaxed = true)
    private val apparelRetailersOnCoreTreeAssignmentRecorder =
        mockk<ApparelRetailersOnCoreTreeAssignmentRecorder>(relaxed = true)

    private val navigationTree = mockk<CategoryTree>()
    private val retailer = LayoutRetailer(token = "ret_test", name = "Test Retailer", countryCode = "USA")

    private lateinit var recommender: BrowseTabC1C2ComponentsProducerRecommender

    @BeforeEach
    fun setUp() {
        every { categoryCtaLinkUtil.getCtaLinkUrl(categories = any(), filterKeys = any()) } returns null
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>() }
        every { settings.get(any<RetailerSessionData>(), MOBILE_BROWSE_TAB_REMOVAL_261008) } returns true
        recommender = BrowseTabC1C2ComponentsProducerRecommender(
            categoryRecommendationHelper = categoryRecommendationHelper,
            visualNavCategoryTileResolver = visualNavCategoryTileResolver,
            categoryCtaLinkUtil = categoryCtaLinkUtil,
            browseTabTileGridUtils = BrowseTabTileGridUtilsTestFactory.create(
                visualNavCategoryTileResolver = visualNavCategoryTileResolver,
            ),
            stringTranslator = stringTranslator,
            browseTabComponentOrdererUtil = browseTabComponentOrdererUtil,
            browseTabCategoryBatchRanker = mockk<BrowseTabCategoryBatchRanker>(),
            browseTabRemovalTreatmentResolver = BrowseTabRemovalTreatmentResolver(settings),
            discoverySpeedBundleH127XpResolver = discoverySpeedBundleH127XpResolver,
            apparelRetailersOnCoreTreeAssignmentRecorder = apparelRetailersOnCoreTreeAssignmentRecorder,
        )
    }

    @Test
    fun `convert falls back to the default category image for treatment tiles without a square image`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = c2,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns null

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", listOf(tile("home_decor|rugs")))),
            TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.squareImageTile?.image).isEqualTo(CategoryTileImages.DEFAULT_IMAGE)
    }

    @Test
    fun `convert renders a 3 column grid of category tiles per C1 in the Browse tab removal treatment`() {
        val c1 = category(C1_HOME_DECOR)
        val c2Rugs = category("home_decor|rugs")
        val c2Lighting = category("home_decor|lighting")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2Rugs
        every { navigationTree.findCategoryByPathIdentifier("home_decor|missing") } returns null
        every { navigationTree.findCategoryByPathIdentifier("home_decor|lighting") } returns c2Lighting
        stubTileResolution(c1 = c1, c2 = c2Rugs, name = "Rugs", path = "home_decor|rugs")
        stubTileResolution(c1 = c1, c2 = c2Lighting, name = "Lighting", path = "home_decor|lighting")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs"), tile("home_decor|missing"), tile("home_decor|lighting")),
                ),
            ),
            TileBatch.EMPTY,
        )

        val component = result.single()
        assertThat(component.loggingData?.componentInstanceIdentifier).isEqualTo(C1_HOME_DECOR)
        assertThat(component.carouselComponent).isNull()
        val grid = component.gridComponent!!
        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(3)
        assertThat(grid.gridTitle?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Home Decor")
        assertThat(grid.gridCtaButton).isNull()
        assertThat(component.style!!.topSpacing).isEqualTo(Spacing.XS)
        assertThat(component.style!!.bottomSpacing).isEqualTo(Spacing.XL)
        assertThat(grid.tiles.map { it.squareImageTile?.label }).containsExactly("Rugs", "Lighting")
        assertThat(grid.tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1)
        assertThat(grid.tiles.map { it.loggingData?.instanceIdentifier })
            .containsExactly("home_decor|rugs", "home_decor|lighting")
        assertThat(grid.tiles[0].onClick.map { it.navigate })
            .containsExactly(NavigateAction(link = "/category/home_decor/rugs"))
    }

    @Test
    fun `convert renders SquareImageTiles in the treatment`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", listOf(tile("home_decor|rugs")))),
            TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.imageTile).isNull()
        assertThat(tile.squareImageTile?.label).isEqualTo("Rugs")
        assertThat(tile.squareImageTile?.aspectRatio).isEqualTo(SquareImageTile.AspectRatio.SQUARE)
        assertThat(tile.squareImageTile?.image?.url).isEqualTo("https://cdn.faire.com/home_decor|rugs-front.jpg")
        assertThat(tile.squareImageTile!!.textLabel!!.slateTextSegments.single().type)
            .isEqualTo(TextStyleType.LABEL)
    }

    @Test
    fun `convert puts a Shop all tile linking to the C1 first in the treatment grid`() {
        val c1 = category(C1_HOME_DECOR)
        val c2Rugs = category("home_decor|rugs")
        val c2Lighting = category("home_decor|lighting")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2Rugs
        every { navigationTree.findCategoryByPathIdentifier("home_decor|lighting") } returns c2Lighting
        stubTileResolution(c1 = c1, c2 = c2Rugs, name = "Rugs", path = "home_decor|rugs")
        stubTileResolution(c1 = c1, c2 = c2Lighting, name = "Lighting", path = "home_decor|lighting")
        stubShopAll(c1, imageUrl = "https://cdn.faire.com/home_decor-square.jpg")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs"), tile("home_decor|lighting")),
                ),
            ),
            TileBatch.EMPTY,
        )

        val grid = result.single().gridComponent!!
        assertThat(grid.gridCtaButton).isNull()
        assertThat(grid.tiles.map { it.squareImageTile?.label })
            .containsExactly("categories.shop_all", "Rugs", "Lighting")
        assertThat(grid.tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2)
        with(grid.tiles.first()) {
            assertThat(onClick.map { it.navigate }).containsExactly(NavigateAction(link = "/category/home_decor"))
            assertThat(squareImageTile?.image?.url).isEqualTo("https://cdn.faire.com/home_decor-square.jpg")
        }
    }

    @Test
    fun `convert falls back to the placeholder image for Shop all when the C1 has no square image`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")
        stubShopAll(c1, imageUrl = null)

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", listOf(tile("home_decor|rugs")))),
            TileBatch.EMPTY,
        )

        val shopAll = result.single().gridComponent!!.tiles.first()
        assertThat(shopAll.squareImageTile?.image?.url).isEqualTo(BrowseTabTopGridImages.placeholderImage)
    }

    @Test
    fun `convert caps the treatment grid at 6 tiles with Shop all taking one slot`() {
        val c1 = category(C1_HOME_DECOR)
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        val ranked = (1..8).map { "home_decor|c2_$it" }
        for ((index, path) in ranked.withIndex()) {
            val c2 = category(path)
            every { navigationTree.findCategoryByPathIdentifier(path) } returns c2
            stubTileResolution(c1 = c1, c2 = c2, name = "Tile ${index + 1}", path = path)
        }
        stubShopAll(c1, imageUrl = "https://cdn.faire.com/home_decor-square.jpg")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", ranked.map { tile(it) })),
            TileBatch.EMPTY,
        )

        val tiles = result.single().gridComponent!!.tiles
        assertThat(tiles.map { it.squareImageTile?.label })
            .containsExactly("categories.shop_all", "Tile 1", "Tile 2", "Tile 3", "Tile 4", "Tile 5")
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2, 3, 4, 5)
    }

    @Test
    fun `convert keeps fallback subcategories contiguous after Shop all when earlier ones fail to resolve`() {
        val c1 = category(C1_HOME_DECOR)
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        val ranked = (1..8).map { "home_decor|c2_$it" }
        for ((index, path) in ranked.withIndex()) {
            val pos = index + 1
            if (pos == 2) {
                every { navigationTree.findCategoryByPathIdentifier(path) } returns null
            } else {
                val c2 = category(path)
                every { navigationTree.findCategoryByPathIdentifier(path) } returns c2
                stubTileResolution(c1 = c1, c2 = c2, name = "Tile $pos", path = path)
            }
        }
        stubShopAll(c1, imageUrl = "https://cdn.faire.com/home_decor-square.jpg")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", ranked.map { tile(it) })),
            TileBatch.EMPTY,
        )

        val tiles = result.single().gridComponent!!.tiles
        assertThat(tiles.map { it.squareImageTile?.label })
            .containsExactly("categories.shop_all", "Tile 1", "Tile 3", "Tile 4", "Tile 5", "Tile 6")
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2, 3, 4, 5)
    }

    @Test
    fun `convert omits Shop all and renders all 6 subcategories when the C1 has no link`() {
        val c1 = category(C1_HOME_DECOR)
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        val ranked = (1..8).map { "home_decor|c2_$it" }
        for ((index, path) in ranked.withIndex()) {
            val c2 = category(path)
            every { navigationTree.findCategoryByPathIdentifier(path) } returns c2
            stubTileResolution(c1 = c1, c2 = c2, name = "Tile ${index + 1}", path = path)
        }

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", ranked.map { tile(it) })),
            TileBatch.EMPTY,
        )

        val tiles = result.single().gridComponent!!.tiles
        assertThat(tiles.map { it.squareImageTile?.label })
            .containsExactly("Tile 1", "Tile 2", "Tile 3", "Tile 4", "Tile 5", "Tile 6")
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2, 3, 4, 5)
    }

    @Test
    fun `convert skips the treatment grid when only Shop all would render`() {
        val c1 = category(C1_HOME_DECOR)
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|missing") } returns null
        stubShopAll(c1, imageUrl = "https://cdn.faire.com/home_decor-square.jpg")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", listOf(tile("home_decor|missing")))),
            TileBatch.EMPTY,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `convert logs the Shop all tile with the C1 instance identifier the header CTA used`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")
        stubShopAll(c1, imageUrl = "https://cdn.faire.com/home_decor-square.jpg")

        val result = recommender.convert(
            mobileAppContext(),
            updatedFor(C1GroupData(C1_HOME_DECOR, "Home Decor", listOf(tile("home_decor|rugs")))),
            TileBatch.EMPTY,
        )

        val shopAll = result.single().gridComponent!!.tiles.first()
        assertThat(shopAll.loggingData).isEqualTo(
            TileLoggingData(instanceIdentifier = C1_HOME_DECOR, tilePosition = 0),
        )
    }

    private fun stubShopAll(c1: Category, imageUrl: String?) {
        every {
            categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(c1), filterKeys = null)
        } returns "https://faire.com/category/home_decor".toHttpUrl()
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = c1,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns imageUrl?.let { Image(url = it) }
    }

    private fun mobileAppContext(): LayoutCompilerContext {
        val context = compilerContext()
        every { context.requestInformation.isMobileApp } returns true
        every { context.sessionData } returns mockk<RetailerSessionData>(relaxed = true)
        return context
    }

    private fun compilerContext(retailerOverride: LayoutRetailer? = retailer): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.navigationTree } returns navigationTree
        every { context.retailer } returns retailerOverride
        every { context.requestId } returns "req_test"
        every { context.layoutCompiler } returns null
        return context
    }

    private fun updatedFor(vararg categoryGroups: C1GroupData): BrowseTabC1C2ComponentUpdatedData = BrowseTabC1C2ComponentUpdatedData(
        identifier = null,
        recommenderClassName = SOURCE_NAME,
        onClickEventName = null,
        type = ComponentType.CATEGORY_TILE_GRID,
        categoryGroups = categoryGroups.toList(),
    )

    private fun stubTileResolution(c1: Category, c2: Category, name: String, path: String) {
        every { visualNavCategoryTileResolver.getName(c2, c1, navigationTree) } returns name
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = c2,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/$path-front.jpg")
        every { navigationTree.findPathCategoriesByPathIdentifier(path) } returns listOf(c1, c2)
        every {
            categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(c1, c2), filterKeys = null)
        } returns "https://faire.com/category/${path.replace("|", "/")}".toHttpUrl()
    }

    private fun category(pathIdentifier: String, subCategories: List<Category> = listOf()): Category = Category(
        pathIdentifier = pathIdentifier,
        name = pathIdentifier.substringAfterLast("|").replace("_", " ").replaceFirstChar { it.titlecase() },
        subCategories = subCategories,
    )

    private fun tile(
        pathIdentifier: String,
        titleOverride: String? = null,
    ): BrowseTabTileSpec = BrowseTabTileSpec(
        pathIdentifier = pathIdentifier,
        titleOverride = titleOverride,
    )
}
