package com.faire.catalogs.pricing_parity.enforcement
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpAppealDecisionEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealAcceptedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealRejectedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementAppealDecisionEligibilityTask
import com.faire.catalogs.pricing_parity.msrp_appeals.MsrpAppealsTestFixtures
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.comms_planner.braze.eventsender.CompileAndSendToBrazeJob
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.vendor.braze.BrazeEventName
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SendMsrpAppealDecisionEmailJobHandlerIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: MsrpEnforcementAppealDecisionEligibilityTask

    @Inject
    private lateinit var handler: SendMsrpAppealDecisionEmailJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var msrpAppealsTestFixtures: MsrpAppealsTestFixtures

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var gson: Gson

    private lateinit var brand: BrandEvent
    private lateinit var appealTokens: List<Token<MSRP_REVIEW_AUDIT_APPEAL>>

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(MSRP_APPEAL_DECISION_EMAIL_LOOKBACK_DAYS, 1L)
        brand = testScenarioRunner.setup(testScenarioFactory).brand
        appealTokens = listOf()
    }

    @Test
    fun `task fans out a job and handler sends rejected email when batch is mixed`() {
        appealTokens = seedDecidedAppeals()
        createEgregiousPendingIssue(readyForActionsAt = clock.currentDateTime().minusDays(7))

        task.doWork()

        val publishedJob = jobPublisher.takePublishedJobs<SendMsrpAppealDecisionEmailJob>().single()
        assertThat(publishedJob.brandToken).isEqualTo(brand.token)

        val result = handler.handle(publishedJob)
        assertThat(result.state).isEqualTo(RunState.DONE)

        val brazeJobs = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()
        assertThat(brazeJobs.map { it.eventName }).containsExactly(
            BrazeEventName.MSRP_ENFORCEMENT_APPEAL_REJECTED,
        )

        val rejectedParams = gson.fromJson(
            brazeJobs.single().eventParametersJson,
            MsrpEnforcementAppealRejectedEventParameters::class.java,
        )
        assertThat(rejectedParams.source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)

        transactor.callPrimaryReadOnly { session ->
            for (appealToken in appealTokens) {
                val dbAppeal = MsrpViolationAppealQueries.findByToken(session, appealToken)
                assertThat(dbAppeal.decisionEmailSentAt).isNotNull()
            }
        }
    }

    @Test
    fun `handler sends appeal decision email when an appeal has Amazon and brand website issues`() {
        seedDecidedAppeal(
            brandToken = brand.token,
            priceTokens = listOf(
                createIssue(
                    brandToken = brand.token,
                    source = ProductUniverseProductOptionPriceSource.AMAZON,
                    status = ProductUniverseProductOptionPriceStatus.REJECTED,
                ),
                createIssue(
                    brandToken = brand.token,
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    status = ProductUniverseProductOptionPriceStatus.REJECTED,
                ),
            ),
            decision = CatalogMsrpAppealDecision.APPROVED,
            reasons = listOf(CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE),
            decidedAt = clock.currentDateTime().minusHours(12),
        )

        val result = handler.handle(SendMsrpAppealDecisionEmailJob(brand.token))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().map { it.eventName })
            .containsExactly(BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED)
    }

    @Test
    fun `handler sends only rejected email when multiple appeals are decided with mixed outcomes`() {
        appealTokens = seedDecidedAppeals(
            approvedCount = 2,
            rejectedCount = 2,
        )
        createEgregiousPendingIssue(readyForActionsAt = clock.currentDateTime().minusDays(7))

        task.doWork()
        val result = handler.handle(jobPublisher.takePublishedJobs<SendMsrpAppealDecisionEmailJob>().single())
        assertThat(result.state).isEqualTo(RunState.DONE)

        val brazeJobs = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()
        assertThat(brazeJobs.map { it.eventName }).containsExactly(
            BrazeEventName.MSRP_ENFORCEMENT_APPEAL_REJECTED,
        )

        transactor.callPrimaryReadOnly { session ->
            for (appealToken in appealTokens) {
                val dbAppeal = MsrpViolationAppealQueries.findByToken(session, appealToken)
                assertThat(dbAppeal.decisionEmailSentAt).isNotNull()
            }
        }
    }

    @Test
    fun `handler sends one accepted email when all decided appeals are approved`() {
        appealTokens = seedDecidedAppeals(
            approvedCount = 2,
            rejectedCount = 0,
        )

        task.doWork()
        val result = handler.handle(jobPublisher.takePublishedJobs<SendMsrpAppealDecisionEmailJob>().single())
        assertThat(result.state).isEqualTo(RunState.DONE)

        val brazeJobs = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()
        assertThat(brazeJobs.map { it.eventName }).containsExactly(
            BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED,
        )

        val acceptedParams = gson.fromJson(
            brazeJobs.single().eventParametersJson,
            MsrpEnforcementAppealAcceptedEventParameters::class.java,
        )
        assertThat(acceptedParams.wasFlaggedByMistake).isTrue()

        transactor.callPrimaryReadOnly { session ->
            for (appealToken in appealTokens) {
                val dbAppeal = MsrpViolationAppealQueries.findByToken(session, appealToken)
                assertThat(dbAppeal.decisionEmailSentAt).isNotNull()
            }
        }
    }

    @Test
    fun `handler sends no email when brand resolved all appeal issues themselves`() {
        val decidedAt = clock.currentDateTime().minusHours(12)
        appealTokens = listOf(
            seedDecidedAppeal(
                brandToken = brand.token,
                priceTokens = listOf(
                    createIssue(
                        brandToken = brand.token,
                        source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                        status = ProductUniverseProductOptionPriceStatus.RESOLVED,
                    ),
                    createIssue(
                        brandToken = brand.token,
                        source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                        status = ProductUniverseProductOptionPriceStatus.INVALID,
                    ),
                ),
                decision = CatalogMsrpAppealDecision.REJECTED,
                reasons = listOf(CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE),
                decidedAt = decidedAt,
            ),
        )

        task.doWork()
        val result = handler.handle(jobPublisher.takePublishedJobs<SendMsrpAppealDecisionEmailJob>().single())
        assertThat(result.state).isEqualTo(RunState.DONE)

        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).isEmpty()
        transactor.callPrimaryReadOnly { session ->
            for (appealToken in appealTokens) {
                assertThat(MsrpViolationAppealQueries.findByToken(session, appealToken).decisionEmailSentAt)
                    .isNotNull()
            }
        }
    }

    @Test
    fun `second run does not send duplicate appeal decision emails`() {
        appealTokens = seedDecidedAppeals()
        createEgregiousPendingIssue(readyForActionsAt = clock.currentDateTime().minusDays(7))

        task.doWork()
        handler.handle(jobPublisher.takePublishedJobs<SendMsrpAppealDecisionEmailJob>().single())
        jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()

        jobPublisher.clearAllJobs()
        task.doWork()

        assertThat(jobPublisher.takePublishedJobs<SendMsrpAppealDecisionEmailJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).isEmpty()
    }

    private fun seedDecidedAppeals(
        approvedCount: Int = 1,
        rejectedCount: Int = 1,
    ): List<Token<MSRP_REVIEW_AUDIT_APPEAL>> {
        val decidedAt = clock.currentDateTime().minusHours(12)
        val approvedAppealTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brand.token,
            count = approvedCount,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        ).map { priceToken ->
            seedDecidedAppeal(
                brandToken = brand.token,
                priceTokens = listOf(priceToken),
                decision = CatalogMsrpAppealDecision.APPROVED,
                reasons = listOf(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
                decidedAt = decidedAt,
            )
        }
        val rejectedAppealTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brand.token,
            count = rejectedCount,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).map { priceToken ->
            seedDecidedAppeal(
                brandToken = brand.token,
                priceTokens = listOf(priceToken),
                decision = CatalogMsrpAppealDecision.REJECTED,
                reasons = listOf(CatalogMispricingResolutionReason.DONT_WANT_MSRP_TO_MATCH_WEBSITE),
                decidedAt = decidedAt,
            )
        }
        return approvedAppealTokens + rejectedAppealTokens
    }

    private fun seedDecidedAppeal(
        brandToken: Token<BRAND>,
        priceTokens: List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        decision: CatalogMsrpAppealDecision,
        reasons: List<CatalogMispricingResolutionReason>,
        decidedAt: DateTime,
    ): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = priceTokens,
            reasons = reasons,
        )
        return transactor.callPrimary { session ->
            val dbAppeal = MsrpViolationAppealQueries.findByToken(session, appealToken)
            dbAppeal.decision = decision
            dbAppeal.decidedAt = decidedAt
            dbAppeal.decidedByUserToken = Token.generate<USER>()
            session.update(dbAppeal)
            appealToken
        }
    }

    private fun createIssue(
        brandToken: Token<BRAND>,
        source: ProductUniverseProductOptionPriceSource,
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean = true,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime().minusDays(1),
            status = status,
            source = source,
            isEgregious = isEgregious,
        ).single()
    }

    private fun createEgregiousPendingIssue(
        readyForActionsAt: DateTime? = null,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ) {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            capturedAt = clock.currentDateTime().minusDays(1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            source = source,
        )
    }
}
