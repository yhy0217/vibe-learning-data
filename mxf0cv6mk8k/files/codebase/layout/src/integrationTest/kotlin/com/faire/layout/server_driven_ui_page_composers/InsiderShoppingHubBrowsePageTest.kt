package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryNames
import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.category.CategoryUrlIds
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.retailers.insider.InsiderCoreSetting.AVAILABLE_MEMBERSHIP_OPTIONS
import com.faire.retailers.insider.MembershipEligibility
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class InsiderShoppingHubBrowsePageTest {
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
    private lateinit var membershipUtils: MembershipTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailerUser = retailerUserTesterFactory.create()
        categoryTreeTestHelper.setupBrowseHubNodes()

        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_COMMUNITY_COMPONENT_261001, false)
        settingsMutator.writeSingleValue(
            setting = AVAILABLE_MEMBERSHIP_OPTIONS,
            value = membershipUtils.allMembershipsByName,
        )

        membershipUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V4_LOW)

        setupInsiderFreeShippingCategory()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `insider free shipping FPS filter bar has no title`() {
        val viewLayout = getBrowsePageViewLayoutByPlacement(
            placement = ViewLayoutPlacement.FPS,
            navigationPath = INSIDER_FREE_SHIPPING,
        )

        val filterBarTitle = viewLayout.content
            .single { it.filterablePaginatedSection != null }
            .filterablePaginatedSection!!
            .filterBarConfiguration!!
            .title

        assertThat(filterBarTitle).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `insider free shipping TOP section shows page title header`() {
        val viewLayout = getBrowsePageViewLayoutByPlacement(
            placement = ViewLayoutPlacement.TOP,
            navigationPath = CategoryUrlIds.C1_INSIDER_PAGE,
        )

        val components = viewLayout.getComponents()
        val headerComponents = components.filter { it.headerComponent != null }
        assertThat(headerComponents).anyMatch {
            it.headerComponent?.title?.text == CategoryNames.INSIDER_FREE_SHIPPING
        }
    }

    private fun getBrowsePageViewLayoutByPlacement(
        placement: ViewLayoutPlacement,
        navigationPath: String,
    ): ViewLayout {
        return actionScopedRequestInformationProvider.asWebBrowser {
            retailerUser.inSession {
                layoutBrowseAndCategoryPageAction.browsePageByPlacement(
                    navigationPath = navigationPath,
                    placement = placement,
                    filterKeys = listOf(),
                    version = null,
                )
            }
        }
    }

    private fun setupInsiderFreeShippingCategory() {
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = INSIDER_FREE_SHIPPING,
            urlId = CategoryUrlIds.C1_INSIDER_PAGE,
            englishDisplayName = CategoryNames.INSIDER_FREE_SHIPPING,
        )
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.BRAND,
            pathIdentifier = INSIDER_FREE_SHIPPING,
            urlId = CategoryUrlIds.C1_INSIDER_PAGE,
            displayName = CategoryNames.INSIDER_FREE_SHIPPING,
            filters = setOf(),
        )
    }
}
