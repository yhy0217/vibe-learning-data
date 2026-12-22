package com.faire.layout.actions

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.common.getDateTime
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues.CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.GiftsHubSetting.GIFTS_HUB_PRODUCT_SEARCH_RPC_261118
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.NavigationTreeNode.NodeContentType.PRODUCT
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.settings.AudienceCriteria.UserType.RETAILER
import com.faire.recommendations.data_providers.TrendingC2sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Wiring smokes for the visual-navigation recommender on category pages.
 *
 * Path-id resolution branches (taxonomy C1/C2, bestsellers, sale hub, showroom,
 * new products, eco-friendly filter) are unit-tested in
 * `CategoryPageVisualNavigationUtilsTest`. Setting-driven branches in the
 * recommender (mobile direct-nav, showroom RSC, null-retailer / empty-categories
 * guards, MOBILE_VISUAL_NAV_CAROUSEL token shape) are unit-tested in
 * `CategoryPageVisualNavigationRecommenderTest` under `layout-migrating`. This
 * class only proves the recommender is wired into the layout pipeline through
 * `LayoutBrowseAndCategoryPageAction`.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class CategoryPageVisualNavigationRecommenderTest {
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
    private lateinit var layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var trendingC2sByC1DynamoBackendDataProvider: TrendingC2sByC1DynamoBackendDataProvider

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        createCoreRetailerVisualNavigationTestNodes()
        createAllBrandsVisualNavigationTestNode()
        testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.getEvergreenGiftNavigationNodes())
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeConfiguration(CATEGORY_PAGE_LAYOUT_CONFIGURATION) {
            segments {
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

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `core retailer c1 page renders a visual navigation carousel through the layout pipeline`() {
        val rankedC2s = listOf("home_living|bedding", "home_living|bath", "home_living|garden_outdoor")
        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC2sByC1DynamoBackendDataProvider,
            keyToValue = mapOf(
                RetailerCategoryKey(
                    retailerToken = retailerUser.token.id,
                    categoryPage = CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER,
                ) to rankedC2s,
            ),
        )

        val component = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER)
            .getComponentByName("category_page__visual_navigation")!!
        val tilePathIds = component.carouselComponent!!.tiles.map {
            it.onView.single().recordCategoryNodesVisibility!!.categoryPathIdentifiers.single()
        }

        assertThat(tilePathIds).containsExactly(
            "home_living|bestsellers",
            "home_living|new_products",
            "home_living|new_arrivals",
            "home_living|bedding",
            "home_living|bath",
            "home_living|garden_outdoor",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mobile uses 8px top spacing on the visual nav carousel`() {
        val rankedC2s = listOf("home_living|bedding", "home_living|bath", "home_living|garden_outdoor")
        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC2sByC1DynamoBackendDataProvider,
            keyToValue = mapOf(
                RetailerCategoryKey(
                    retailerToken = retailerUser.token.id,
                    categoryPage = CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER,
                ) to rankedC2s,
            ),
        )

        val component = retailerUser.getBrowsePageViewLayout(
            pathIdentifier = CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER,
            isMobileApp = true,
        ).getComponentByName("category_page__visual_navigation")!!

        assertThat(component.style!!.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS))
        assertThat(component.style!!.responsiveBottomSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.L))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `web visual nav carousel keeps 16px top and drops its bottom spacing in the CatNav redesign treatment`() {
        insertTrendingC2s()
        settingsMutator.writeSingleValue(CATNAV_REDESIGN_XP_261120, true)

        val component = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER)
            .getComponentByName("category_page__visual_navigation")!!

        assertThat(component.style!!.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
        assertThat(component.style!!.bottomSpacing).isEqualTo(Spacing.SPACING_NONE)
        assertThat(component.style!!.responsiveBottomSpacing).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `web visual nav carousel keeps 16px top and its own bottom spacing in the CatNav redesign control`() {
        insertTrendingC2s()
        settingsMutator.writeSingleValue(CATNAV_REDESIGN_XP_261120, false)

        val component = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER)
            .getComponentByName("category_page__visual_navigation")!!

        assertThat(component.style!!.responsiveTopSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.R))
        assertThat(component.style!!.responsiveBottomSpacing)
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.L))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `all_brands page renders a visual navigation carousel when no market event is active`() {
        val component = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.ALL_BRANDS)
            .getComponentByName("category_page__visual_navigation")

        assertThat(component).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `all_brands page hides the visual navigation carousel during retailer pre-show`() {
        val promotionalEvent = testSetupHelper.createPromotionalEvent()
        clock.setNow(promotionalEvent.retailerPreShowLaunchTime!!.getDateTime())

        val component = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.ALL_BRANDS)
            .getComponentByName("category_page__visual_navigation")

        assertThat(component).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `all_brands page hides the visual navigation carousel during standard showtime`() {
        val now = clock.currentDateTime()
        testSetupHelper.createPromotionalEvent(
            startAt = now.minusHours(1),
            endAt = now.plusDays(2),
        )

        val component = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.ALL_BRANDS)
            .getComponentByName("category_page__visual_navigation")

        assertThat(component).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `gifts C2 page assigns the gifts hub setting once through the layout pipeline`() {
        val assignedSettings = retailerUser.getBrowsePageViewLayout(CategoryPathIdentifiers.EVERGREEN_GIFT_FOR_HER)
            .getComponents()
            .flatMap { component -> component.onView }
            .mapNotNull { action -> action.assignSetting?.settingName }

        assertThat(assignedSettings).containsExactly(GIFTS_HUB_PRODUCT_SEARCH_RPC_261118.name)
    }

    private fun insertTrendingC2s() {
        val rankedC2s = listOf("home_living|bedding", "home_living|bath", "home_living|garden_outdoor")
        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC2sByC1DynamoBackendDataProvider,
            keyToValue = mapOf(
                RetailerCategoryKey(
                    retailerToken = retailerUser.token.id,
                    categoryPage = CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER,
                ) to rankedC2s,
            ),
        )
    }

    private fun RetailerUserTester.getBrowsePageViewLayout(
        pathIdentifier: String,
        isMobileApp: Boolean = false,
    ): ViewLayout {
        val runRequest: () -> ViewLayout = {
            this@getBrowsePageViewLayout.inSession {
                layoutBrowseAndCategoryPageAction.browsePage(
                    navigationPath = pathIdentifier,
                    filterKeys = listOf(),
                )
            }
        }
        return if (isMobileApp) {
            actionScopedRequestInformationProvider.asMobileClient(block = runRequest)
        } else {
            actionScopedRequestInformationProvider.asWebBrowser(block = runRequest)
        }
    }

    private fun createCoreRetailerVisualNavigationTestNodes() {
        val visualNavigationNodes = NavigationTreeTestFixtures.getBestsellersNavigationNodes()
            .filterNot { navigationNode ->
                navigationNode.node.pathIdentifier in setOf(
                    "bestsellers|apparel",
                    "bestsellers|apparel|womens_apparel",
                    "bestsellers|apparel|mens_apparel",
                    "bestsellers|food_drink",
                    "bestsellers|food_drink|beverages",
                    "bestsellers|home_living",
                    "bestsellers|home_living|bedding",
                    "bestsellers|pets",
                    "bestsellers|pets|dogs",
                )
            } + listOf(
            NavigationNode(
                node = NavigationTreeNode(
                    displayName = "Home & Living",
                    pathIdentifier = "bestsellers|home_living",
                    nodeContentType = PRODUCT,
                    filters = listOf(),
                    layoutOrder = 1201,
                ),
                parentNavigationPathId = "bestsellers",
                backingCategoryPathIds = setOf("home_living"),
            ),
        )

        testSetupHelper.createNavigationTreeNodes(visualNavigationNodes)
    }

    private fun createAllBrandsVisualNavigationTestNode() {
        testSetupHelper.createNavigationTreeNodes(
            listOf(
                NavigationNode(
                    node = NavigationTreeNode(
                        displayName = "Home & Living",
                        pathIdentifier = "all_brands|home_living",
                        nodeContentType = PRODUCT,
                        filters = listOf(),
                        layoutOrder = 1,
                    ),
                    parentNavigationPathId = CategoryPathIdentifiers.ALL_BRANDS,
                    backingCategoryPathIds = setOf("home_living"),
                ),
            ),
        )
    }
}
