package com.faire.layout.category_page

import com.faire.category.CategoryNames.PLUS_SIZE
import com.faire.category.CategoryPathIdentifiers.ACCESSORIES_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.category.NavigationTreeTestFixtures.NavigationTreeBranch
import com.faire.category.navigation.NavigationTreeSetting.APPAREL_RETAILERS_ON_CORE_TREE_XP_261117
import com.faire.category.navigation.NavigationTreeSetting.FLASH_SALES_POWER_USER_250219
import com.faire.category.navigation.invalidateAllNavigationTreeCachesForTests
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.OnClickEventNames.SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME
import com.faire.layout.OnClickEventNames.SHOWROOM_PRODUCT_BANNER_ON_CLICK_EVENT_NAME
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.PLUS_SIZE_PAGE
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.PREORDER_PAGE
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.RetailerAudienceInfo.RetailerCategory
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.search.apparel.RetailerApparelPricePointDynamoBackedDataProvider
import com.faire.search.apparel.RetailerApparelPricePointInfoProvider.RetailerPricePointInfo
import com.faire.search.filters.SearchFilterKeys.SORTING_KEY_PREFIX
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NUM_SEEDED_SHOWROOM_PRODUCTS = 14

private val APPAREL_CATEGORY_TREE_PATHS = listOf(
    APPAREL_PATH_IDENTIFIER,
    WOMEN_APPAREL_PATH_IDENTIFIER,
    "apparel|womens_apparel|activewear",
    "apparel|womens_apparel|outerwear",
)

