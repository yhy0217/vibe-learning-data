package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealAcceptedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementAppealRejectedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementTestEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.SendMsrpEnforcementTestEmailsService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.vendor.braze.BrazeEventName
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class SendMsrpEnforcementTestEmailsServiceTest {

    private val brandToken = Token.generate<BRAND>()
    private val clock = TestClock()
    private val service = SendMsrpEnforcementTestEmailsService(
        clock = clock,
        outreachBrazeEventSender = MsrpEnforcementOutreachBrazeEventSender(),
        reminderFirstBrazeEventSender = MsrpEnforcementReminderFirstBrazeEventSender(),
        productsDownrankedBrazeEventSender = MsrpEnforcementProductsDownrankedBrazeEventSender(),
        recurringReminderBrazeEventSender = MsrpEnforcementRecurringReminderBrazeEventSender(),
        appealRejectedBrazeEventSender = MsrpEnforcementAppealRejectedBrazeEventSender(),
        appealAcceptedBrazeEventSender = MsrpEnforcementAppealAcceptedBrazeEventSender(),
    )

    @Test
    fun `source override applies to selected source-bearing emails`() {
        val results = service.sendTestEmails(
            brandToken = brandToken,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            emailTypes = setOf(
                MsrpEnforcementTestEmailType.OUTREACH,
                MsrpEnforcementTestEmailType.REMINDER_FIRST,
            ),
            previewOnly = true,
        )

        assertThat(results.map { it.description }).containsExactly(
            "${BrazeEventName.MSRP_ENFORCEMENT_OUTREACH}",
            "${BrazeEventName.MSRP_ENFORCEMENT_REMINDER_FIRST}",
        )
        assertThat(
            results.map { it.previewPayload!!.msrpEnforcementEmailData!!.source },
        ).containsExactly("AMAZON", "AMAZON")
    }

    @Test
    fun `omitted source preserves existing mixed-source previews`() {
        val results = service.sendTestEmails(
            brandToken = brandToken,
            source = null,
            emailTypes = setOf(
                MsrpEnforcementTestEmailType.OUTREACH,
                MsrpEnforcementTestEmailType.REMINDER_FIRST,
            ),
            previewOnly = true,
        )

        assertThat(
            results.map { it.previewPayload!!.msrpEnforcementEmailData!!.source },
        ).containsExactly("AMAZON", "BRAND_WEBSITE")
    }

    @Test
    fun `empty email types previews all ten variants`() {
        val results = service.sendTestEmails(
            brandToken = brandToken,
            source = null,
            emailTypes = setOf(),
            previewOnly = true,
        )

        assertThat(results).hasSize(10)
        assertThat(results.map { it.previewPayload }).doesNotContainNull()
    }

    @Test
    fun `appeal-accepted variants carry their flagged-by-mistake and restoration-expected flags`() {
        val results = service.sendTestEmails(
            brandToken = brandToken,
            source = null,
            emailTypes = setOf(
                MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE,
                MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE,
                MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED,
                MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED,
            ),
            previewOnly = true,
        )

        assertThat(
            results.map {
                val data = it.previewPayload!!.msrpEnforcementAppealAcceptedEmailData!!
                data.wasFlaggedByMistake to data.restorationExpected
            },
        ).containsExactly(
            false to false,
            true to false,
            false to true,
            true to true,
        )
    }

    @Test
    fun `custom counts and due offsets apply to source-bearing emails`() {
        val results = service.sendTestEmails(
            brandToken = brandToken,
            source = null,
            emailTypes = setOf(
                MsrpEnforcementTestEmailType.OUTREACH,
                MsrpEnforcementTestEmailType.PRODUCTS_DOWNRANKED,
            ),
            previewOnly = true,
            egregiousPendingIssuesCount = 11L,
            nonEgregiousPendingIssuesCount = 13L,
            upcomingDueOffsetDays = 2,
            pastDueOffsetDays = 4,
        )

        with(results[0].previewPayload!!.msrpEnforcementEmailData!!) {
            assertThat(egregiousPendingIssuesCount).isEqualTo(11L)
            assertThat(nonEgregiousPendingIssuesCount).isEqualTo(13L)
            assertThat(resolutionDueAt).isEqualTo(clock.currentDateTime().plusDays(2).millis)
        }
        with(results[1].previewPayload!!.msrpEnforcementEmailData!!) {
            assertThat(egregiousPendingIssuesCount).isEqualTo(11L)
            assertThat(nonEgregiousPendingIssuesCount).isEqualTo(13L)
            assertThat(resolutionDueAt).isEqualTo(clock.currentDateTime().minusDays(4).millis)
        }
    }

    @Test
    fun `recurring reminder preview carries the configured affected product count`() {
        val results = service.sendTestEmails(
            brandToken = brandToken,
            source = null,
            emailTypes = setOf(MsrpEnforcementTestEmailType.RECURRING_REMINDER),
            previewOnly = true,
            egregiousPendingIssuesCount = 9L,
        )

        assertThat(results.map { it.description }).containsExactly(
            "${BrazeEventName.MSRP_ENFORCEMENT_RECURRING_REMINDER}",
        )
        with(results.single().previewPayload!!.msrpEnforcementRecurringReminderEmailData!!) {
            assertThat(brandToken).isEqualTo(this@SendMsrpEnforcementTestEmailsServiceTest.brandToken)
            assertThat(affectedProductCount).isEqualTo(9L)
        }
    }
}
