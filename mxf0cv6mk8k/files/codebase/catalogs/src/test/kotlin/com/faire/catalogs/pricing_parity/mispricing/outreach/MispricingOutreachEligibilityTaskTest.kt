package com.faire.catalogs.pricing_parity.mispricing.outreach
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MispricingOutreachBrandRow
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MispricingOutreachEligibilityQuery
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachEventParameters
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.UnderpricedMispricingOutreachBrandRow
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.UnderpricedMispricingOutreachEligibilityQuery
import com.faire.catalogs.pricing_parity.mispricing.outreach.task.MispricingOutreachEligibilityTask
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.vendor.braze.client_data.MsrpMispricingIssueType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingOutreachEligibilityTaskTest {

    private val clock = TestClock()
    private val eligibilityQuery = mockk<MispricingOutreachEligibilityQuery>()
    private val underpricedEligibilityQuery = mockk<UnderpricedMispricingOutreachEligibilityQuery>()
    private val msrpMispricingResolutionOutreachBrazeEventSender = mockk<MsrpMispricingResolutionOutreachBrazeEventSender>(
        relaxed = true,
    )
    private val msrpEmailSendTrackingService = mockk<MsrpEmailSendTrackingService>()

    private val capturedBrazeCalls = mutableListOf<Pair<Token<BRAND>, MsrpMispricingResolutionOutreachEventParameters>>()
    private val stampedSends = mutableListOf<Triple<Token<BRAND>, MsrpEmailType, DateTime>>()

    private lateinit var task: MispricingOutreachEligibilityTask

    @BeforeEach
    fun setUp() {
        clock.setNow(DateTime(2026, 4, 29, 12, 0, 0, DateTimeZone.UTC))
        // Every motion defaults to no eligible brands; each test overrides the one it exercises.
        every { eligibilityQuery.loadRows() } returns listOf()
        every { underpricedEligibilityQuery.loadRows() } returns listOf()
        every { underpricedEligibilityQuery.loadReminderRows() } returns listOf()
        every {
            msrpMispricingResolutionOutreachBrazeEventSender.compileAndSendForBrand(
                brandToken = any(),
                eventParameters = any(),
            )
        } answers {
            capturedBrazeCalls += firstArg<Token<BRAND>>() to secondArg<MsrpMispricingResolutionOutreachEventParameters>()
            BrazeEnqueueResult.ENQUEUED
        }
        every { msrpEmailSendTrackingService.stampSend(any(), any(), any()) } answers {
            stampedSends += Triple(firstArg<Token<BRAND>>(), secondArg<MsrpEmailType>(), thirdArg<DateTime>())
        }
        task = MispricingOutreachEligibilityTask(
            eligibilityQuery = eligibilityQuery,
            underpricedEligibilityQuery = underpricedEligibilityQuery,
            msrpMispricingResolutionOutreachBrazeEventSender = msrpMispricingResolutionOutreachBrazeEventSender,
            msrpEmailSendTrackingService = msrpEmailSendTrackingService,
            clock = clock,
        )
    }

    @Test
    fun `enqueues overpriced Braze then stamps the send when eligible`() {
        val brandToken = Token.generate<BRAND>()
        every { eligibilityQuery.loadRows() } returns listOf(
            MispricingOutreachBrandRow(brandToken = brandToken, pendingIssueCount = 3L),
        )

        task.doWork()

        assertThat(capturedBrazeCalls).containsExactly(
            brandToken to MsrpMispricingResolutionOutreachEventParameters(
                brandToken = brandToken,
                pendingIssueCount = 3L,
                issueType = MsrpMispricingIssueType.OVERPRICED,
            ),
        )
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED, clock.currentDateTime()),
        )
    }

    @Test
    fun `enqueues underpriced Braze then stamps the send when eligible`() {
        val brandToken = Token.generate<BRAND>()
        every { underpricedEligibilityQuery.loadRows() } returns listOf(
            UnderpricedMispricingOutreachBrandRow(brandToken = brandToken, pendingIssueCount = 2L),
        )

        task.doWork()

        assertThat(capturedBrazeCalls).containsExactly(
            brandToken to MsrpMispricingResolutionOutreachEventParameters(
                brandToken = brandToken,
                pendingIssueCount = 2L,
                issueType = MsrpMispricingIssueType.UNDERPRICED,
            ),
        )
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED, clock.currentDateTime()),
        )
    }

    @Test
    fun `enqueues underpriced reminder Braze then stamps the reminder send when due`() {
        val brandToken = Token.generate<BRAND>()
        every { underpricedEligibilityQuery.loadReminderRows() } returns listOf(
            UnderpricedMispricingOutreachBrandRow(brandToken = brandToken, pendingIssueCount = 1L),
        )

        task.doWork()

        assertThat(capturedBrazeCalls).containsExactly(
            brandToken to MsrpMispricingResolutionOutreachEventParameters(
                brandToken = brandToken,
                pendingIssueCount = 1L,
                issueType = MsrpMispricingIssueType.UNDERPRICED,
                reminder = true,
            ),
        )
        assertThat(stampedSends).containsExactly(
            Triple(brandToken, MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED_REMINDER, clock.currentDateTime()),
        )
    }

    @Test
    fun `processes overpriced brands, then underpriced brands, then underpriced reminders`() {
        val overpricedBrand = Token.generate<BRAND>()
        val underpricedBrand = Token.generate<BRAND>()
        val reminderBrand = Token.generate<BRAND>()
        every { eligibilityQuery.loadRows() } returns listOf(
            MispricingOutreachBrandRow(brandToken = overpricedBrand, pendingIssueCount = 1L),
        )
        every { underpricedEligibilityQuery.loadRows() } returns listOf(
            UnderpricedMispricingOutreachBrandRow(brandToken = underpricedBrand, pendingIssueCount = 1L),
        )
        every { underpricedEligibilityQuery.loadReminderRows() } returns listOf(
            UnderpricedMispricingOutreachBrandRow(brandToken = reminderBrand, pendingIssueCount = 1L),
        )

        task.doWork()

        assertThat(capturedBrazeCalls.map { it.first })
            .containsExactly(overpricedBrand, underpricedBrand, reminderBrand)
        assertThat(capturedBrazeCalls.map { it.second.issueType }).containsExactly(
            MsrpMispricingIssueType.OVERPRICED,
            MsrpMispricingIssueType.UNDERPRICED,
            MsrpMispricingIssueType.UNDERPRICED,
        )
        assertThat(capturedBrazeCalls.map { it.second.reminder }).containsExactly(false, false, true)
        assertThat(stampedSends.map { it.second }).containsExactly(
            MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED,
            MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED,
            MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED_REMINDER,
        )
    }

    @Test
    fun `does not publish or stamp anything when every query returns no rows`() {
        task.doWork()

        assertThat(capturedBrazeCalls).isEmpty()
        assertThat(stampedSends).isEmpty()
    }

    @Test
    fun `does not stamp the send when the Braze send was not enqueued`() {
        val brandToken = Token.generate<BRAND>()
        every { eligibilityQuery.loadRows() } returns listOf(
            MispricingOutreachBrandRow(brandToken = brandToken, pendingIssueCount = 3L),
        )
        every {
            msrpMispricingResolutionOutreachBrazeEventSender.compileAndSendForBrand(
                brandToken = any(),
                eventParameters = any(),
            )
        } returns BrazeEnqueueResult.RECIPIENT_NOT_FOUND

        task.doWork()

        assertThat(stampedSends).isEmpty()
    }
}
