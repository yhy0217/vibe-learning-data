package com.faire.layout.actions.logged_out

import com.faire.category.CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.CategoryPageLayoutRequest.PageType.NORMAL_CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Type.MARKETING_BANNER
import com.faire.scenario.TestScenarioRunner
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val HOME_LIVING_REQUEST = CategoryPageLayoutRequest(
    pathIdentifier = HOME_LIVING_PATH_IDENTIFIER,
    pageType = NORMAL_CATEGORY_PAGE,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryPageLayoutTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var anonymousUserTester: AnonymousUserTester

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        anonymousUserTester = anonymousUserTesterFactory.create()
    }

    @Test
    fun `returns empty layout when cache is cold`() {
        val response = anonymousUserTester.getCategoryPageLayout(HOME_LIVING_REQUEST)

        with(response) {
            assertThat(requestId).isNotBlank()
            assertThat(layoutElements).isEmpty()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `returns layout elements after global generation`() {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val response = anonymousUserTester.getCategoryPageLayout(HOME_LIVING_REQUEST)

        assertThat(response.requestId).isNotBlank()
        val heroBanner = response.layoutElements.single {
            it.onClickEventName == OnClickEventNames.LOGGED_OUT_CATEGORY_PAGE_HERO_BANNER
        }
        assertThat(heroBanner.type).isEqualTo(MARKETING_BANNER)
    }
}
