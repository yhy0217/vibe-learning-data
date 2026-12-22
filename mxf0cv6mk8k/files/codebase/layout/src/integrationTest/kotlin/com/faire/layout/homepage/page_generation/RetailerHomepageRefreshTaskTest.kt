package com.faire.layout.homepage.page_generation

import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.actions.GeneratePageLayoutV3Action
import com.faire.layout.generation.HomepageLayoutCalculatorInactiveJob
import com.faire.layout.generation.PriorityLayoutCalculatorV2Job
import com.faire.layout.persistence.DbLayoutElementRefreshV2
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.GenerateLayoutElementRequest
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRIMARY_REGION = "us-east-1"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RetailerHomepageRefreshTaskTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var task: RetailerHomepageRefreshTask

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var generatePageLayoutAction: GeneratePageLayoutV3Action

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `homepage elements are updated if retailer has stale refresh records`() {
        val retailer = retailerUserTesterFactory.create()
        transactor.callPrimary { session ->
            DbLayoutElementRefreshV2.updateOrCreate(
                session = session,
                identifier = retailer.token.id,
                displayPage = HOMEPAGE,
                region = PRIMARY_REGION,
                lastRefresh = clock.currentDateTime().minusDays(25),
            )
        }

        task.doWork()
        jobPublisher.processJobOfType<RetailerHomepageRefreshJob>()
        jobPublisher.processDelayedJobs()

        assertThat(jobPublisher.publishedJobsCount<HomepageLayoutCalculatorInactiveJob>()).isGreaterThan(0)
    }

    @Test
    fun `homepage is updated when generatePageLayout is called`() {
        val retailer = retailerUserTesterFactory.create()

        generatePageLayoutAction.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = retailer.token.id,
                displayPage = HOMEPAGE,
                updateInApi = false,
            ),
        )

        val job = jobPublisher.mostRecentPublishedJob<PriorityLayoutCalculatorV2Job>()
        assertThat(job.identifier).isEqualTo(retailer.token.id)
        assertThat(job.displayPage).isEqualTo(HOMEPAGE)
    }

    @Test
    fun `job is published when updateInApi is false generatePageLayout except for digest page`() {
        val retailer = retailerUserTesterFactory.create()

        generatePageLayoutAction.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = retailer.token.id,
                displayPage = HOMEPAGE,
                updateInApi = false,
            ),
        )
        assertThat(jobPublisher.publishedJobsCount<PriorityLayoutCalculatorV2Job>()).isEqualTo(1)
    }

    @Test
    fun `seedmap has locale key for job`() {
        val retailer = retailerUserTesterFactory.create(language = Language.SPA)
        testSetupHelper.createUser(
            retailerToken = retailer.token,
            userToken = retailer.getBasicUser().token!!.toToken<USER>(),
            localeKey = LocaleKey.SPANISH,
        )

        generatePageLayoutAction.generatePageLayout(
            GenerateLayoutElementRequest(
                identifier = retailer.token.id,
                displayPage = HOMEPAGE,
                updateInApi = false,
            ),
        )

        val job = jobPublisher.mostRecentPublishedJob<PriorityLayoutCalculatorV2Job>()
        assertThat(job.localeKey).isNotNull()
    }

    @Test
    fun `layout element refresh records will be created for retailers during signup`() {
        val retailer = retailerUserTesterFactory.create()

        val homepageRefreshTime = transactor.callReplicaReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, retailer.token.id, HOMEPAGE, PRIMARY_REGION)?.lastRefresh
        }
        val categoryPageRefreshTime = transactor.callReplicaReadOnly { session ->
            DbLayoutElementRefreshV2.get(session, retailer.token.id, CATEGORY_PAGE, PRIMARY_REGION)?.lastRefresh
        }

        assertThat(homepageRefreshTime).isNull()
        assertThat(categoryPageRefreshTime).isNull()
    }
}
