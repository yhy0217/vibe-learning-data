package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.NavigationTreeTestFixtures.NavigationNode
import com.faire.category.navigation.NavigationTreeSetting.TRENDING_LOCAL_C2_C3_VISIBILITY_261117
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.LayoutBrowseAndCategoryPageAction
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.NavigationTreeNode
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val ASSIGNMENT_COMPONENT_NAME = "TRENDING_LOCAL_C2_C3_ASSIGNMENT"
private const val BACKING_CATEGORY = "women"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class TrendingLocalHubAssignmentLayoutTest {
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
    private lateinit var layoutBrowseAndCategoryPageAction: LayoutBrowseAndCategoryPageAction

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        retailer = retailerUserTesterFactory.create()
        testSetupHelper.createNavigationTreeNodes(
            NavigationTreeTestFixtures.getTrendingBranch().nodes + NavigationTreeTestFixtures.getLocalBranch().nodes +
                listOf(TRENDING_PRODUCTS, LOCAL_PRODUCTS).map { hub -> descendantNode(hub) },
        )
    }

    @ParameterizedTest
    @ValueSource(strings = [TRENDING_PRODUCTS, LOCAL_PRODUCTS])
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `hub C1 layout carries the no-op component that assigns the experiment setting on view`(hub: String) {
        val assignmentComponent = assignmentComponents(hub).single()

        assertThat(assignmentComponent.onView).containsExactly(
            Action(assignSetting = AssignSettingAction(settingName = TRENDING_LOCAL_C2_C3_VISIBILITY_261117.name)),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = [TRENDING_PRODUCTS, LOCAL_PRODUCTS])
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `descendant C2 layout does not carry the no-op assignment component`(hub: String) {
        assertThat(assignmentComponents("$hub|$BACKING_CATEGORY")).isEmpty()
    }

    private fun descendantNode(hub: String): NavigationNode {
        return NavigationNode(
            node = NavigationTreeNode(
                displayName = "Women",
                pathIdentifier = "$hub|$BACKING_CATEGORY",
                nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                filters = listOf(),
                layoutOrder = NavigationTreeTestFixtures.LayoutOrder.BESTSELLERS_NAVIGATION_NODES.layoutOrderNumber(),
            ),
            parentNavigationPathId = hub,
            backingCategoryPathIds = setOf(BACKING_CATEGORY),
        )
    }

    private fun assignmentComponents(navigationPath: String): List<Component> {
        val viewLayout = actionScopedRequestInformationProvider.asWebBrowser {
            retailer.inSession {
                layoutBrowseAndCategoryPageAction.browsePage(
                    navigationPath = navigationPath,
                    filterKeys = listOf(),
                )
            }
        }
        return viewLayout.getComponents().filter { it.loggingData?.componentName == ASSIGNMENT_COMPONENT_NAME }
    }
}
