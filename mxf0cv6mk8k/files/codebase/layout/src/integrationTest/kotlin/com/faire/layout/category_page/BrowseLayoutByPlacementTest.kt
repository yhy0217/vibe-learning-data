package com.faire.layout.category_page

import com.faire.app.AppHeaders.APP_OS_ANDROID
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.category.NavigationTreeTestFixtures.NavigationTreeBranch
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CatNavLayoutSetting.SCROLL_AWAY_FILTER_BAR_MOBILE_261201
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getFilterBarMode
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * These tests are ported from monolith's BrowseLayoutByPlacementTest.
 *
 * The test function names here match the ones in monolith so we can track what test coverage is ported.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class BrowseLayoutByPlacementTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var categoryTreeTestHelper: LayoutCategoryTreeTestHelper

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailer = retailerUserTesterFactory.create()
        categoryTreeTestHelper.setupBrowseHubNodes()
        createNavigationTreeBranch(
            NavigationTreeBranch(
                nodes = NavigationTreeTestFixtures.getBestsellersNavigationNodes() + listOf(
                    NavigationNode(
                        node = NavigationTreeNode(
                            displayName = "Women",
                            pathIdentifier = "bestsellers|women",
                            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                            filters = listOf(),
                            layoutOrder = NavigationTreeTestFixtures.LayoutOrder.BESTSELLERS_NAVIGATION_NODES.layoutOrderNumber(),
                        ),
                        parentNavigationPathId = "bestsellers",
                        backingCategoryPathIds = setOf("women"),
                    ),
                ),
                navigationCriteriaToPaths = null,
            ),
        )
        createNavigationTreeBranch(NavigationTreeTestFixtures.getShowroomBranch())
        createNavigationTreeBranch(NavigationTreeTestFixtures.getPlusSizeBranch())
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `filter section contains does not contain title and subtitle`() {
        assertFilterBarComponent("Women", listOf())
        assertFilterBarComponent("Bestsellers", listOf())
        assertFilterBarComponent("Showroom|Women", listOf())
        assertFilterBarComponent("Bestsellers|Women", listOf())
        assertFilterBarComponent("Women|New Products", listOf())
        assertFilterBarComponent(CategoryPathIdentifiers.MOTHERS_DAY_SHOP, listOf())
        assertFilterBarComponent("Plus Size|Outerwear", listOf())
        // Test base category titles
        assertFilterBarComponent("All brands", listOf())
        assertFilterBarComponent("Brand specials", listOf())

        // Test fallback to brand value filter name when single maker_value filter is applied
        assertFilterBarComponent("All brands", listOf("maker_value:hand_made"))
        assertFilterBarComponent("All brands", listOf("maker_value:eco_friendly"))

        // Test that multiple filters show maker value category names in alphabetical order as subtitle
        assertFilterBarComponent("All brands", listOf("maker_value:hand_made", "maker_value:eco_friendly"))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `seasonal hub product grid uses the category page width and page size`() {
        val section = getFilterablePaginatedSection(CategoryPathIdentifiers.MOTHERS_DAY_SHOP)

        assertThat(section.style!!.contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        assertThat(section.filterablePaginatedSection!!.pageSize()).isEqualTo(60L)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `seasonal hub product grid keeps the requested filter keys`() {
        val filterKeys = listOf("maker_value:hand_made")
        val viewLayout = retailer.getBrowsePageViewLayout(
            navigationPath = CategoryPathIdentifiers.MOTHERS_DAY_SHOP,
            filterKeys = filterKeys,
        )

        val section = viewLayout.content.single { it.filterablePaginatedSection != null }
        assertThat(section.filterablePaginatedSection!!.getSDUIFilteredComponents?.filterKeys)
            .isEqualTo(filterKeys)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `seasonal hub product grid is nudged below the iOS filter bar chrome`() {
        val section = getFilterablePaginatedSection(CategoryPathIdentifiers.MOTHERS_DAY_SHOP, appOs = APP_OS_IOS)

        assertThat(section.style!!.responsiveTopPadding).isEqualTo(
            ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.XL),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `non-seasonal hub product grid keeps its own spacing on iOS`() {
        val section = getFilterablePaginatedSection(CategoryPathIdentifiers.BROWSE_TEST_HUB, appOs = APP_OS_IOS)

        assertThat(section.style!!.responsiveTopPadding).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `seasonal hub product grid keeps its own spacing on Android`() {
        val section = getFilterablePaginatedSection(CategoryPathIdentifiers.MOTHERS_DAY_SHOP, appOs = APP_OS_ANDROID)

        assertThat(section.style!!.responsiveTopPadding).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mobile category page has SCROLL_AWAY filter bar mode when XP enabled`() {
        settingsMutator.writeSingleValue(SCROLL_AWAY_FILTER_BAR_MOBILE_261201, true)

        val section = getFilterablePaginatedSection("Women", appOs = APP_OS_ANDROID)

        assertThat(section.getFilterBarMode()).isEqualTo(FilterBarMode.SCROLL_AWAY)
    }

    private fun getFilterablePaginatedSection(navigationPath: String, appOs: String? = null): Section {
        val viewLayout = if (appOs == null) {
            retailer.getBrowsePageViewLayout(navigationPath = navigationPath, filterKeys = listOf())
        } else {
            actionScopedRequestInformationProvider.asMobileClient(appOs = appOs) {
                retailer.inSession {
                    layoutBrowseAndCategoryPageAction.browsePage(
                        navigationPath = navigationPath,
                        filterKeys = listOf(),
                    )
                }
            }
        }

        return viewLayout.content.single { it.filterablePaginatedSection != null }
    }

    private fun FilterablePaginatedSection.pageSize(): Long? =
        getSDUIFilteredComponents?.paginationData?.pageSize

    private fun assertFilterBarComponent(navigationPath: String, filterKeys: List<String>) {
        val viewLayout = retailer.getBrowsePageViewLayout(
            navigationPath = navigationPath,
            filterKeys = filterKeys,
        )

        val filterSection = viewLayout.content
            .single { it.filterablePaginatedSection != null }
            .filterablePaginatedSection!!
        assertThat(filterSection.getSDUIFilteredComponents?.enableFPSFlowLayout).isNull()

        with(filterSection.filterBarConfiguration!!) {
            assertThat(title).isNull()
            assertThat(subtitle).isNull()
        }
    }

    private fun createNavigationTreeBranch(branch: NavigationTreeBranch) {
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

    private fun RetailerUserTester.getBrowsePageViewLayout(
        navigationPath: String,
        filterKeys: List<String>,
    ): ViewLayout {
        return actionScopedRequestInformationProvider.asWebBrowser {
            this@getBrowsePageViewLayout.inSession {
                layoutBrowseAndCategoryPageAction.browsePage(
                    navigationPath = navigationPath,
                    filterKeys = filterKeys,
                )
            }
        }
    }
}