private val SHOWROOM_PRODUCT_OVERRIDE_PATHS = listOf(
    "showroom|women",
    "showroom|women|activewear",
    "showroom|women|outerwear",
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var retailerApparelPricePointDynamoBackedDataProvider: RetailerApparelPricePointDynamoBackedDataProvider

    @Inject
    private lateinit var layoutCompilerCategoryPageTestHelper: LayoutCompilerCategoryPageTestHelper

    @Inject
    private lateinit var cacheInvalidator: TestCacheInvalidator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var apparelRetailerUser: RetailerUserTester
    private lateinit var nonApparelRetailerUser: RetailerUserTester
    private lateinit var midPricePointPlusApparelRetailerUser: RetailerUserTester
    private lateinit var nonMidPricePointPlusApparelRetailerUser: RetailerUserTester
    private lateinit var midPricePointPlusNonApparelRetailerUser: RetailerUserTester
    private lateinit var nonMidPricePointPlusNonApparelRetailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, false)
        seedCategoryTree()
        seedNavigationBranches()
        createRetailers()
        seedShowroomProducts()
        markApparelCategoryGroups()

        // Pre-populate the global layout cache so recommenders that read from dynamo (e.g. the
        // showroom mobile product banner) have data to return. This mirrors what the monolith
        // CategoryPageLayoutTestScenario does at the end of its setup.
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    fun `preorder page return empty layout element list`() {
        // c1
        assertThat(apparelRetailerUser.categoryPage(pageType = PREORDER_PAGE).layoutElements).isEmpty()
        assertThat(nonApparelRetailerUser.categoryPage(pageType = PREORDER_PAGE).layoutElements).isEmpty()

        // c2
        assertThat(
            apparelRetailerUser.categoryPage(
                filterKeys = listOf("preorder:fall_2023"),
                pageType = PREORDER_PAGE,
            ).layoutElements,
        ).isEmpty()

        assertThat(
            nonApparelRetailerUser.categoryPage(
                filterKeys = listOf("preorder:fall_2023"),
                pageType = PREORDER_PAGE,
            ).layoutElements,
        ).isEmpty()

        // c3
        assertThat(
            apparelRetailerUser.categoryPage(
                filterKeys = listOf("preorder:fall_2022|apparel|womens_apparel"),
                pageType = PREORDER_PAGE,
            ).layoutElements,
        ).isEmpty()

        assertThat(
            nonApparelRetailerUser.categoryPage(
                filterKeys = listOf("preorder:fall_2022|apparel|womens_apparel"),
                pageType = PREORDER_PAGE,
            ).layoutElements,
        ).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hide shop showroom products banner when category is not included for the feature`() {
        // For web, only show shop Showroom product banner in apparel categories C1 and C3
        assertThat(
            midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = ACCESSORIES_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.onClickEventName == SHOWROOM_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }
        assertThat(
            midPricePointPlusNonApparelRetailerUser.categoryPage(pathIdentifier = WOMEN_PATH_IDENTIFIER).layoutElements,
        ).noneMatch { it.onClickEventName == SHOWROOM_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }
        assertThat(
            midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = "apparel|womens_apparel").layoutElements,
        ).noneMatch { it.onClickEventName == SHOWROOM_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }

        // For mobile, only show shop Showroom product banner in apparel categories
        actionScopedRequestInformationProvider.asMobileClient {
            assertThat(
                midPricePointPlusNonApparelRetailerUser.categoryPage(pathIdentifier = WOMEN_PATH_IDENTIFIER).layoutElements,
            ).noneMatch { it.onClickEventName == SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }
            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = ACCESSORIES_PATH_IDENTIFIER).layoutElements,
            ).noneMatch { it.onClickEventName == SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }
            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = "accessories|womens_accessories").layoutElements,
            ).noneMatch { it.onClickEventName == SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }
            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = "accessories|womens_accessories|hats").layoutElements,
            ).noneMatch { it.onClickEventName == SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `category page shop showroom products banner doesn't show up if there is non-sort filter applied`() {
        actionScopedRequestInformationProvider.asMobileClient {
            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = APPAREL_PATH_IDENTIFIER)
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNotNull()
            assertThat(
                midPricePointPlusNonApparelRetailerUser.categoryPage(pathIdentifier = WOMEN_APPAREL_PATH_IDENTIFIER)
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNotNull()

            // apply sort filter key
            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(
                    pathIdentifier = APPAREL_PATH_IDENTIFIER,
                    filterKeys = listOf("$SORTING_KEY_PREFIX:filterKey"),
                )
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNotNull()
            assertThat(
                midPricePointPlusNonApparelRetailerUser.categoryPage(
                    pathIdentifier = WOMEN_APPAREL_PATH_IDENTIFIER,
                    filterKeys = listOf("$SORTING_KEY_PREFIX:filterKey"),
                )
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNotNull()

            // apply non-sort filter key
            assertThat(
                midPricePointPlusNonApparelRetailerUser.categoryPage(
                    pathIdentifier = WOMEN_APPAREL_PATH_IDENTIFIER,
                    filterKeys = listOf("filterKey"),
                )
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNull()

            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(
                    pathIdentifier = APPAREL_PATH_IDENTIFIER,
                    filterKeys = listOf("filterKey"),
                )
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `apparel retailer sees shop showroom products banner on core apparel category in treatment`() {
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, true)
        actionScopedRequestInformationProvider.asMobileClient {
            assertThat(
                midPricePointPlusApparelRetailerUser.categoryPage(pathIdentifier = WOMEN_APPAREL_PATH_IDENTIFIER)
                    .layoutElements
                    .firstOrNull { it.mainText == "Shop Showroom" },
            ).isNotNull()
        }
    }

    @Test
    fun `no banners shown for plus size pages when either getElement setting is on for multiple pricepoints`() {
        val plusSizeActivewearNavigationPath = "${PLUS_SIZE}|Activewear"
        assertThat(
            apparelRetailerUser.categoryPage(
                navigationPath = plusSizeActivewearNavigationPath,
                pageType = PLUS_SIZE_PAGE,
            ).layoutElements.map { it.type },
        ).isEmpty()

        assertThat(
            midPricePointPlusApparelRetailerUser.categoryPage(
                navigationPath = plusSizeActivewearNavigationPath,
            ).layoutElements.map { it.type },
        ).isEmpty()
    }

    @Test
    fun `bestseller pages return educational subheaders`() {
        val bestsellerEducationalSubheaderContent =
            "Discover products with the highest repeat sales in their category, inspired by your store."

        // c1
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Bestsellers",
            ).subheader,
        ).isEqualTo(bestsellerEducationalSubheaderContent)
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Women",
            ).subheader,
        ).isNull()

        // c2
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Bestsellers|Women",
            ).subheader,
        ).isEqualTo(bestsellerEducationalSubheaderContent)
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Women|Bestsellers",
            ).subheader,
        ).isEqualTo(bestsellerEducationalSubheaderContent)
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Women|Apparel",
            ).subheader,
        ).isNull()

        // c3
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Bestsellers|Women|Apparel",
            ).subheader,
        ).isEqualTo(bestsellerEducationalSubheaderContent)
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Women|Apparel|Bestsellers",
            ).subheader,
        ).isEqualTo(bestsellerEducationalSubheaderContent)
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Women|Apparel|Activewear",
            ).subheader,
        ).isNull()
    }

    @Test
    fun `Sale Hub should return subheader`() {
        // c1
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Sale",
            ).subheader,
        ).isEqualTo("Explore every deal on Faire, all in one place.")

        // c2
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Sale|Jewelry",
            ).subheader,
        ).isNull()

        // flash sales power user
        settingsMutator.writeSingleValue(FLASH_SALES_POWER_USER_250219, true)
        // c1
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Sale",
            ).subheader,
        ).isEqualTo("Explore every product on sale, all in one place.")

        // c2
        assertThat(
            nonApparelRetailerUser.categoryPage(
                navigationPath = "Sale|Jewelry",
            ).subheader,
        ).isNull()
    }

    private fun seedCategoryTree() {
        layoutCompilerCategoryPageTestHelper.setupApparelC1Tree()
        layoutCompilerCategoryPageTestHelper.configureApparelCategoryPageLayoutSetting()
        layoutCompilerCategoryPageTestHelper.normalizeDefaultCategoryLabels()
    }

    private fun seedNavigationBranches() {
        // Seed navigation branches/nodes that the migrated tests reach into. The default
        // layout-service test bootstrap doesn't create these, but the tests reference them
        // by navigation path (Bestsellers, Sale, Plus Size) or by C2 path (accessories|womens_accessories).
        seedNavigationBranch(
            NavigationTreeBranch(
                nodes = NavigationTreeTestFixtures.getBestsellersNavigationNodes() + extraBestsellersNodes(),
                navigationCriteriaToPaths = null,
            ),
        )
        seedNavigationBranch(
            NavigationTreeBranch(
                nodes = NavigationTreeTestFixtures.getSaleHubNavigationNodes(),
                navigationCriteriaToPaths = null,
            ),
        )
        seedNavigationBranch(NavigationTreeTestFixtures.getPlusSizeBranch())
        ensureNavigationNode(
            pathIdentifier = "accessories|womens_accessories",
            displayName = "Women",
            parentNavigationPathId = ACCESSORIES_PATH_IDENTIFIER,
            backingCategoryPathIds = setOf("accessories|womens_accessories"),
        )
        ensureNavigationNode(
            pathIdentifier = WOMEN_PATH_IDENTIFIER,
            displayName = "Women",
            parentNavigationPathId = null,
            backingCategoryPathIds = setOf(),
        )
        ensureNavigationNode(
            pathIdentifier = "women|apparel",
            displayName = "Apparel",
            parentNavigationPathId = WOMEN_PATH_IDENTIFIER,
            backingCategoryPathIds = setOf(),
        )
        ensureNavigationNode(
            pathIdentifier = "women|apparel|activewear",
            displayName = "Activewear",
            parentNavigationPathId = "women|apparel",
            backingCategoryPathIds = setOf(),
        )
        cacheInvalidator.invalidateAllNavigationTreeCachesForTests()
    }

    private fun createRetailers() {
        apparelRetailerUser = createApparelRetailer()
        nonApparelRetailerUser = retailerUserTesterFactory.create()
        midPricePointPlusApparelRetailerUser = createApparelRetailer()
        nonMidPricePointPlusApparelRetailerUser = createApparelRetailer()
        midPricePointPlusNonApparelRetailerUser = retailerUserTesterFactory.create()
        nonMidPricePointPlusNonApparelRetailerUser = retailerUserTesterFactory.create()

        dataProviderTester.insertIntoDynamo(
            retailerApparelPricePointDynamoBackedDataProvider,
            mapOf(
                midPricePointPlusApparelRetailerUser.token.id to
                    RetailerPricePointInfo(isMidPricePoint = true, isMidPricePointHighConfidence = true),
                midPricePointPlusNonApparelRetailerUser.token.id to
                    RetailerPricePointInfo(isMidPricePoint = true, isMidPricePointHighConfidence = true),
            ),
        )
    }

    private fun createApparelRetailer(): RetailerUserTester {
        val retailer = retailerUserTesterFactory.create(
            retailerAudience = RetailerCategory.APPAREL,
        )
        testSetupHelper.createStyleQuiz(
            retailerToken = retailer.token,
            storeType = CLOTHING_STORE.value,
        )
        return retailer
    }

    private fun markApparelCategoryGroups() {
        // Tag the apparel C1/C2 categories so CategoryTree.findCategoriesMatchingGroup(APPAREL)
        // returns them — the showroom mobile product banner recommender iterates over those to
        // produce its base layout elements.
        for (path in APPAREL_CATEGORY_TREE_PATHS) {
            markApparelCategoryGroup(path)
        }
    }

    private fun markApparelCategoryGroup(pathIdentifier: String) {
        val node = testSetupHelper.serviceEventFixture
            .getCategoryTreeNodeOrNull(pathIdentifier) ?: return
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = node.token,
            categoryGroup = CategoryTreeNodeMetadata.CategoryGroup.APPAREL,
            isAlcoholCategory = false,
        )
    }

    private fun seedShowroomProducts() {
        // The category-page Showroom mobile product banner recommender requires
        // MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER (=12) products in the matching showroom node.
        val brand = testSetupHelper.createBrand()
        val productTokens = (1..NUM_SEEDED_SHOWROOM_PRODUCTS).map {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Dress - Women's",
            ).token.id.toToken<PRODUCT>()
        }
        for (path in SHOWROOM_PRODUCT_OVERRIDE_PATHS) {
            searchServiceClient.overrideProducts(
                categoryPathIdentifier = path,
                filterKeys = listOf(),
                results = productTokens,
            )
        }
    }

    private fun extraBestsellersNodes(): List<NavigationNode> {
        // Cover the additional Bestsellers paths exercised by `bestseller pages return educational subheaders`
        // beyond what NavigationTreeTestFixtures.getBestsellersNavigationNodes() provides:
        // Bestsellers|Women, Bestsellers|Women|Apparel, Women|Bestsellers, Women|Apparel|Bestsellers.
        val nodes = listOf(
            Triple("bestsellers|women", "Women", "women"),
            Triple("bestsellers|women|apparel", "Apparel", "women|apparel"),
        ).map { (pathId, name, backingPathId) ->
            NavigationNode(
                node = NavigationTreeNode(
                    displayName = name,
                    pathIdentifier = pathId,
                    nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                    filters = listOf(),
                    layoutOrder = 0,
                ),
                parentNavigationPathId = pathId.substringBeforeLast("|"),
                backingCategoryPathIds = setOf(backingPathId),
            )
        }
        val subcategoryNodes = listOf(
            Triple("women|bestsellers", "women", "Bestsellers"),
            Triple("women|apparel|bestsellers", "women|apparel", "Bestsellers"),
        ).map { (pathId, parentPathId, name) ->
            NavigationNode(
                node = NavigationTreeNode(
                    displayName = name,
                    pathIdentifier = pathId,
                    nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                    filters = listOf(),
                    layoutOrder = 0,
                ),
                parentNavigationPathId = parentPathId,
                backingCategoryPathIds = setOf(parentPathId),
            )
        }
        return nodes + subcategoryNodes
    }

    private fun seedNavigationBranch(branch: NavigationTreeBranch) {
        testSetupHelper.createNavigationTreeNodes(branch.nodes)
        val navigationCriteriaToPaths = branch.navigationCriteriaToPaths
        if (navigationCriteriaToPaths != null) {
            val (criteria, pathIdentifiers) = navigationCriteriaToPaths
            testSetupHelper.createCategoryNavigationCriteria(
                criteria = criteria,
                pathIdentifiers = pathIdentifiers,
            )
        }
    }

    private fun ensureNavigationNode(
        pathIdentifier: String,
        displayName: String,
        parentNavigationPathId: String?,
        backingCategoryPathIds: Set<String>,
    ) {
        if (testSetupHelper.getActiveNavigationTreeNodeOrNull(pathIdentifier) != null) {
            return
        }
        testSetupHelper.createNavigationTreeNodes(
            listOf(
                NavigationNode(
                    node = NavigationTreeNode(
                        displayName = displayName,
                        pathIdentifier = pathIdentifier,
                        nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                        filters = listOf(),
                        layoutOrder = 0,
                    ),
                    parentNavigationPathId = parentNavigationPathId,
                    backingCategoryPathIds = backingCategoryPathIds,
                ),
            ),
        )
    }

    private fun RetailerUserTester.categoryPage(
        pathIdentifier: String? = null,
        navigationPath: String? = null,
        filterKeys: List<String> = listOf(),
        pageType: CategoryPageLayoutRequest.PageType = NORMAL_CATEGORY_PAGE,
    ): CategoryPageLayoutResponse {
        return getCategoryPageLayout(
            CategoryPageLayoutRequest(
                pathIdentifier = pathIdentifier,
                navigationPath = navigationPath,
                filterKeys = filterKeys,
                pageType = pageType,
            ),
        )
    }
}
