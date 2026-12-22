package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers.APPAREL_PREORDER
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT_UNDER_25
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_BABY
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_FOOTWEAR
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_KIDS
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_MEN
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_WOMEN
import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_APPAREL
import com.faire.category.CategoryUrlIds.C1_FOOTWEAR
import com.faire.category.CategoryUrlIds.C1_GIFTS
import com.faire.category.CategoryUrlIds.C1_HOME_DECOR
import com.faire.category.CategoryUrlIds.C1_KIDS_BABY
import com.faire.category.CategoryUrlIds.C1_MEN
import com.faire.category.CategoryUrlIds.C1_WOMEN
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.browse_landing_page.BrowseTabCategoryBatchRanker
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtilsTestFactory
import com.faire.layout.server_driven_ui_page_composers.BrowseTabComponentOrdererUtil
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.localization.StringTranslator
import com.faire.navigation.ApparelRetailersOnCoreTreeAssignmentRecorder
import com.faire.navigation.cards.NavigationSurfaceC1s
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Category
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MAX_FETCHED_C2S_PER_C1_EXPECTED = 8
private const val MAX_RENDERED_TILES_PER_C1_EXPECTED = 6
private const val NUM_COLUMNS_EXPECTED = 2
private const val SOURCE_NAME = "BrowseTabC1C2ComponentsProducerRecommender"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabC1C2ComponentsProducerRecommenderTest {
    private val categoryRecommendationHelper = mockk<CategoryRecommendationHelper>()
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>()
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>()
    // Echoes the key back as the translated string so tests can assert the key used per tile.
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val browseTabComponentOrdererUtil = mockk<BrowseTabComponentOrdererUtil>()
    private val settings = mockk<Settings>()
    private val discoverySpeedBundleH127XpResolver = mockk<DiscoverySpeedBundleH127XpResolver>()
    private val apparelRetailersOnCoreTreeAssignmentRecorder =
        mockk<ApparelRetailersOnCoreTreeAssignmentRecorder>(relaxed = true)

    private val navigationTree = mockk<CategoryTree>()
    private val retailer = LayoutRetailer(token = "ret_test", name = "Test Retailer", countryCode = "USA")

    private lateinit var recommender: BrowseTabC1C2ComponentsProducerRecommender

    @BeforeEach
    fun setUp() {
        // By default no C1 url id is visible. Individual tests stub the ones they care about.
        for (urlId in NavigationSurfaceC1s.URL_IDS + C1_GIFTS) {
            every { navigationTree.findCategoryByNavigationPath(urlId) } returns null
        }

        // Default: no C1 url is resolvable, so no arrow CTA is rendered. Tests that exercise the
        // CTA path override this with a specific [c1] stub.
        every { categoryCtaLinkUtil.getCtaLinkUrl(categories = any(), filterKeys = any()) } returns null

        // Echo the localized title key back so tests can assert which key each injected tile uses.
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>() }

        // Pass the candidate C1s through unranked by default; tests covering ranking stub this explicitly.
        every {
            browseTabComponentOrdererUtil.rankC1Categories(
                candidateCategories = any(),
                recommenderRetailer = any(),
                navigationTree = any(),
                categoryRecommendationHelper = any(),
                sourceName = any(),
            )
        } answers { firstArg() }

        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns false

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
    fun `produces records the apparel core tree assignment for the retailer`() {
        recommender.produces(compilerContext())

        verify(exactly = 1) {
            apparelRetailersOnCoreTreeAssignmentRecorder.recordAssignment("ret_test".toToken<RETAILER>())
        }
    }

    @Test
    fun `produces returns null when retailer is null`() {
        val context = compilerContext(retailerOverride = null)

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces returns null when no C1 url ids are visible in the navigation tree`() {
        val context = compilerContext()

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces skips C1s that are INACTIVE, missing pathIdentifier, missing name, or absent from navigationTree`() {
        val context = compilerContext()
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        val kidsBabyNav = navNode(path = C1_KIDS_BABY, name = "Kids & Baby")
        val inactiveNav = navNode(path = "inactive", name = "Inactive").copy(
            categoryNavigationStatus = Category.CategoryNavigationStatus.INACTIVE,
        )
        val homeDecorCategory = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(category("home_decor|rugs")),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByNavigationPath(C1_KIDS_BABY) } returns kidsBabyNav
        every { navigationTree.findCategoryByNavigationPath("inactive") } returns inactiveNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorCategory
        // kids_baby is resolvable as a nav node but has no category (findCategoryByPathIdentifier
        // returns null) => skipped.
        every { navigationTree.findCategoryByPathIdentifier(C1_KIDS_BABY) } returns null
        stubRanker(homeDecorCategory, returns = homeDecorCategory.subCategories)

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(result.categoryGroups.map { it.c1PathIdentifier }).containsExactly(C1_HOME_DECOR)
        assertThat(result.categoryGroups.single().c1DisplayName).isEqualTo("Home Decor")
        assertThat(result.categoryGroups.single().tiles.map { it.pathIdentifier }).containsExactly("home_decor|rugs")
    }

    @Test
    fun `produces skips C1s whose ranker returns no C2s`() {
        val context = compilerContext()
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        val homeDecorCategory = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(category("home_decor|rugs")),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorCategory
        stubRanker(homeDecorCategory, returns = listOf())

        assertThat(recommender.produces(context)).isNull()
    }

    @Test
    fun `produces preserves URL_IDS order across visible C1s`() {
        val context = compilerContext()
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        val homeDecorCategory = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(category("home_decor|rugs")),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorCategory
        stubRanker(homeDecorCategory, returns = homeDecorCategory.subCategories)
        // Kids & Baby is injectable, so its Showroom + Preorder categories must resolve too.
        stubInjectableC1(C1_KIDS_BABY)

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        // Expected order matches NavigationSurfaceC1s.URL_IDS, not the stubbing order in this test.
        val expectedOrder = NavigationSurfaceC1s.URL_IDS.filter { it == C1_HOME_DECOR || it == C1_KIDS_BABY }
        assertThat(result.categoryGroups.map { it.c1PathIdentifier }).containsExactlyElementsOf(expectedOrder)
    }

    @Test
    fun `produces ranks injected SHOWROOM and APPAREL_PREORDER alongside ranked C2s for injectable C1s`() {
        val context = compilerContext()
        for (urlId in NavigationSurfaceC1s.URL_IDS_WITH_SHOWROOM_AND_PREORDER_INJECTION) {
            stubInjectableC1(urlId)
        }

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(result.categoryGroups)
            .hasSize(NavigationSurfaceC1s.URL_IDS_WITH_SHOWROOM_AND_PREORDER_INJECTION.size)
        for (group in result.categoryGroups) {
            val injectedPaths =
                BrowseTabInjectedTiles.showroomTilesFor(group.c1PathIdentifier).map { it.pathIdentifier } +
                    APPAREL_PREORDER
            // The ranker echoes its input back: C2 subcategory first, then the injected categories.
            assertThat(group.tiles.map { it.pathIdentifier })
                .containsExactly("${group.c1PathIdentifier}|sub", *injectedPaths.toTypedArray())
        }
    }

    @Test
    fun `produces injects SHOWROOM and APPAREL_PREORDER when c1 pathIdentifier differs from urlId`() {
        // Regression: production C1 nodes have lowercase pathIdentifiers ("women", "men") but
        // titlecased urlIds ("Women", "Men"). URL_IDS_WITH_SHOWROOM_AND_PREORDER_INJECTION is
        // keyed on urlId, so the injection check must compare against urlId, not pathIdentifier.
        val context = compilerContext()
        val womenInjected = stubInjectableC1(C1_WOMEN, c1Path = "women", c1Name = "Women", subPaths = listOf("women|apparel_2"))
        val menInjected = stubInjectableC1(C1_MEN, c1Path = "men", c1Name = "Men", subPaths = listOf("men|apparel_2"))

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        val women = result.categoryGroups.single { it.c1PathIdentifier == "women" }
        val men = result.categoryGroups.single { it.c1PathIdentifier == "men" }
        assertThat(women.tiles.map { it.pathIdentifier })
            .containsExactly("women|apparel_2", *womenInjected.toTypedArray())
        assertThat(men.tiles.map { it.pathIdentifier })
            .containsExactly("men|apparel_2", *menInjected.toTypedArray())
    }

    @Test
    fun `produces does not inject SHOWROOM or APPAREL_PREORDER for non-injectable C1s`() {
        val context = compilerContext()
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        val homeDecorCategory = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(category("home_decor|rugs")),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorCategory
        stubRanker(homeDecorCategory, returns = homeDecorCategory.subCategories)

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(result.categoryGroups.single().tiles.map { it.pathIdentifier })
            .containsExactly("home_decor|rugs")
            .doesNotContain(SHOWROOM, APPAREL_PREORDER)
    }

    @Test
    fun `produces emits a group with only the injected tiles when the C1's own C2s rank below the cutoff`() {
        val context = compilerContext()
        val apparelNav = navNode(path = C1_APPAREL, name = "Apparel")
        val apparelCategory = category(
            pathIdentifier = C1_APPAREL,
            subCategories = listOf(category("apparel|tops")),
        )
        val showroom = category(SHOWROOM)
        val preorder = category(APPAREL_PREORDER)
        every { navigationTree.findCategoryByNavigationPath(C1_APPAREL) } returns apparelNav
        every { navigationTree.findCategoryByPathIdentifier(C1_APPAREL) } returns apparelCategory
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM) } returns showroom
        every { navigationTree.findCategoryByPathIdentifier(APPAREL_PREORDER) } returns preorder
        // The ranker drops the C1's own C2 and keeps only the injected categories.
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = apparelCategory.subCategories + listOf(showroom, preorder),
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } returns listOf(showroom, preorder)

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(result.categoryGroups.single().tiles.map { it.pathIdentifier })
            .containsExactly(SHOWROOM, APPAREL_PREORDER)
    }

    @Test
    fun `produces injects sublevel showroom tiles with localized titles, and both Kids and Baby for Kids & Baby`() {
        val context = compilerContext()
        for (urlId in NavigationSurfaceC1s.URL_IDS_WITH_SHOWROOM_AND_PREORDER_INJECTION) {
            stubInjectableC1(urlId)
        }

        val groups = (recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData)
            .categoryGroups.associateBy { it.c1PathIdentifier }
        fun tile(c1UrlId: String, path: String): BrowseTabTileSpec = groups.getValue(c1UrlId).tiles.single { it.pathIdentifier == path }

        // Women / Men / Footwear inject their single sublevel Showroom subcategory with a localized title.
        assertThat(tile(C1_WOMEN, SHOWROOM_WOMEN).titleOverride).isEqualTo("browse_landing_page.c1c2.showroom_women")
        assertThat(tile(C1_MEN, SHOWROOM_MEN).titleOverride).isEqualTo("browse_landing_page.c1c2.showroom_men")
        assertThat(tile(C1_FOOTWEAR, SHOWROOM_FOOTWEAR).titleOverride)
            .isEqualTo("browse_landing_page.c1c2.showroom_footwear")

        // Kids & Baby injects both the Kids and Baby Showroom subcategories.
        assertThat(tile(C1_KIDS_BABY, SHOWROOM_KIDS).titleOverride).isEqualTo("browse_landing_page.c1c2.showroom_kids")
        assertThat(tile(C1_KIDS_BABY, SHOWROOM_BABY).titleOverride).isEqualTo("browse_landing_page.c1c2.showroom_baby")

        // Apparel injects the top-level Showroom with no title override (resolves to "Showroom").
        assertThat(tile(C1_APPAREL, SHOWROOM).titleOverride).isNull()
    }

    @Test
    fun `produces filters merchandising nodes from C2 candidates while keeping injected SHOWROOM and APPAREL_PREORDER`() {
        val context = compilerContext()
        val apparelTops = category("apparel|tops")
        val showroom = category(SHOWROOM)
        val preorder = category(APPAREL_PREORDER)
        val apparelNav = navNode(path = C1_APPAREL, name = "Apparel")
        val apparelCategory = category(
            pathIdentifier = C1_APPAREL,
            subCategories = listOf(
                apparelTops,
                category("apparel|new_products"),
                category("new_brands|apparel"),
                category("apparel|new_arrivals"),
                category("apparel|bestsellers"),
                category("apparel|ecofriendly"),
            ),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_APPAREL) } returns apparelNav
        every { navigationTree.findCategoryByPathIdentifier(C1_APPAREL) } returns apparelCategory
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM) } returns showroom
        every { navigationTree.findCategoryByPathIdentifier(APPAREL_PREORDER) } returns preorder

        // The ranker receives all candidates (real C2s + merchandising nodes + injected Showroom and
        // Preorder Apparel). Exercise the production merchandising-node filter by invoking the
        // fallback the recommender passes in (the last positional argument).
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = listOf(apparelTops) + listOf(showroom, preorder),
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } answers { lastArg<() -> List<Category>>()() }

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        // New Products / New Brands / New Arrivals / Bestsellers / Eco-Friendly are dropped, while
        // Showroom and Preorder Apparel are still injected for this injectable C1.
        assertThat(result.categoryGroups.single().tiles.map { it.pathIdentifier })
            .containsExactly("apparel|tops", SHOWROOM, APPAREL_PREORDER)
    }

    @Test
    fun `produces passes ranker inputs and forwards C2 ranking order`() {
        val context = compilerContext()
        val c2Lighting = category("home_decor|lighting")
        val c2Rugs = category("home_decor|rugs")
        val homeDecorCategory = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(c2Lighting, c2Rugs),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns
            navNode(path = C1_HOME_DECOR, name = "Home Decor")
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorCategory
        // Match exact args the recommender is contracted to pass. Drift in sourceName, useV2,
        // maxCategories, categories, or categoryTree makes the stub miss and fails the test.
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = listOf(c2Lighting, c2Rugs),
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } returns listOf(c2Rugs, c2Lighting) // ranker reorders

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(result.categoryGroups.single().tiles.map { it.pathIdentifier })
            .containsExactly("home_decor|rugs", "home_decor|lighting")
    }

    @Test
    fun `produces surfaces GIFTS C1 alongside NavigationSurfaceC1s entries without showroom or preorder injection`() {
        val context = compilerContext()
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        // GIFTS is a merchandised C1: its navigation node's urlId is "Gifts" (C1_GIFTS) but its
        // pathIdentifier is "gifts" (EVERGREEN_GIFT). It exists only in the navigation tree.
        val giftsNav = navNode(path = EVERGREEN_GIFT, name = CategoryNames.EVERGREEN_GIFT, urlId = C1_GIFTS)
        val homeDecorCategory = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(category("home_decor|rugs")),
        )
        val giftsCategory = category(
            pathIdentifier = EVERGREEN_GIFT,
            subCategories = listOf(category(EVERGREEN_GIFT_UNDER_25)),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByNavigationPath(C1_GIFTS) } returns giftsNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorCategory
        every { navigationTree.findCategoryByPathIdentifier(EVERGREEN_GIFT) } returns giftsCategory
        stubRanker(homeDecorCategory, returns = homeDecorCategory.subCategories)
        stubRanker(giftsCategory, returns = giftsCategory.subCategories)

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        // GIFTS is appended after NavigationSurfaceC1s entries.
        assertThat(result.categoryGroups.map { it.c1PathIdentifier })
            .containsExactly(C1_HOME_DECOR, EVERGREEN_GIFT)
        assertThat(result.categoryGroups.last().tiles.map { it.pathIdentifier })
            .containsExactly(EVERGREEN_GIFT_UNDER_25)
            .doesNotContain(SHOWROOM, APPAREL_PREORDER)
    }

    @Test
    fun `convert builds grid with title and tiles in ranked order, skipping unresolved C2s`() {
        val c1 = category(C1_HOME_DECOR)
        val c2Rugs = category("home_decor|rugs")
        val c2Lighting = category("home_decor|lighting")
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2Rugs
        every { navigationTree.findCategoryByPathIdentifier("home_decor|missing") } returns null
        every { navigationTree.findCategoryByPathIdentifier("home_decor|lighting") } returns c2Lighting
        stubTileResolution(c1 = c1, c2 = c2Rugs, name = "Rugs", path = "home_decor|rugs")
        stubTileResolution(c1 = c1, c2 = c2Lighting, name = "Lighting", path = "home_decor|lighting")

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs"), tile("home_decor|missing"), tile("home_decor|lighting")),
                ),
            ),
            TileBatch.EMPTY,
        )

        val grid = result.single().gridComponent!!
        assertThat(grid.gridTitle?.slateTextSegments?.firstOrNull()?.content).isEqualTo("Home Decor")
        assertThat(grid.columnLayout?.fixed?.numColumns).isEqualTo(NUM_COLUMNS_EXPECTED)
        assertThat(grid.tiles).hasSize(2)
        assertThat(grid.tiles.map { it.visualNavTile?.title })
            .containsExactly("Rugs", "Lighting")
        assertThat(grid.tiles[0].onClick.map { it.navigate }).containsExactly(
            NavigateAction(link = "/category/home_decor/rugs"),
        )
    }

    @Test
    fun `convert emits one grid per category group`() {
        val c1HomeDecor = category(C1_HOME_DECOR)
        val c1KidsBaby = category(C1_KIDS_BABY)
        val c2Rugs = category("home_decor|rugs")
        val c2Toys = category("kids_baby|toys")
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1HomeDecor
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2Rugs
        every { navigationTree.findCategoryByPathIdentifier(C1_KIDS_BABY) } returns c1KidsBaby
        every { navigationTree.findCategoryByPathIdentifier("kids_baby|toys") } returns c2Toys
        stubTileResolution(c1 = c1HomeDecor, c2 = c2Rugs, name = "Rugs", path = "home_decor|rugs")
        stubTileResolution(c1 = c1KidsBaby, c2 = c2Toys, name = "Toys", path = "kids_baby|toys")

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs")),
                ),
                C1GroupData(
                    c1PathIdentifier = C1_KIDS_BABY,
                    c1DisplayName = "Kids & Baby",
                    tiles = listOf(tile("kids_baby|toys")),
                ),
            ),
            TileBatch.EMPTY,
        )

        assertThat(result).hasSize(2)
        assertThat(result.map { it.gridComponent!!.gridTitle?.slateTextSegments?.firstOrNull()?.content })
            .containsExactly("Home Decor", "Kids & Baby")
    }

    @Test
    fun `convert applies shared browse-tab grid, title, tile, and image styling`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")

        val component = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs")),
                ),
            ),
            TileBatch.EMPTY,
        ).single()
        val grid = component.gridComponent!!

        // 8pt between tiles, 16pt outer horizontal padding, 8pt above the title.
        assertThat(grid.style!!.rowSpacing).isEqualTo(Spacing.XS)
        assertThat(grid.style!!.columnSpacing).isEqualTo(Spacing.XS)
        assertThat(component.style!!.horizontalSpacing).isEqualTo(Spacing.R)
        assertThat(component.style!!.topSpacing).isEqualTo(Spacing.XS)

        // Title font is PAGE_HEADER + EMPHASIS per the Browse tab spec.
        val titleSegment = grid.gridTitle!!.slateTextSegments.single()
        assertThat(titleSegment.type).isEqualTo(TextStyleType.PAGE_HEADER)
        assertThat(titleSegment.decorators).containsExactly(TextDecorator.EMPHASIS)

        assertThat(grid.tiles.single().visualNavTile).isNotNull()
    }

    @Test
    fun `convert skips category groups where no tiles can be built`() {
        val c1 = category(C1_HOME_DECOR)
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|missing") } returns null

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|missing")),
                ),
            ),
            TileBatch.EMPTY,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `convert sets the front image url on each visual nav tile`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")

        val update = updatedFor(
            C1GroupData(
                c1PathIdentifier = C1_HOME_DECOR,
                c1DisplayName = "Home Decor",
                tiles = listOf(tile("home_decor|rugs")),
            ),
        )
        val result = recommender.convert(context, update, TileBatch.EMPTY)

        val visualNavTile = result.single().gridComponent!!.tiles[0].visualNavTile!!
        assertThat(visualNavTile.firstImageUrl).isEqualTo("https://cdn.faire.com/home_decor|rugs-front.jpg")
        assertThat(visualNavTile.secondImageUrl).isNull()
    }

    @Test
    fun `convert renders an arrow CTA on the grid that navigates to the C1's category page`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")
        every {
            categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(c1), filterKeys = null)
        } returns "https://faire.com/category/home_decor".toHttpUrl()

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs")),
                ),
            ),
            TileBatch.EMPTY,
        )

        val ctaButton = result.single().gridComponent!!.gridCtaButton!!
        assertThat(ctaButton.button?.variant).isEqualTo(ButtonUIElement.ButtonVariant.TERTIARY)
        assertThat(ctaButton.button?.label).isNull()
        assertThat(ctaButton.button?.icon?.type).isEqualTo(FaireIcon.Type.ARROW)
        assertThat(ctaButton.button?.contentDescription).isEqualTo("Home Decor")
        assertThat(ctaButton.onClick.map { it.navigate }).containsExactly(
            NavigateAction(link = "/category/home_decor"),
        )
        assertThat(ctaButton.loggingData?.instanceIdentifier).isEqualTo(C1_HOME_DECOR)
    }

    @Test
    fun `convert omits the arrow CTA when the C1 category page url cannot be resolved`() {
        val c1 = category(C1_HOME_DECOR)
        val c2 = category("home_decor|rugs")
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1
        every { navigationTree.findCategoryByPathIdentifier("home_decor|rugs") } returns c2
        stubTileResolution(c1 = c1, c2 = c2, name = "Rugs", path = "home_decor|rugs")
        // setUp() default returns null for any getCtaLinkUrl call, including listOf(c1).

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = listOf(tile("home_decor|rugs")),
                ),
            ),
            TileBatch.EMPTY,
        )

        val grid = result.single().gridComponent!!
        assertThat(grid.tiles).hasSize(1)
        assertThat(grid.gridCtaButton).isNull()
    }

    @Test
    fun `convert renders at most 6 tiles, falling back to the 7th and 8th fetched C2 when earlier ones fail to resolve`() {
        val c1 = category(C1_HOME_DECOR)
        val context = compilerContext()
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns c1

        // 8 fetched C2s; positions 1 (index 0) and 4 (index 3) are unresolvable.
        // Expected rendered tiles (6 total): c2_2, c2_3, c2_5, c2_6, c2_7, c2_8 — i.e. the 7th and 8th
        // fetched C2s are pulled in to fill the slots left by the two failures.
        val ranked = (1..8).map { "home_decor|c2_$it" }
        for ((index, path) in ranked.withIndex()) {
            val pos = index + 1
            if (pos == 1 || pos == 4) {
                every { navigationTree.findCategoryByPathIdentifier(path) } returns null
            } else {
                val c2 = category(path)
                every { navigationTree.findCategoryByPathIdentifier(path) } returns c2
                stubTileResolution(c1 = c1, c2 = c2, name = "Tile $pos", path = path)
            }
        }

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_HOME_DECOR,
                    c1DisplayName = "Home Decor",
                    tiles = ranked.map { tile(it) },
                ),
            ),
            TileBatch.EMPTY,
        )

        val tiles = result.single().gridComponent!!.tiles
        assertThat(tiles).hasSize(MAX_RENDERED_TILES_PER_C1_EXPECTED)
        assertThat(tiles.map { it.visualNavTile?.title })
            .containsExactly("Tile 2", "Tile 3", "Tile 5", "Tile 6", "Tile 7", "Tile 8")
        // tilePosition is the rendered slot, reassigned 0..5 after fallback substitution.
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(0, 1, 2, 3, 4, 5)
    }

    @Test
    fun `convert renders each injected sublevel Showroom tile with its localized title and own link`() {
        val context = compilerContext()
        val cases = listOf(
            Triple(SHOWROOM_WOMEN, "Showroom Women", "/category/Showroom/subcategory/Women"),
            Triple(SHOWROOM_MEN, "Showroom Men", "/category/Showroom/subcategory/Men"),
            Triple(SHOWROOM_FOOTWEAR, "Showroom Footwear", "/category/Showroom/subcategory/Footwear"),
        )
        val groups = cases.mapIndexed { index, (showroomPath, title, expectedLink) ->
            val c1Path = "c1_$index"
            val c1 = category(c1Path)
            val subCategory = category(showroomPath)
            every { navigationTree.findCategoryByPathIdentifier(c1Path) } returns c1
            every { navigationTree.findCategoryByPathIdentifier(showroomPath) } returns subCategory
            every {
                visualNavCategoryTileResolver.getImageWithTagForCategory(
                    navigateToCategory = subCategory,
                    navigateFromCategory = c1,
                    navigationTree = navigationTree,
                    tag = SQUARE_CATEGORY_IMAGE_TAG,
                )
            } returns Image(url = "https://cdn.faire.com/$showroomPath-front.jpg")
            every { navigationTree.findPathCategoriesByPathIdentifier(showroomPath) } returns listOf(subCategory)
            every {
                categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(subCategory), filterKeys = null)
            } returns "https://faire.com$expectedLink".toHttpUrl()
            C1GroupData(
                c1PathIdentifier = c1Path,
                c1DisplayName = c1Path,
                tiles = listOf(tile(showroomPath, titleOverride = title)),
            )
        }

        val result = recommender.convert(context, updatedFor(*groups.toTypedArray()), TileBatch.EMPTY)

        assertThat(result).hasSize(cases.size)
        for ((index, component) in result.withIndex()) {
            val tile = component.gridComponent!!.tiles.single()
            // The tile resolves to its sublevel Showroom category but shows the localized "Showroom X" title.
            assertThat(tile.visualNavTile?.title).isEqualTo(cases[index].second)
            assertThat(tile.onClick.map { it.navigate })
                .containsExactly(NavigateAction(link = cases[index].third))
        }
    }

    @Test
    fun `convert renders both the Kids and Baby sublevel Showroom tiles for Kids & Baby`() {
        val context = compilerContext()
        val c1 = category(C1_KIDS_BABY)
        val showroomKids = category(SHOWROOM_KIDS)
        val showroomBaby = category(SHOWROOM_BABY)
        every { navigationTree.findCategoryByPathIdentifier(C1_KIDS_BABY) } returns c1
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM_KIDS) } returns showroomKids
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM_BABY) } returns showroomBaby
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = showroomKids,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/showroom-kids-front.jpg")
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = showroomBaby,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/showroom-baby-front.jpg")
        every { navigationTree.findPathCategoriesByPathIdentifier(SHOWROOM_KIDS) } returns listOf(showroomKids)
        every { navigationTree.findPathCategoriesByPathIdentifier(SHOWROOM_BABY) } returns listOf(showroomBaby)
        every {
            categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(showroomKids), filterKeys = null)
        } returns "https://faire.com/category/Showroom/subcategory/Kids".toHttpUrl()
        every {
            categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(showroomBaby), filterKeys = null)
        } returns "https://faire.com/category/Showroom/subcategory/Baby".toHttpUrl()

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_KIDS_BABY,
                    c1DisplayName = "Kids & Baby",
                    tiles = listOf(
                        tile(SHOWROOM_KIDS, titleOverride = "Showroom Kids"),
                        tile(SHOWROOM_BABY, titleOverride = "Showroom Baby"),
                    ),
                ),
            ),
            TileBatch.EMPTY,
        )

        val tiles = result.single().gridComponent!!.tiles
        assertThat(tiles.map { it.visualNavTile?.title }).containsExactly("Showroom Kids", "Showroom Baby")
        assertThat(tiles.map { it.visualNavTile?.firstImageUrl }).containsExactly(
            "https://cdn.faire.com/showroom-kids-front.jpg",
            "https://cdn.faire.com/showroom-baby-front.jpg",
        )
        assertThat(tiles.flatMap { tile -> tile.onClick.mapNotNull { it.navigate } }).containsExactly(
            NavigateAction(link = "/category/Showroom/subcategory/Kids"),
            NavigateAction(link = "/category/Showroom/subcategory/Baby"),
        )
    }

    @Test
    fun `convert keeps the top-level Showroom destination and image for Apparel`() {
        val context = compilerContext()
        val c1 = category(C1_APPAREL)
        val showroom = category(SHOWROOM)
        every { navigationTree.findCategoryByPathIdentifier(C1_APPAREL) } returns c1
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM) } returns showroom
        every { visualNavCategoryTileResolver.getName(showroom, c1, navigationTree) } returns "Showroom"
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = showroom,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.faire.com/showroom-front.jpg")
        every { navigationTree.findPathCategoriesByPathIdentifier(SHOWROOM) } returns listOf(showroom)
        every {
            categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(showroom), filterKeys = null)
        } returns "https://faire.com/category/Showroom".toHttpUrl()

        val result = recommender.convert(
            context,
            updatedFor(
                C1GroupData(
                    c1PathIdentifier = C1_APPAREL,
                    c1DisplayName = "Apparel",
                    tiles = listOf(tile(SHOWROOM)),
                ),
            ),
            TileBatch.EMPTY,
        )

        val tile = result.single().gridComponent!!.tiles.single()
        assertThat(tile.visualNavTile?.firstImageUrl).isEqualTo("https://cdn.faire.com/showroom-front.jpg")
        assertThat(tile.onClick.map { it.navigate })
            .containsExactly(NavigateAction(link = "/category/Showroom"))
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

    private fun stubRanker(c1: Category, returns: List<Category>) {
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = c1.subCategories,
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } returns returns
    }

    /**
     * Stubs an injectable C1 (one in [NavigationSurfaceC1s.URL_IDS_WITH_SHOWROOM_AND_PREORDER_INJECTION])
     * so its real C2 subcategories and its injected Showroom + Preorder Apparel categories all resolve
     * in the tree, and the ranker echoes the combined candidate list back unchanged (subcategories
     * first, then injected). Returns the injected path identifiers in injection order.
     */
    private fun stubInjectableC1(
        urlId: String,
        c1Path: String = urlId,
        c1Name: String = urlId,
        subPaths: List<String> = listOf("$urlId|sub"),
    ): List<String> {
        val nav = navNode(path = c1Path, name = c1Name, urlId = urlId)
        val c1 = category(pathIdentifier = c1Path, subCategories = subPaths.map { category(it) })
        every { navigationTree.findCategoryByNavigationPath(urlId) } returns nav
        every { navigationTree.findCategoryByPathIdentifier(c1Path) } returns c1

        val injectedPaths = BrowseTabInjectedTiles.showroomTilesFor(urlId).map { it.pathIdentifier } + APPAREL_PREORDER
        val injectedCategories = injectedPaths.map { path ->
            val injectedCategory = category(path)
            every { navigationTree.findCategoryByPathIdentifier(path) } returns injectedCategory
            injectedCategory
        }
        val candidates = c1.subCategories + injectedCategories
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = candidates,
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } returns candidates
        return injectedPaths
    }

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

    // CategoryNavigationStatus has only UNKNOWN and INACTIVE. Anything other than INACTIVE
    // (including the default null) is treated as visible by NavigationDataClassMapper.
    private fun navNode(path: String, name: String, urlId: String = path): Category = Category(
        pathIdentifier = path,
        name = name,
        urlId = urlId,
    )
}
