package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementBrandEmailData
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailPayloadService
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.OUTREACH
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.PRODUCTS_DOWNRANKED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.RECURRING_REMINDER
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.REMINDER_FIRST
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstEventParameters
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_FRESHNESS_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult.ENQUEUED
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult.RECIPIENT_NOT_FOUND
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class SendMsrpEnforcementEmailJobHandlerTest {

    private val transactor = mockk<Transactor>()
    private val settings = mockk<Settings>()
    private val clock = mockk<Clock>()
    private val emailPayloadService = mockk<MsrpEnforcementEmailPayloadService>()
    private val mispricingIssueService = mockk<MsrpMispricingIssueService>()
    private val cycleService = mockk<BrandPricingIssuesCycleService>()
    private val outreachBrazeEventSender = mockk<MsrpEnforcementOutreachBrazeEventSender>()
    private val reminderFirstBrazeEventSender = mockk<MsrpEnforcementReminderFirstBrazeEventSender>()
    private val productsDownrankedBrazeEventSender = mockk<MsrpEnforcementProductsDownrankedBrazeEventSender>()
    private val recurringReminderBrazeEventSender = mockk<MsrpEnforcementRecurringReminderBrazeEventSender>()
    private val msrpEmailSendTrackingService = mockk<MsrpEmailSendTrackingService>()
    private val downrankEligibilityFetcher = mockk<MsrpDownrankEligibilityFetcher>()
    private val deadlineResolver = mockk<MsrpEnforcementDeadlineResolver>()
    private val session = mockk<ReadSession>()

    private val handler = SendMsrpEnforcementEmailJobHandler(
        transactor = transactor,
        settings = settings,
        clock = clock,
        emailPayloadService = emailPayloadService,
        mispricingIssueService = mispricingIssueService,
        cycleService = cycleService,
        outreachBrazeEventSender = outreachBrazeEventSender,
        reminderFirstBrazeEventSender = reminderFirstBrazeEventSender,
        productsDownrankedBrazeEventSender = productsDownrankedBrazeEventSender,
        recurringReminderBrazeEventSender = recurringReminderBrazeEventSender,
        msrpEmailSendTrackingService = msrpEmailSendTrackingService,
        downrankEligibilityFetcher = downrankEligibilityFetcher,
        deadlineResolver = deadlineResolver,
    )

    private val brandToken = Token.generate<BRAND>()
    private val now = DateTime(2026, 5, 13, 12, 0, 0, DateTimeZone.UTC)

    private var loadEmailDataCallCount = 0
    private var stampReadyForActionsAtCallCount = 0
    private var stampOpenCycleActionDeadlineCallCount = 0
    private val outreachParams = mutableListOf<MsrpEnforcementOutreachEventParameters>()
    private val reminderFirstParams = mutableListOf<MsrpEnforcementReminderFirstEventParameters>()
    private val productsDownrankedParams = mutableListOf<MsrpEnforcementProductsDownrankedEventParameters>()
    private val recurringReminderParams = mutableListOf<MsrpEnforcementRecurringReminderEventParameters>()
    private val stampedSends = mutableListOf<Triple<Token<BRAND>, MsrpEmailType, DateTime>>()

    @BeforeEach
    fun setUp() {
        every { clock.currentDateTime() } returns now
        every { settings.get(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS) } returns 2L
        every { settings.get(MSRP_RECURRING_REMINDER_FRESHNESS_DAYS) } returns 30L
        every { settings.get(MSRP_RECURRING_REMINDER_ENABLED) } returns true
        every { outreachBrazeEventSender.compileAndSendForBrand(any(), any()) } answers {
            outreachParams += secondArg<MsrpEnforcementOutreachEventParameters>()
            ENQUEUED
        }
        every { reminderFirstBrazeEventSender.compileAndSendForBrand(any(), any()) } answers {
            reminderFirstParams += secondArg<MsrpEnforcementReminderFirstEventParameters>()
            ENQUEUED
        }
        every { productsDownrankedBrazeEventSender.compileAndSendForBrand(any(), any()) } answers {
            productsDownrankedParams += secondArg<MsrpEnforcementProductsDownrankedEventParameters>()
            ENQUEUED
        }
        every { recurringReminderBrazeEventSender.compileAndSendForBrand(any(), any()) } answers {
            recurringReminderParams += secondArg<MsrpEnforcementRecurringReminderEventParameters>()
            ENQUEUED
        }
        every { msrpEmailSendTrackingService.stampSend(any(), any(), any()) } answers {
            stampedSends += Triple(firstArg<Token<BRAND>>(), secondArg<MsrpEmailType>(), thirdArg<DateTime>())
        }
        every { mispricingIssueService.stampReadyForActionsAt(brandToken) } answers {
            stampReadyForActionsAtCallCount++
        }
        every { cycleService.stampOpenCycleActionDeadline(brandToken) } answers {
            stampOpenCycleActionDeadlineCallCount++
        }
        every { emailPayloadService.loadEmailData(brandToken) } answers {
            loadEmailDataCallCount++
            emailData()
        }
        every { transactor.callReplicaReadOnly(any<(ReadSession) -> DateTime?>()) } answers {
            firstArg<(ReadSession) -> DateTime?>().invoke(session)
        }
        stubOpenCycleWindowStart(null)
    }

    @Test
    fun `outreach not yet sent - stamps readyForActionsAt, sends outreach email and stamps the send`() {
        stubAlreadySentWithinCap(false)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(stampReadyForActionsAtCallCount).isEqualTo(1)
        assertThat(stampOpenCycleActionDeadlineCallCount).isEqualTo(1)
        assertThat(loadEmailDataCallCount).isEqualTo(1)
        assertThat(outreachParams).containsExactly(
            MsrpEnforcementOutreachEventParameters(
                brandToken = brandToken,
                egregiousPendingIssuesCount = 2L,
                nonEgregiousPendingIssuesCount = 1L,
                resolutionDueAt = 123L,
                source = ProductUniverseProductOptionPriceSource.AMAZON,
            ),
        )
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.ENFORCEMENT_OUTREACH, now),
        )
    }

    @Test
    fun `first reminder - reads reminder payload, sends first reminder and stamps the send`() {
        stubAlreadySentWithinCap(false)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, REMINDER_FIRST))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(stampReadyForActionsAtCallCount).isEqualTo(0)
        assertThat(stampOpenCycleActionDeadlineCallCount).isEqualTo(0)
        assertThat(loadEmailDataCallCount).isEqualTo(1)
        assertThat(reminderFirstParams).hasSize(1)
        assertThat(reminderFirstParams.single().brandToken).isEqualTo(brandToken)
        assertThat(reminderFirstParams.single().source).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, now),
        )
    }

    @Test
    fun `products downranked - reads reminder payload, sends downranked email and stamps the send`() {
        stubAlreadySentWithinCap(false)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, PRODUCTS_DOWNRANKED))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(stampReadyForActionsAtCallCount).isEqualTo(0)
        assertThat(loadEmailDataCallCount).isEqualTo(1)
        assertThat(productsDownrankedParams).hasSize(1)
        assertThat(productsDownrankedParams.single().brandToken).isEqualTo(brandToken)
        assertThat(productsDownrankedParams.single().source).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED, now),
        )
    }

    @Test
    fun `first reminder already sent earlier in a long open cycle - skips without sending`() {
        val windowStart = now.minusDays(80)
        stubOpenCycleWindowStart(windowStart)
        stubSentAt(MsrpEmailType.ENFORCEMENT_REMINDER_FIRST, sentAt = windowStart.plusDays(4))

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, REMINDER_FIRST))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(reminderFirstParams).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `products downranked sent in an earlier round within the cap - still sends for the open cycle`() {
        stubOpenCycleWindowStart(now.minusDays(5))
        stubSentAt(MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED, sentAt = now.minusDays(6))

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, PRODUCTS_DOWNRANKED))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(productsDownrankedParams).hasSize(1)
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED, now),
        )
    }

    @Test
    fun `email already sent within cap - skips without sending`() {
        stubAlreadySentWithinCap(true)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(stampReadyForActionsAtCallCount).isEqualTo(0)
        assertThat(stampOpenCycleActionDeadlineCallCount).isEqualTo(0)
        assertThat(loadEmailDataCallCount).isEqualTo(0)
        assertThat(outreachParams).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `no pending issues - skips without sending`() {
        stubAlreadySentWithinCap(false)
        every { emailPayloadService.loadEmailData(brandToken) } answers {
            loadEmailDataCallCount++
            null
        }

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(stampReadyForActionsAtCallCount).isEqualTo(1)
        assertThat(outreachParams).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `recurring reminder with downranked products - sends recurring email and stamps the send`() {
        stubRecurringReads(sentWithinWindow = false, downrankedProductCount = 3L)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(recurringReminderParams).containsExactly(
            MsrpEnforcementRecurringReminderEventParameters(brandToken = brandToken, affectedProductCount = 3L),
        )
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.ENFORCEMENT_RECURRING_REMINDER, now),
        )
    }

    @Test
    fun `recurring reminder disabled after job was published - skips without sending`() {
        stubRecurringReads(sentWithinWindow = false, downrankedProductCount = 3L)
        every { settings.get(MSRP_RECURRING_REMINDER_ENABLED) } returns false

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(recurringReminderParams).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `recurring reminder disabled - other enforcement emails still send`() {
        stubAlreadySentWithinCap(false)
        every { settings.get(MSRP_RECURRING_REMINDER_ENABLED) } returns false

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, PRODUCTS_DOWNRANKED))

        assertThat(result.state).isEqualTo(RunState.DONE)
        assertThat(productsDownrankedParams).hasSize(1)
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.ENFORCEMENT_PRODUCTS_DOWNRANKED, now),
        )
    }

    @Test
    fun `recurring reminder with no downranked products at send - skips without sending`() {
        stubRecurringReads(sentWithinWindow = false, downrankedProductCount = 0L)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(recurringReminderParams).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `recurring reminder already sent within freshness window - skips without sending`() {
        stubRecurringReads(sentWithinWindow = true, downrankedProductCount = 3L)

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(recurringReminderParams).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `recurring reminder recipient cannot be resolved - retries without stamping the send`() {
        stubRecurringReads(sentWithinWindow = false, downrankedProductCount = 3L)
        every { recurringReminderBrazeEventSender.compileAndSendForBrand(any(), any()) } returns RECIPIENT_NOT_FOUND

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, RECURRING_REMINDER))

        assertThat(result.state).isEqualTo(RunState.RETRY)
        assertThat(result.failed).isTrue()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `outreach recipient cannot be resolved - retries without stamping the send`() {
        stubAlreadySentWithinCap(false)
        every { outreachBrazeEventSender.compileAndSendForBrand(any(), any()) } returns RECIPIENT_NOT_FOUND

        val result = handler.handle(SendMsrpEnforcementEmailJob(brandToken, OUTREACH))

        assertThat(result.state).isEqualTo(RunState.RETRY)
        assertThat(stampedSends).isEmpty()
    }

    // The handler's idempotence check reads MsrpEmailSendTrackingService directly; stub the underlying batch lookup.
    private fun stubAlreadySentWithinCap(alreadySent: Boolean) {
        every {
            msrpEmailSendTrackingService.findBrandTokensSentBetween(any(), any(), any(), any())
        } returns if (alreadySent) setOf(brandToken) else setOf()
    }

    private fun stubSentAt(emailType: MsrpEmailType, sentAt: DateTime) {
        every {
            msrpEmailSendTrackingService.findBrandTokensSentBetween(setOf(brandToken), emailType, any(), any())
        } answers {
            val startInclusive = thirdArg<DateTime>()
            val endExclusive = arg<DateTime>(3)
            if (!sentAt.isBefore(startInclusive) && sentAt.isBefore(endExclusive)) setOf(brandToken) else setOf()
        }
    }

    private fun stubOpenCycleWindowStart(openCycleWindowStart: DateTime?) {
        every { deadlineResolver.issueScopeFor(session, brandToken) } returns MsrpEnforcementIssueScope(
            capturedAtCutoff = now.minusDays(30),
            openCycleWindowStart = openCycleWindowStart,
        )
    }

    // The recurring path checks Dynamo for the freshness window, then re-reads the downranked-product count from SQL.
    private fun stubRecurringReads(sentWithinWindow: Boolean, downrankedProductCount: Long) {
        stubAlreadySentWithinCap(sentWithinWindow)
        every { transactor.callReplicaReadOnly(any<(ReadSession) -> Long>()) } returns downrankedProductCount
    }

    private fun emailData(): MsrpEnforcementBrandEmailData {
        return MsrpEnforcementBrandEmailData(
            brandToken = brandToken,
            egregiousPendingIssuesCount = 2L,
            nonEgregiousPendingIssuesCount = 1L,
            resolutionDueAt = 123L,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )
    }
}
