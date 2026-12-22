package com.faire.catalogs.pricing_parity.enforcement
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.OUTREACH
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.PRODUCTS_DOWNRANKED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.RECURRING_REMINDER
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.REMINDER_FIRST
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstEventParameters
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.comms_planner.braze.eventsender.CompileAndSendToBrazeJob
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.buildUsaPrice
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.updateAllOptionPrices
import com.faire.proto.data.FaireMoney
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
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
internal class SendMsrpEnforcementEmailJobHandlerIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: SendMsrpEnforcementEmailJobHandler

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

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
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    private lateinit var brand: BrandEvent
    private lateinit var scenario: BrandWithProductTestScenario

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS, 2L)
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, 14L)
        settingsMutator.writeSingleValue(MSRP_RECURRING_REMINDER_ENABLED, true)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        scenario = testScenarioRunner.setup(testScenarioFactory)
        brand = scenario.brand
    }

    @Test
    fun `handle outreach enqueues Braze job, stamps resolution due date, and stamps the send`() {
        val egregiousProductToken = createEgregiousPendingIssue()
        createEgregiousPendingIssue(productToken = egregiousProductToken)
        val nonEgregiousProductToken = createNonEgregiousPendingIssue()
        createNonEgregiousPendingIssue(productToken = nonEgregiousProductToken)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.DONE)

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_ENFORCEMENT_OUTREACH)
        assertThat(job.brandToken).isEqualTo(brand.token)

        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementOutreachEventParameters::class.java)
        assertThat(params.brandToken).isEqualTo(brand.token)
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(1L)
        assertThat(params.nonEgregiousPendingIssuesCount).isEqualTo(1L)
        assertThat(params.source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
        // ready_for_actions_at was stamped to now, so the resolution deadline is now + 14 days.
        assertThat(params.resolutionDueAt).isEqualTo(clock.currentDateTime().plusDays(14).millis)

        assertThat(msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.ENFORCEMENT_OUTREACH))
            .isNotNull()
    }

    @Test
    fun `handle skips when the outreach send is already recorded within the cap`() {
        createEgregiousPendingIssue()
        // Simulate a prior outreach send already recorded within the cap window.
        msrpEmailSendTrackingService.stampSend(brand.token, MsrpEmailType.ENFORCEMENT_OUTREACH, clock.currentDateTime())

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).isEmpty()
    }

    @Test
    fun `re-running after a send is recorded is idempotent - no duplicate Braze job`() {
        createEgregiousPendingIssue()

        // First run (e.g. the 09:00 daily run) sends and stamps the send.
        assertThat(handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH)).state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).hasSize(1)

        jobPublisher.clearAllJobs()

        // A later retry run (e.g. 10:00 / 11:00) must skip — no second email is enqueued.
        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).isEmpty()
    }

    @Test
    fun `handle first reminder enqueues the reminder Braze job and stamps the send`() {
        // Reminders do not stamp; they read the ready_for_actions_at that outreach set 7 days earlier.
        val readyForActionsAt = clock.currentDateTime().minusDays(7)
        createEgregiousPendingIssue(readyForActionsAt = readyForActionsAt)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        assertThat(result.state).isEqualTo(RunState.DONE)

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_ENFORCEMENT_REMINDER_FIRST)
        assertThat(job.brandToken).isEqualTo(brand.token)

        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementReminderFirstEventParameters::class.java)
        assertThat(params.brandToken).isEqualTo(brand.token)
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(1L)
        assertThat(params.reopenedIssuesCount).isEqualTo(0L)
        assertThat(params.source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
        assertThat(params.resolutionDueAt).isEqualTo(readyForActionsAt.plusDays(14).millis)

        assertThat(msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST))
            .isNotNull()
    }

    @Test
    fun `handle first reminder carries the open MSRP cycle's stored deadline as the resolution due date`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(7)
        val storedDeadline = clock.currentDateTime().plusDays(14)
        createEgregiousPendingIssue(readyForActionsAt = readyForActionsAt)
        cycleTestHelper.createOpenMsrpCycle(brand.token, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)

        handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        assertThat(reminderFirstEventParameters().resolutionDueAt).isEqualTo(storedDeadline.millis)
    }

    @Test
    fun `handle first reminder never carries a stored deadline earlier than the issue's own window`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(2)
        createEgregiousPendingIssue(readyForActionsAt = readyForActionsAt)
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brand.token,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )

        handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        assertThat(reminderFirstEventParameters().resolutionDueAt).isEqualTo(readyForActionsAt.plusDays(14).millis)
    }

    @Test
    fun `handle first reminder for an extended brand whose issues were captured before the lookback sends`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val storedDeadline = clock.currentDateTime().plusDays(4)
        createEgregiousPendingIssue(
            readyForActionsAt = readyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(brand.token, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        assertThat(result.state).isEqualTo(RunState.DONE)
        val params = reminderFirstEventParameters()
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(1L)
        assertThat(params.resolutionDueAt).isEqualTo(storedDeadline.millis)
    }

    @Test
    fun `handle first reminder carries the Amazon source of an extended brand's issues captured before the lookback`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        createEgregiousPendingIssue(
            readyForActionsAt = readyForActionsAt,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brand.token,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().plusDays(4),
        )

        handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        assertThat(reminderFirstEventParameters().source).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
    }

    @Test
    fun `handle products downranked for an extended brand whose issues were captured before the lookback sends`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(22)
        val storedDeadline = clock.currentDateTime().minusHours(1)
        createEgregiousPendingIssue(
            readyForActionsAt = readyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(brand.token, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, PRODUCTS_DOWNRANKED))

        assertThat(result.state).isEqualTo(RunState.DONE)
        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementProductsDownrankedEventParameters::class.java)
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(1L)
        assertThat(params.resolutionDueAt).isEqualTo(storedDeadline.millis)
    }

    @Test
    fun `handle first reminder skips a brand with a stored deadline but no stamped pending issue`() {
        createEgregiousPendingIssue(readyForActionsAt = null)
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brand.token,
            windowStart = clock.currentDateTime().minusDays(7),
            actionDeadlineAt = clock.currentDateTime().plusDays(14),
        )

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `handle first reminder counts the products the brand had already brought into conformance once`() {
        val readyForActionsAt = clock.currentDateTime().minusDays(7)
        createEgregiousPendingIssue(readyForActionsAt = readyForActionsAt)
        createReopenedScenarioProductIssue(readyForActionsAt)

        handler.handle(SendMsrpEnforcementEmailJob(brand.token, REMINDER_FIRST))

        val params = reminderFirstEventParameters()
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(2L)
        assertThat(params.reopenedIssuesCount).isEqualTo(1L)
    }

    @Test
    fun `handle products downranked enqueues the downranked Braze job and stamps the send`() {
        // Downranked email does not stamp; it reads the ready_for_actions_at that outreach set 14 days earlier.
        val readyForActionsAt = clock.currentDateTime().minusDays(14)
        createEgregiousPendingIssue(readyForActionsAt = readyForActionsAt)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, PRODUCTS_DOWNRANKED))

        assertThat(result.state).isEqualTo(RunState.DONE)

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_ENFORCEMENT_PRODUCTS_DOWNRANKED)
        assertThat(job.brandToken).isEqualTo(brand.token)

        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementProductsDownrankedEventParameters::class.java)
        assertThat(params.brandToken).isEqualTo(brand.token)
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(1L)
        assertThat(params.source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
        assertThat(params.resolutionDueAt).isEqualTo(readyForActionsAt.plusDays(14).millis)

        assertThat(
            msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED),
        ).isNotNull()
    }

    @Test
    fun `handle recurring reminder enqueues the recurring Braze job with the affected count and stamps the send`() {
        // A single product still past its deadline as of now, so it is downrank-eligible and counted.
        createEgregiousPendingIssue(readyForActionsAt = clock.currentDateTime().minusDays(20))

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.DONE)

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_ENFORCEMENT_RECURRING_REMINDER)
        assertThat(job.brandToken).isEqualTo(brand.token)

        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementRecurringReminderEventParameters::class.java)
        assertThat(params.brandToken).isEqualTo(brand.token)
        assertThat(params.affectedProductCount).isEqualTo(1L)

        assertThat(
            msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER),
        ).isNotNull()
    }

    @Test
    fun `handle recurring reminder skips when no products are downranked at send time`() {
        // Product is not yet past the deadline, so nothing is downrank-eligible: the send-time re-check suppresses it.
        createEgregiousPendingIssue(readyForActionsAt = clock.currentDateTime().minusDays(5))

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>()).isEmpty()
        assertThat(
            msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER),
        ).isNull()
    }

    @Test
    fun `outreach payload includes Amazon rows in counts and due date`() {
        createEgregiousPendingIssue(
            readyForActionsAt = clock.currentDateTime().minusDays(20),
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )
        createEgregiousPendingIssue(
            readyForActionsAt = clock.currentDateTime().minusDays(5),
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
        createNonEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.AMAZON)
        createNonEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.DONE)
        val params = outreachEventParameters()
        assertThat(params.egregiousPendingIssuesCount).isEqualTo(2L)
        assertThat(params.nonEgregiousPendingIssuesCount).isEqualTo(2L)
        assertThat(params.resolutionDueAt).isEqualTo(clock.currentDateTime().minusDays(20).plusDays(14).millis)
    }

    @Test
    fun `outreach stamps Amazon egregious rows`() {
        createEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.AMAZON)
        createEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(readyForActionsAtMillisBySource(ProductUniverseProductOptionPriceSource.AMAZON))
            .containsExactly(clock.currentTimeMillis())
        assertThat(readyForActionsAtMillisBySource(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE))
            .containsExactly(clock.currentTimeMillis())
    }

    @Test
    fun `handle outreach carries the Amazon source when all pending issues are Amazon`() {
        createEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.AMAZON)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.DONE)

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementOutreachEventParameters::class.java)
        assertThat(params.source).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
    }

    @Test
    fun `handle outreach falls back to brand website when pending issues have mixed sources`() {
        createEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.AMAZON)
        createEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.DONE)
        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        val params = gson.fromJson(job.eventParametersJson, MsrpEnforcementOutreachEventParameters::class.java)
        assertThat(params.source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
    }

    @Test
    fun `handle outreach stamps the deadline of a cycle opened before outreach and moves its block there`() {
        val windowStart = clock.currentDateTime().minusHours(1)
        val blockExpiresAt = windowStart.plusDays(14)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brand.token,
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            cooldownBlockExpiresAt = blockExpiresAt,
        )
        transactor.callPrimary { session -> cooldownService.blockForOpenCycle(session, brand.token, blockExpiresAt) }
        createEgregiousPendingIssue()

        handler.handle(SendMsrpEnforcementEmailJob(brand.token, OUTREACH))

        val actionDeadlineAt = clock.currentDateTime().plusDays(14)
        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isEqualTo(actionDeadlineAt)
        assertThat(cycleTestHelper.findCooldownBlockExpiresAt(cycleToken)).isEqualTo(actionDeadlineAt)
        assertThat(cooldownService.getCooldowns(brand.token).cooldownExpirations)
            .isEqualTo(PricingProgram.entries.associateWith { actionDeadlineAt })
    }

    private fun createEgregiousPendingIssue(
        readyForActionsAt: DateTime? = null,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        capturedAt: DateTime = clock.currentDateTime().minusDays(1),
    ): Token<PRODUCT> = createPendingIssue(
        isEgregious = true,
        readyForActionsAt = readyForActionsAt,
        productToken = productToken,
        productOptionToken = productOptionToken,
        source = source,
        capturedAt = capturedAt,
    )

    private fun createNonEgregiousPendingIssue(
        productToken: Token<PRODUCT> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ): Token<PRODUCT> = createPendingIssue(
        isEgregious = false,
        readyForActionsAt = null,
        productToken = productToken,
        source = source,
    )

    private fun createPendingIssue(
        isEgregious: Boolean,
        readyForActionsAt: DateTime?,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource,
        capturedAt: DateTime = clock.currentDateTime().minusDays(1),
    ): Token<PRODUCT> {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = source,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = isEgregious,
                readyForActionsAt = readyForActionsAt,
            )
        }
        return productToken
    }

    private fun outreachEventParameters(): MsrpEnforcementOutreachEventParameters {
        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        return gson.fromJson(job.eventParametersJson, MsrpEnforcementOutreachEventParameters::class.java)
    }

    private fun reminderFirstEventParameters(): MsrpEnforcementReminderFirstEventParameters {
        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        return gson.fromJson(job.eventParametersJson, MsrpEnforcementReminderFirstEventParameters::class.java)
    }

    private fun createReopenedScenarioProductIssue(readyForActionsAt: DateTime) {
        createEgregiousPendingIssue(
            readyForActionsAt = readyForActionsAt,
            productToken = scenario.productToken,
            productOptionToken = scenario.product.options.single().token!!.toToken(),
        )
        val productWithConformingPrice = scenario.brandUser.updateProduct(
            scenario.product.updateAllOptionPrices(
                buildUsaPrice(wholesalePriceMinor = 500L, retailPriceMinor = 1000L),
            ),
        ).product!!
        scenario.brandUser.updateProduct(
            productWithConformingPrice.updateAllOptionPrices(
                buildUsaPrice(wholesalePriceMinor = 1000L, retailPriceMinor = 2000L),
            ),
        )
    }

    private fun readyForActionsAtMillisBySource(
        source: ProductUniverseProductOptionPriceSource,
    ): List<Long?> = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, brand.token)
            addEq(prices.source, source)
        }.list().map { it.readyForActionsAt?.millis }
    }
}
