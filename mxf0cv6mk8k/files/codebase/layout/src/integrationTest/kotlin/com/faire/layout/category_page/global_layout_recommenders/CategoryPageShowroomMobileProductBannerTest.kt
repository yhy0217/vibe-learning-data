package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryPathIdentifiers.WOMEN_APPAREL_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.navigation.NavigationTreeSetting.APPAREL_RETAILERS_ON_CORE_TREE_XP_261117
import com.faire.common.mapToSet
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.OnClickEventNames.SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME
import com.faire.layout.ShowroomLayoutCompilerConstants.MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.products.taxonomy.getCategoryTreeNode
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.products.taxonomy.getNavigationTreeNodeOrNull
import com.faire.proto.badges.Badge
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutResponse
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup.APPAREL
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.search.apparel.RetailerApparelPricePointDynamoBackedDataProvider
import com.faire.search.apparel.RetailerApparelPricePointInfoProvider
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DRESS_WOMENS_TAXONOMY_TYPE = "Dress - Women's"
private const val BOMBER_JACKET_WOMENS_TAXONOMY_TYPE = "Bomber Jacket - Women's"

/**
 * Integration test for [CategoryPageShowroomMobileProductLayoutSduiRecommenderV2].
 *
 * Ported from the monolith `CategoryPageShowroomLayoutTest.check content of category page shop
 * showroom products banner - mobile` test. The monolith version is kept there; this layout-service
 * version validates the same banner behavior through `LayoutBrowseAndCategoryPageAction`.
 *
 * The test needs a minimal navigation tree (just the natural `showroom` -> `showroom|women`
 * branch, no re-parenting under a `showroom|backing_root` node) and a distinct set of category
 * tree nodes (with `CategoryGroup.APPAREL` metadata on the top-level apparel C1 and the C2 paths
 * under test).
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageShowroomMobileProductBannerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var retailerApparelPricePointDynamoBackedDataProvider: RetailerApparelPricePointDynamoBackedDataProvider

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, false)
        setupCategoryPageLayoutConfiguration()
        setupApparelCategoryTree()
        setupShowroomNavigationTree()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `check content of category page shop showroom products banner - mobile`() {
        val apparelRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(retailerToken = apparelRetailer.token, storeType = CLOTHING_STORE.value)
        val nonApparelRetailer = retailerUserTesterFactory.create()

        dataProviderTester.insertIntoDynamo(
            retailerApparelPricePointDynamoBackedDataProvider,
            mapOf(
                apparelRetailer.token.id to
                    RetailerApparelPricePointInfoProvider.RetailerPricePointInfo(
                        isMidPricePoint = true,
                        isMidPricePointHighConfidence = true,
                    ),
                nonApparelRetailer.token.id to
                    RetailerApparelPricePointInfoProvider.RetailerPricePointInfo(
                        isMidPricePoint = true,
                        isMidPricePointHighConfidence = true,
                    ),
            ),
        )

        val products = setUpShowroomProducts()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        actionScopedRequestInformationProvider.asMobileClient {
            // Apparel retailer lands on the apparel C1, which exercises the special-case C1
            // mapping in ShowroomCategoriesProvider.findShowroomCategory that rewrites "apparel"
            // to its first "women*" subcategory (apparel|womens_apparel) before resolving the
            // showroom node.
            assertBannerContents(
                retailer = apparelRetailer,
                pathIdentifier = APPAREL_PATH_IDENTIFIER,
                products = products,
            )
            // Non-apparel retailer lands on the "women|apparel" C2 path.
            assertBannerContents(
                retailer = nonApparelRetailer,
                pathIdentifier = WOMEN_APPAREL_PATH_IDENTIFIER,
                products = products,
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `apparel retailer in treatment sees the shop showroom products banner on the women apparel C2`() {
        settingsMutator.writeSingleValue(APPAREL_RETAILERS_ON_CORE_TREE_XP_261117, true)
        val apparelRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(retailerToken = apparelRetailer.token, storeType = CLOTHING_STORE.value)

        dataProviderTester.insertIntoDynamo(
            retailerApparelPricePointDynamoBackedDataProvider,
            mapOf(
                apparelRetailer.token.id to
                    RetailerApparelPricePointInfoProvider.RetailerPricePointInfo(
                        isMidPricePoint = true,
                        isMidPricePointHighConfidence = true,
                    ),
            ),
        )

        val products = setUpShowroomProducts()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        actionScopedRequestInformationProvider.asMobileClient {
            assertBannerContents(
                retailer = apparelRetailer,
                pathIdentifier = WOMEN_APPAREL_PATH_IDENTIFIER,
                products = products,
            )
        }
    }

    private fun assertBannerContents(
        retailer: RetailerUserTester,
        pathIdentifier: String,
        products: ShowroomProductsFixture,
    ) {
        with(
            retailer.categoryPage(pathIdentifier = pathIdentifier)
                .layoutElements
                .single { it.onClickEventName == SHOWROOM_MOBILE_PRODUCT_BANNER_ON_CLICK_EVENT_NAME },
        ) {
            assertThat(mainText).isEqualTo("Shop Showroom")
            assertThat(ctaLink).isEqualTo("/category/Showroom/subcategory/Women")
            assertThat(ctaText).isEqualTo("See All")
            val tiles = layoutElementData.map { it.leanProductWithBrandTile!!.product }
            assertThat(tiles).hasSize(MAX_NUMBER_OF_PRODUCTS_ON_SHOP_PRODUCTS_BANNER)
            assertThat(tiles.mapToSet { it!!.product!!.name }).allMatch { name ->
                name in products.expectedProductNames
            }
            assertThat(tiles.flatMap { it!!.badgeList!!.badges.map { badge -> badge.type } })
                .containsOnly(Badge.BadgeType.SHOWROOM)
            assertThat(priority).isEqualTo(ApparelCategoryPageLayoutPriorities.SHOWROOM_MPP_PRODUCT_BANNER)
        }
    }

    private fun setupCategoryPageLayoutConfiguration() {
        settingsMutator.writeConfiguration(CATEGORY_PAGE_LAYOUT_CONFIGURATION) {
            segments {
                audience("Apparel retailers") {
                    criteria {
                        userType = RETAILER
                        isApparelRetailer = true
                    }
                    directValue { APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION }
                }
                audience("Core retailers") {
                    criteria {
                        userType = RETAILER
                        isApparelRetailer = false
                    }
                    directValue { CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION }
                }
                default {
                    directValue {
                        mapOf(
                            C1_DEFAULT to listOf(),
                            C2_DEFAULT to listOf(),
                            C3_DEFAULT to listOf(),
                        )
                    }
                }
            }
        }
    }

    /**
     * The recommender creates a banner for every category tree node with the APPAREL category
     * group. We mark the two C2 apparel categories under test (apparel|womens_apparel and
     * women|apparel) as APPAREL group so the banner is emitted for both. We also mark the apparel
     * C1 and link our test taxonomy types to it so the showroom badge is picked up by
     * LayoutShowroomProductChecker (whose default treatment path uses the apparel taxonomy-type
     * cache from LayoutApparelCategoryProductCache, which only considers APPAREL-group nodes).
     */
    private fun setupApparelCategoryTree() {
        createCategoryTreeNode(APPAREL_PATH_IDENTIFIER, "Apparel", parentPathIdentifier = null, treeLevel = 1)
        createCategoryTreeNode(
            APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER,
            "Women's Apparel",
            parentPathIdentifier = APPAREL_PATH_IDENTIFIER,
            treeLevel = 2,
        )
        createCategoryTreeNode(WOMEN_PATH_IDENTIFIER, "Women", parentPathIdentifier = null, treeLevel = 1)
        createCategoryTreeNode(
            WOMEN_APPAREL_PATH_IDENTIFIER,
            "Apparel",
            parentPathIdentifier = WOMEN_PATH_IDENTIFIER,
            treeLevel = 2,
        )

        markCategoryAsApparelGroup(APPAREL_PATH_IDENTIFIER)
        markCategoryAsApparelGroup(APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER)
        markCategoryAsApparelGroup(WOMEN_APPAREL_PATH_IDENTIFIER)

        // Link the taxonomy types our test products use to the apparel C1 so they are flagged as
        // apparel in both control (product-based) and treatment (taxonomy-type-based) branches of
        // LayoutApparelCategoryProductCache.
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            pathIdentifiers = listOf(APPAREL_PATH_IDENTIFIER),
            taxonomyType = DRESS_WOMENS_TAXONOMY_TYPE,
        )
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            pathIdentifiers = listOf(APPAREL_PATH_IDENTIFIER),
            taxonomyType = BOMBER_JACKET_WOMENS_TAXONOMY_TYPE,
        )
    }

    private fun createCategoryTreeNode(
        pathIdentifier: String,
        displayName: String,
        parentPathIdentifier: String?,
        treeLevel: Int,
    ) {
        if (serviceEventFixture.getCategoryTreeNodeOrNull(pathIdentifier) != null) return
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = displayName,
            parentNodePathIdentifier = parentPathIdentifier,
            treeLevel = treeLevel,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
            uniqueDisplayName = displayName,
        )
    }

    private fun markCategoryAsApparelGroup(pathIdentifier: String) {
        val categoryNode = serviceEventFixture.getCategoryTreeNode(pathIdentifier)
        testSetupHelper.createCategoryTreeNodeMetadata(
            categoryTreeNodeToken = categoryNode.token,
            categoryGroup = APPAREL,
            isAlcoholCategory = false,
        )
    }

    /**
     * Sets up the showroom navigation tree with the natural `showroom` -> `showroom|women`
     * parent chain, keeping the branch from [NavigationTreeTestFixtures.getShowroomBranch] as-is so
     * the banner's ctaLink resolves to `/category/Showroom/subcategory/Women` (matching the
     * monolith equivalent).
     */
    private fun setupShowroomNavigationTree() {
        val showroomNodes = NavigationTreeTestFixtures.getShowroomBranch().nodes
            .filterNot { navigationNode ->
                val pathIdentifier = navigationNode.node.pathIdentifier ?: return@filterNot false
                // Drop nodes whose backing categories we don't set up in this test, to avoid
                // navigation-tree fan-out that isn't relevant to the banner under test.
                pathIdentifier == "$SHOWROOM|women|jeans" ||
                    pathIdentifier == "$SHOWROOM|men" ||
                    pathIdentifier == "$SHOWROOM|men|activewear" ||
                    pathIdentifier == "$SHOWROOM|women|activewear" ||
                    pathIdentifier == "$SHOWROOM|women|outerwear"
            }
            .map { navigationNode ->
                // Trim backing categories on `showroom` itself to only the ones that exist in this
                // test setup so the navigation tree is internally consistent.
                if (navigationNode.node.pathIdentifier == SHOWROOM) {
                    navigationNode.copy(
                        backingCategoryPathIds = setOf(
                            APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER,
                            WOMEN_APPAREL_PATH_IDENTIFIER,
                        ),
                    )
                } else {
                    navigationNode
                }
            }

        testSetupHelper.createNavigationTreeNodes(showroomNodes)

        val showroomNavNode = serviceEventFixture.getNavigationTreeNodeOrNull(SHOWROOM) ?: return
        testSetupHelper.createCategoryNavigationCriteria(
            name = "Showroom criteria",
            description = "Can see Showroom",
            criteriaKey = NavigationCriteriaKey.SHOWROOM_VISIBILITY,
            expectedValue = "true",
            isDefault = false,
            linkedNavigationTreeNodeTokens = listOf(showroomNavNode.token),
        )
    }

    private fun setUpShowroomProducts(): ShowroomProductsFixture {
        val usShowroomBrand = testSetupHelper.createBrand()
        val canShowroomBrand = testSetupHelper.createBrand()
        testSetupHelper.setBrandAudience(usShowroomBrand.token, isElevatedMidPricePointPlus = true)
        testSetupHelper.setBrandAudience(canShowroomBrand.token, isElevatedMidPricePointPlus = true)

        val womenActivewearProducts = (1..14).map {
            testSetupHelper.createProductForBrand(
                brandToken = usShowroomBrand.token,
                taxonomyType = DRESS_WOMENS_TAXONOMY_TYPE,
                name = "MPP+ women activewear product",
                categories = listOf(APPAREL_PATH_IDENTIFIER, APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER),
            )
        }
        val womenOutwearProducts = (1..11).map {
            testSetupHelper.createProductForBrand(
                brandToken = canShowroomBrand.token,
                taxonomyType = BOMBER_JACKET_WOMENS_TAXONOMY_TYPE,
                name = "MPP+ women outwear product",
                categories = listOf(APPAREL_PATH_IDENTIFIER, APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER),
            )
        }

        searchServiceClient.overrideProducts(
            categoryPathIdentifier = "$SHOWROOM|women",
            filterKeys = listOf(),
            results = womenActivewearProducts.map { it.token } + womenOutwearProducts.map { it.token },
        )

        return ShowroomProductsFixture(
            expectedProductNames = setOf(
                "MPP+ women activewear product",
                "MPP+ women outwear product",
            ),
        )
    }

    private data class ShowroomProductsFixture(val expectedProductNames: Set<String>)

    private fun RetailerUserTester.categoryPage(pathIdentifier: String): CategoryPageLayoutResponse {
        return getCategoryPageLayout(
            request = CategoryPageLayoutRequest(
                pathIdentifier = pathIdentifier,
                pageType = CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE,
            ),
        )
    }
}
