package com.faire.layout.homepage

import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.homepage.mobile_specific_recommenders.SDUIHomeCategoryPillsComponentFactory
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Component
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
@MiskTest(startService = true)
internal class HomepageCategoryPillsIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createUser(
            userToken = retailerUser.getBasicUser().token!!.toToken(),
            retailerToken = retailerUser.token,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `iOS sessions in the Browse tab removal treatment get the category pills first on Home`() {
        val components = actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_IOS) {
            retailerUser.getHomepageSDUIViewLayout()
        }.getComponents()

        assertCategoryPillsFirst(components)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `web sessions do not get the category pills`() {
        val components = actionScopedRequestInformationProvider.asWebBrowser {
            retailerUser.getHomepageSDUIViewLayout()
        }.getComponents()

        assertThat(components.mapNotNull { it.homeCategoryPillsComponent }).isEmpty()
    }

    private fun assertCategoryPillsFirst(components: List<Component>) {
        with(components.first()) {
            assertThat(loggingData!!.componentName).isEqualTo(SDUIHomeCategoryPillsComponentFactory.COMPONENT_NAME)
            assertThat(homeCategoryPillsComponent!!.pills.first().identifier).isEqualTo("categories")
        }
    }
}
