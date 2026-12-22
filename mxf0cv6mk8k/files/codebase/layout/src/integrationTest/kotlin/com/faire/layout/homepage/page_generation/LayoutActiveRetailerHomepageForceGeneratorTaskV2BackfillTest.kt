package com.faire.layout.homepage.page_generation

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.generation.HomepageLayoutCalculatorBackfillJob
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.languages.Language
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class LayoutActiveRetailerHomepageForceGeneratorTaskV2BackfillTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var otherRetailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        val spanishUser = retailerUserTesterFactory.create(language = Language.SPA)
        testSetupHelper.createUser(
            retailerToken = spanishUser.token,
            userToken = spanishUser.getBasicUser().token!!.toToken<USER>(),
            localeKey = LocaleKey.SPANISH,
        )
        otherRetailerToken = retailerUserTesterFactory.create().token
    }

    @Test
    fun `dry run does not publish anything`() {
        backfila.runBackfill<LayoutActiveRetailerHomepageForceGeneratorTaskV2, _>(
            dryRun = true,
            params = HomepageForceGeneratorParameters(),
        )

        assertThat(jobPublisher.publishedJobsCount<HomepageLayoutCalculatorBackfillJob>()).isEqualTo(0)
    }

    @Test
    fun `backfill publishes job for all retailers`() {
        backfila.runBackfill<LayoutActiveRetailerHomepageForceGeneratorTaskV2, _>(
            dryRun = false,
            params = HomepageForceGeneratorParameters(),
        )

        assertThat(jobPublisher.publishedJobsCount<HomepageLayoutCalculatorBackfillJob>()).isEqualTo(2)
    }

    @Test
    fun `locale key is included in seedmap for retailers with a locale`() {
        backfila.runBackfill<LayoutActiveRetailerHomepageForceGeneratorTaskV2, _>(
            dryRun = false,
            params = HomepageForceGeneratorParameters(),
        )

        val jobs = jobPublisher.takePublishedJobs<HomepageLayoutCalculatorBackfillJob>()
        assertThat(jobs).hasSize(2)
        assertThat(jobs.count { it.localeKey == LocaleKey.SPANISH }).isEqualTo(1)
    }

    @Test
    fun `backfill forwards recommenders to published job`() {
        val recommenders = "RecommenderA,RecommenderB"

        backfila.runBackfill<LayoutActiveRetailerHomepageForceGeneratorTaskV2, _>(
            dryRun = false,
            params = HomepageForceGeneratorParameters(recommenders = recommenders),
        )

        val jobs = jobPublisher.takePublishedJobs<HomepageLayoutCalculatorBackfillJob>()
        assertThat(jobs).hasSize(2)
        assertThat(jobs.map { it.recommenderClassesToUpdate }).containsOnly(recommenders)
    }

    @Test
    fun `backfill publishes job only for the requested retailerTokens`() {
        backfila.runBackfill<LayoutActiveRetailerHomepageForceGeneratorTaskV2, _>(
            dryRun = false,
            params = HomepageForceGeneratorParameters(retailerTokens = otherRetailerToken.id),
        )

        val jobs = jobPublisher.takePublishedJobs<HomepageLayoutCalculatorBackfillJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().identifier).isEqualTo(otherRetailerToken.id)
    }
}
