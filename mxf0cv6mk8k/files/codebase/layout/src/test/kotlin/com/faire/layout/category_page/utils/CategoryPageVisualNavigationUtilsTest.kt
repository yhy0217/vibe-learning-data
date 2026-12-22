package com.faire.layout.category_page.utils

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeNodeData
import com.faire.category.navigation.CachedNavigationTreeNodesProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.data_providers.TrendingC2sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageVisualNavigationUtilsTest {
    private lateinit var categoryRecommendationHelper: CategoryRecommendationHelper
    private lateinit var trendingC2sByC1DynamoBackendDataProvider: TrendingC2sByC1DynamoBackendDataProvider
    private lateinit var trendingC3sByC2DynamoBackedDataProvider: TrendingC3sByC2DynamoBackedDataProvider
    private lateinit var navigationTreeNodesProvider: CachedNavigationTreeNodesProvider
    private lateinit var utils: CategoryPageVisualNavigationUtils

    private val retailerToken = "ret_test"
    private val retailer = LayoutRetailer(token = retailerToken, name = "Test", countryCode = "USA")

    @BeforeEach
    fun setUp() {
        categoryRecommendationHelper = mockk(relaxed = true)
        trendingC2sByC1DynamoBackendDataProvider = mockk(relaxed = true)
        trendingC3sByC2DynamoBackedDataProvider = mockk(relaxed = true)
        navigationTreeNodesProvider = mockk(relaxed = true)

        // Default: ranker preserves input order so tests can pin path-id ordering deterministically.
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = any(),
                retailer = any(),
                sourceName = any(),
                useV2 = any(),
                categoryTree = any(),
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = any(),
                fallback = any(),
            )
        } answers { firstArg() }

        utils = CategoryPageVisualNavigationUtils(
            categoryRecommendationHelper = categoryRecommendationHelper,
            trendingC2sByC1DynamoBackendDataProvider = trendingC2sByC1DynamoBackendDataProvider,
            trendingC3sByC2DynamoBackedDataProvider = trendingC3sByC2DynamoBackedDataProvider,
            navigationTreeNodesProvider = navigationTreeNodesProvider,
        )
    }

    // ---- getPathIdsWithVisualNavigationCarousel ----

    @Test
    fun `getPathIdsWithVisualNavigationCarousel includes nodes that have children`() {
        every { navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(LocaleKey.ENGLISH) } returns mapOf(
            "home_living" to listOf(navNode("home_living|bedding")),
            "home_living|bedding" to listOf(navNode("home_living|bedding|blankets")),
        )

        val result = utils.getPathIdsWithVisualNavigationCarousel()

        assertThat(result).contains("home_living", "home_living|bedding")
    }

    @Test
    fun `getPathIdsWithVisualNavigationCarousel excludes leaf nodes with no merchandising theme`() {
        every { navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(LocaleKey.ENGLISH) } returns mapOf(
            "home_living" to listOf(navNode("home_living|bedding")),
        )

        val result = utils.getPathIdsWithVisualNavigationCarousel()

        assertThat(result).doesNotContain("home_living|bedding")
    }

    @Test
    fun `getPathIdsWithVisualNavigationCarousel includes merchandising-theme leaf nodes`() {
        every { navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(LocaleKey.ENGLISH) } returns mapOf(
            "women" to listOf(
                navNode("women|apparel_2"),
                navNode("women|new_arrivals"),
            ),
            "women|apparel_2" to listOf(navNode("women|apparel_2|dresses")),
        )

        val result = utils.getPathIdsWithVisualNavigationCarousel()

        assertThat(result).contains("women|new_arrivals")
        assertThat(result).doesNotContain("women|apparel_2|dresses")
    }

    @Test
    fun `getPathIdsWithVisualNavigationCarousel includes preorder apparel when it has children`() {
        every { navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(LocaleKey.ENGLISH) } returns mapOf(
            "preorder_apparel" to listOf(navNode("preorder_apparel|spring")),
        )

        val result = utils.getPathIdsWithVisualNavigationCarousel()

        assertThat(result).contains("preorder_apparel")
    }

    @Test
    fun `getPathIdsWithVisualNavigationCarousel excludes empty root key from combined nav and category tree`() {
        every { navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(LocaleKey.ENGLISH) } returns mapOf(
            "" to listOf(navNode("footwear"), navNode("apparel")),
            "footwear" to listOf(navNode("footwear|womens_footwear_2")),
            "apparel" to listOf(navNode("apparel|womens_apparel_2")),
        )

        val result = utils.getPathIdsWithVisualNavigationCarousel()

        assertThat(result).doesNotContain("")
        assertThat(result).contains("footwear", "apparel")
    }

    // ---- getVisualNavigationTargetPathIds: taxonomy C1 / C2 ----

    @Test
    fun `taxonomy C1 returns bestsellers + new_products + new_arrivals followed by ranked trending C2s`() {
        val tree = treeWith(
            cat(
                pathIdentifier = "home_living",
                treeLevel = 1,
                isProductBased = true,
                subCategories = listOf(
                    navOnly("home_living|bestsellers"),
                    navOnly("home_living|new_products"),
                    navOnly("home_living|new_arrivals"),
                    cat("home_living|bedding", treeLevel = 2, isProductBased = true),
                    cat("home_living|bath", treeLevel = 2, isProductBased = true),
                    cat("home_living|garden_outdoor", treeLevel = 2, isProductBased = true),
                ),
            ),
        )
        stubTrendingC2sByC1(
            parent = "home_living",
            ordered = listOf("home_living|bedding", "home_living|bath", "home_living|garden_outdoor"),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "home_living", tree, retailer)

        assertThat(result).containsExactly(
            "home_living|bestsellers",
            "home_living|new_products",
            "home_living|new_arrivals",
            "home_living|bedding",
            "home_living|bath",
            "home_living|garden_outdoor",
        )
    }

    @Test
    fun `taxonomy C1 filters out eco-friendly subcategory`() {
        val tree = treeWith(
            cat(
                pathIdentifier = "home_living",
                treeLevel = 1,
                isProductBased = true,
                subCategories = listOf(
                    navOnly("home_living|bestsellers"),
                    navOnly("home_living|new_products"),
                    navOnly("home_living|new_arrivals"),
                    cat("home_living|bedding", treeLevel = 2, isProductBased = true),
                    navOnly("home_living|${CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS}"),
                ),
            ),
        )
        stubTrendingC2sByC1(parent = "home_living", ordered = listOf("home_living|bedding"))

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "home_living", tree, retailer)

        assertThat(result)
            .contains("home_living|bedding")
            .doesNotContain("home_living|${CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS}")
    }

    @Test
    fun `taxonomy C2 returns ranked trending C3s`() {
        val tree = treeWith(
            cat(
                pathIdentifier = "home_living|bedding",
                treeLevel = 2,
                isProductBased = true,
                subCategories = listOf(
                    navOnly("home_living|bedding|bestsellers"),
                    navOnly("home_living|bedding|new_products"),
                    navOnly("home_living|bedding|new_arrivals"),
                    cat("home_living|bedding|blankets_duvets", treeLevel = 3, isProductBased = true),
                    cat("home_living|bedding|pillows", treeLevel = 3, isProductBased = true),
                    cat("home_living|bedding|quilts_coverlets", treeLevel = 3, isProductBased = true),
                ),
            ),
        )
        every {
            trendingC3sByC2DynamoBackedDataProvider.getTrendingC3sByC2WithoutFiltering(
                retailerToken = retailerToken,
                pathIdentifier = "home_living|bedding",
            )
        } returns listOf(
            "home_living|bedding|blankets_duvets",
            "home_living|bedding|pillows",
            "home_living|bedding|quilts_coverlets",
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "home_living|bedding", tree, retailer)

        assertThat(result).containsExactly(
            "home_living|bedding|bestsellers",
            "home_living|bedding|new_products",
            "home_living|bedding|new_arrivals",
            "home_living|bedding|blankets_duvets",
            "home_living|bedding|pillows",
            "home_living|bedding|quilts_coverlets",
        )
    }

    // ---- getVisualNavigationTargetPathIds: bestsellers / new_products / showroom ----

    @Test
    fun `bestsellers C1 ranks taxonomy-backed subnodes`() {
        val tree = treeWith(
            cat(
                pathIdentifier = CategoryPathIdentifiers.BESTSELLERS,
                treeLevel = 1,
                subCategories = listOf(
                    cat("bestsellers|home_living", treeLevel = 2),
                    cat("bestsellers|jewelry", treeLevel = 2),
                    cat("bestsellers|men", treeLevel = 2),
                    cat("bestsellers|women", treeLevel = 2),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(
            retailerToken,
            CategoryPathIdentifiers.BESTSELLERS,
            tree,
            retailer,
        )

        assertThat(result).containsExactly(
            "bestsellers|home_living",
            "bestsellers|jewelry",
            "bestsellers|men",
            "bestsellers|women",
        )
    }

    @Test
    fun `bestsellers C2 in taxonomy path returns siblings' bestsellers C3s`() {
        // home_living|bestsellers should drill into home_living's siblings' bestsellers nodes.
        val parent = cat(
            pathIdentifier = "home_living",
            treeLevel = 1,
            subCategories = listOf(
                cat("home_living|bath", treeLevel = 2, subCategories = listOf(navOnly("home_living|bath|bestsellers"))),
                cat("home_living|bedding", treeLevel = 2, subCategories = listOf(navOnly("home_living|bedding|bestsellers"))),
                cat("home_living|garden_outdoor", treeLevel = 2, subCategories = listOf(navOnly("home_living|garden_outdoor|bestsellers"))),
            ),
        )
        val tree = mockk<CategoryTree>()
        every { tree.findCategoryByPathIdentifier("home_living|bestsellers", any()) } returns
            cat("home_living|bestsellers", treeLevel = 2, isProductBased = false)
        every { tree.findPathCategoriesByPathIdentifier("home_living|bestsellers") } returns listOf(
            parent,
            cat("home_living|bestsellers", treeLevel = 2, isProductBased = false),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "home_living|bestsellers", tree, retailer)

        assertThat(result).containsExactly(
            "home_living|bath|bestsellers",
            "home_living|bedding|bestsellers",
            "home_living|garden_outdoor|bestsellers",
        )
    }

    @Test
    fun `C2 New Arrivals in C1 nav path returns siblings' New Arrivals C3s`() {
        // women|new_arrivals should drill into women's product siblings' new_arrivals nodes, mirroring
        // how home_living|bestsellers drills into its siblings' bestsellers nodes. This is the target
        // generation for the Women|New Arrivals request that previously rendered no carousel.
        val parent = cat(
            pathIdentifier = "women",
            treeLevel = 1,
            subCategories = listOf(
                cat("women|apparel_2", treeLevel = 2, subCategories = listOf(navOnly("women|apparel_2|new_arrivals"))),
                cat("women|accessories_2", treeLevel = 2, subCategories = listOf(navOnly("women|accessories_2|new_arrivals"))),
            ),
        )
        val tree = mockk<CategoryTree>()
        every { tree.findCategoryByPathIdentifier("women|new_arrivals", any()) } returns
            cat("women|new_arrivals", treeLevel = 2, isProductBased = false)
        every { tree.findPathCategoriesByPathIdentifier("women|new_arrivals") } returns listOf(
            parent,
            cat("women|new_arrivals", treeLevel = 2, isProductBased = false),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "women|new_arrivals", tree, retailer)

        assertThat(result).containsExactly(
            "women|apparel_2|new_arrivals",
            "women|accessories_2|new_arrivals",
        )
    }

    @Test
    fun `new_arrivals theme leaf under a C3 in a taxonomy path returns siblings' C4 new_arrivals nodes`() {
        // home_living|bath|new_arrivals should drill into bath's C3 siblings' new_arrivals C4 nodes.
        val parent = cat(
            pathIdentifier = "home_living|bath",
            treeLevel = 2,
            subCategories = listOf(
                cat("home_living|bath|towels", treeLevel = 3, subCategories = listOf(navOnly("home_living|bath|towels|new_arrivals"))),
                cat("home_living|bath|shower_curtains", treeLevel = 3, subCategories = listOf(navOnly("home_living|bath|shower_curtains|new_arrivals"))),
            ),
        )
        val tree = mockk<CategoryTree>()
        every { tree.findCategoryByPathIdentifier("home_living|bath|new_arrivals", any()) } returns
            cat("home_living|bath|new_arrivals", treeLevel = 3, isProductBased = false)
        every { tree.findPathCategoriesByPathIdentifier("home_living|bath|new_arrivals") } returns listOf(
            cat("home_living", treeLevel = 1),
            parent,
            cat("home_living|bath|new_arrivals", treeLevel = 3, isProductBased = false),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "home_living|bath|new_arrivals", tree, retailer)

        assertThat(result).containsExactly(
            "home_living|bath|towels|new_arrivals",
            "home_living|bath|shower_curtains|new_arrivals",
        )
    }

    @Test
    fun `bestsellers theme leaf anchored at a C3 in a taxonomy path returns siblings' C4 bestsellers nodes`() {
        // The "aunt/uncle" relationship holds at any depth: c1|c2|c3|bestsellers should drill into
        // c3's C4 siblings' bestsellers nodes, e.g. c1|c2|c3|c4|bestsellers, exactly one level below
        // each sibling -- the same shape as the C1- and C2-anchored cases above.
        val parent = cat(
            pathIdentifier = "c1|c2|c3",
            treeLevel = 3,
            subCategories = listOf(
                cat("c1|c2|c3|c4a", treeLevel = 4, subCategories = listOf(navOnly("c1|c2|c3|c4a|bestsellers"))),
                cat("c1|c2|c3|c4b", treeLevel = 4, subCategories = listOf(navOnly("c1|c2|c3|c4b|bestsellers"))),
            ),
        )
        val tree = mockk<CategoryTree>()
        every { tree.findCategoryByPathIdentifier("c1|c2|c3|bestsellers", any()) } returns
            cat("c1|c2|c3|bestsellers", treeLevel = 4, isProductBased = false)
        every { tree.findPathCategoriesByPathIdentifier("c1|c2|c3|bestsellers") } returns listOf(
            cat("c1", treeLevel = 1),
            cat("c1|c2", treeLevel = 2),
            parent,
            cat("c1|c2|c3|bestsellers", treeLevel = 4, isProductBased = false),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "c1|c2|c3|bestsellers", tree, retailer)

        assertThat(result).containsExactly(
            "c1|c2|c3|c4a|bestsellers",
            "c1|c2|c3|c4b|bestsellers",
        )
    }

    @Test
    fun `sale hub C1 puts FLASH_DEALS first then ranks remaining subcategories`() {
        val tree = treeWith(
            cat(
                pathIdentifier = CategoryPathIdentifiers.SALE,
                treeLevel = 1,
                subCategories = listOf(
                    cat("sale|sale_c2_a", treeLevel = 2),
                    cat("sale|${CategoryPathIdentifiers.FLASH_DEALS}", treeLevel = 2),
                    cat("sale|sale_c2_b", treeLevel = 2),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(
            retailerToken,
            CategoryPathIdentifiers.SALE,
            tree,
            retailer,
        )

        assertThat(result.first()).isEqualTo("sale|${CategoryPathIdentifiers.FLASH_DEALS}")
        assertThat(result).containsExactlyInAnyOrder(
            "sale|${CategoryPathIdentifiers.FLASH_DEALS}",
            "sale|sale_c2_a",
            "sale|sale_c2_b",
        )
    }

    @Test
    fun `showroom C1 ranks subnodes via embedding`() {
        val tree = treeWith(
            cat(
                pathIdentifier = SHOWROOM,
                treeLevel = 1,
                subCategories = listOf(
                    cat("showroom|women", treeLevel = 2),
                    cat("showroom|men", treeLevel = 2),
                    cat("showroom|kids", treeLevel = 2),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, SHOWROOM, tree, retailer)

        assertThat(result).containsExactly("showroom|women", "showroom|men", "showroom|kids")
    }

    @Test
    fun `new brands C1 ranks subnodes via embedding`() {
        val tree = treeWith(
            cat(
                pathIdentifier = CategoryPathIdentifiers.NEW_BRANDS,
                treeLevel = 1,
                subCategories = listOf(
                    cat("new_brands|jewelry", treeLevel = 2),
                    cat("new_brands|home_living", treeLevel = 2),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(
            retailerToken,
            CategoryPathIdentifiers.NEW_BRANDS,
            tree,
            retailer,
        )

        assertThat(result).containsExactly("new_brands|jewelry", "new_brands|home_living")
    }

    @Test
    fun `all brands root ranks subnodes via embedding`() {
        val tree = treeWith(
            cat(
                pathIdentifier = ALL_BRANDS,
                treeLevel = 1,
                subCategories = listOf(
                    cat("all_brands|apparel", treeLevel = 2),
                    cat("all_brands|home_living", treeLevel = 2),
                    cat("all_brands|beauty", treeLevel = 2),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, ALL_BRANDS, tree, retailer)

        assertThat(result).containsExactly(
            "all_brands|apparel",
            "all_brands|home_living",
            "all_brands|beauty",
        )
    }

    @Test
    fun `all brands c2-equivalent ranks subnodes via embedding`() {
        val tree = treeWith(
            cat(
                pathIdentifier = "all_brands|apparel",
                treeLevel = 2,
                subCategories = listOf(
                    cat("all_brands|apparel|womens_apparel_2", treeLevel = 3),
                    cat("all_brands|apparel|mens_apparel_2", treeLevel = 3),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "all_brands|apparel", tree, retailer)

        assertThat(result).containsExactly(
            "all_brands|apparel|womens_apparel_2",
            "all_brands|apparel|mens_apparel_2",
        )
    }

    @Test
    fun `unknown path identifier returns empty list`() {
        val tree = mockk<CategoryTree>()
        every { tree.findPathCategoriesByPathIdentifier(any()) } returns listOf()

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "unknown|path", tree, retailer)

        assertThat(result).isEmpty()
    }

    @Test
    fun `preorder apparel C1 routes to C1 branch and returns trending children`() {
        val tree = treeWith(
            cat(
                pathIdentifier = "preorder_apparel",
                treeLevel = 1,
                isProductBased = true,
                subCategories = listOf(
                    cat("preorder_apparel|spring", treeLevel = 2, isProductBased = true),
                    cat("preorder_apparel|fall", treeLevel = 2, isProductBased = true),
                ),
            ),
        )
        stubTrendingC2sByC1(
            parent = "preorder_apparel",
            ordered = listOf("preorder_apparel|spring", "preorder_apparel|fall"),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "preorder_apparel", tree, retailer)

        assertThat(result).containsExactly("preorder_apparel|spring", "preorder_apparel|fall")
    }

    @Test
    fun `taxonomy C1 excludes subcategories the retailer's tree does not consider visible`() {
        // e.g. a future preorder season with no products yet: NavigationCriteriaEvaluators (product
        // count, active season, etc.) have already dropped it from the retailer's navigation tree.
        val tree = treeWith(
            cat(
                pathIdentifier = "preorder_apparel",
                treeLevel = 1,
                isProductBased = true,
                subCategories = listOf(
                    cat("preorder_apparel|fall_winter_26", treeLevel = 2, isProductBased = true),
                    cat("preorder_apparel|spring_summer_28", treeLevel = 2, isProductBased = true),
                ),
            ),
        )
        stubTrendingC2sByC1(
            parent = "preorder_apparel",
            ordered = listOf("preorder_apparel|fall_winter_26", "preorder_apparel|spring_summer_28"),
        )
        every { tree.hasPathIdentifier("preorder_apparel|spring_summer_28") } returns false

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "preorder_apparel", tree, retailer)

        assertThat(result)
            .contains("preorder_apparel|fall_winter_26")
            .doesNotContain("preorder_apparel|spring_summer_28")
    }

    @Test
    fun `taxonomy C3 includes C4 child when C4 category tree nodes are enabled for the retailer (treatment)`() {
        // C4ProductTypeCriteriaEvaluator (backed by C4CategoryTreeNodesVisibilityResolver) strips C4 nodes
        // from the retailer's filtered navigation tree before it ever reaches this class, so
        // hasPathIdentifier reflects that upstream per-retailer decision. treeWith() defaults every path
        // to visible, modeling a retailer with the setting enabled (treatment).
        val tree = treeWith(
            cat(
                pathIdentifier = "women|activewear",
                treeLevel = 3,
                subCategories = listOf(
                    cat("women|activewear|leggings", treeLevel = 4),
                ),
            ),
        )

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "women|activewear", tree, retailer)

        assertThat(result).contains("women|activewear|leggings")
    }

    @Test
    fun `taxonomy C3 excludes C4 child when C4 category tree nodes are disabled for the retailer (control)`() {
        // Same tree shape as the treatment case above, but with the C4 path id marked not-visible: the
        // shape the retailer's filtered tree takes when ENABLE_USING_C4_CATEGORY_TREE_NODES_LOGGED_IN/OUT
        // is off for them, via C4ProductTypeCriteriaEvaluator dropping the node before this class sees it.
        val tree = treeWith(
            cat(
                pathIdentifier = "women|activewear",
                treeLevel = 3,
                subCategories = listOf(
                    cat("women|activewear|leggings", treeLevel = 4),
                ),
            ),
        )
        every { tree.hasPathIdentifier("women|activewear|leggings") } returns false

        val result = utils.getVisualNavigationTargetPathIds(retailerToken, "women|activewear", tree, retailer)

        assertThat(result).doesNotContain("women|activewear|leggings")
    }

    // ---- helpers ----

    private fun cat(
        pathIdentifier: String,
        treeLevel: Int = 1,
        isProductBased: Boolean = true,
        subCategories: List<Category> = listOf(),
    ): Category = Category(
        name = pathIdentifier.split("|").last(),
        urlId = pathIdentifier.replace("|", "-"),
        pathIdentifier = pathIdentifier,
        treeLevel = treeLevel,
        isProductBased = isProductBased,
        type = Category.Type.PRODUCT,
        subCategories = subCategories,
    )

    private fun navOnly(pathIdentifier: String): Category = cat(
        pathIdentifier = pathIdentifier,
        treeLevel = pathIdentifier.count { it == '|' } + 1,
        isProductBased = false,
    )

    private fun treeWith(category: Category): CategoryTree {
        val tree = mockk<CategoryTree>()
        every { tree.findCategoryByPathIdentifier(category.pathIdentifier!!, any()) } returns category
        // Default: every subcategory is present in the retailer's tree, so existing tests aren't
        // affected by the visibility check unless they explicitly stub a path id as absent.
        every { tree.hasPathIdentifier(any()) } returns true
        category.subCategories.forEach { sub ->
            every { tree.findCategoryByPathIdentifier(sub.pathIdentifier!!, any()) } returns sub
        }
        every { tree.findPathCategoriesByPathIdentifier(category.pathIdentifier!!) } returns
            pathCategoriesFor(category.pathIdentifier!!)
        return tree
    }

    private fun pathCategoriesFor(pathIdentifier: String): List<Category> {
        val segments = pathIdentifier.split("|")
        return segments.indices.map { i -> cat(segments.subList(0, i + 1).joinToString("|")) }
    }

    private fun stubTrendingC2sByC1(parent: String, ordered: List<String>) {
        every {
            trendingC2sByC1DynamoBackendDataProvider.getForRetailer(
                retailerToken = retailerToken,
                categories = listOf(parent),
            )
        } returns mapOf(
            RetailerCategoryKey(retailerToken = retailerToken, categoryPage = parent) to ordered,
        )
    }

    private fun navNode(pathIdentifier: String): CategoryTreeNodeData {
        val node = mockk<CategoryTreeNodeData>(relaxed = true)
        every { node.pathIdentifier } returns pathIdentifier
        return node
    }

    @Suppress("unused")
    private val unusedTrendingC3Key = TrendingC3sByC2Key::class
}
