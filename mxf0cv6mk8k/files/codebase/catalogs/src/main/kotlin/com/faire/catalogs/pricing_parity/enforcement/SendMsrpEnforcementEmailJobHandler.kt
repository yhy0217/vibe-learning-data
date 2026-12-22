package com.faire.catalogs.pricing_parity.enforcement
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.findBrandTokensSentSince
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementBrandEmailData
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEligibilityResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailPayloadService
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.OUTREACH
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.PRODUCTS_DOWNRANKED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.RECURRING_REMINDER
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.REMINDER_FIRST
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementProductsDownrankedBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementRecurringReminderEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementReminderFirstBrazeEventSender
import com.faire.catalogs.pricing_parity.enforcement.service.toOutreachEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.toProductsDownrankedEventParameters
import com.faire.catalogs.pricing_parity.enforcement.service.toReminderFirstEventParameters
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_RECURRING_REMINDER_FRESHNESS_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Months

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SendMsrpEnforcementEmailJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val emailPayloadService: MsrpEnforcementEmailPayloadService,
    private val mispricingIssueService: MsrpMispricingIssueService,
    private val cycleService: BrandPricingIssuesCycleService,
    private val outreachBrazeEventSender: MsrpEnforcementOutreachBrazeEventSender,
    private val reminderFirstBrazeEventSender: MsrpEnforcementReminderFirstBrazeEventSender,
    private val productsDownrankedBrazeEventSender: MsrpEnforcementProductsDownrankedBrazeEventSender,
    private val recurringReminderBrazeEventSender: MsrpEnforcementRecurringReminderBrazeEventSender,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
    private val downrankEligibilityFetcher: MsrpDownrankEligibilityFetcher,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
) : JobHandler<SendMsrpEnforcementEmailJob> {

    override fun handle(job: SendMsrpEnforcementEmailJob): JobRun {
        val brandToken = job.brandToken
        val emailType = job.emailType

        if (wasEmailAlreadySentWithinWindow(brandToken, emailType)) {
            return JobRun.skip("$emailType already sent within send window for brand $brandToken")
        }

        val outcome = when (emailType) {
            OUTREACH -> {
                mispricingIssueService.stampReadyForActionsAt(brandToken)
                cycleService.stampOpenCycleActionDeadline(brandToken)
                sendSharedEmail(brandToken, emailType, emailPayloadService.loadEmailData(brandToken)) {
                    outreachBrazeEventSender.compileAndSendForBrand(
                        brandToken = brandToken,
                        eventParameters = it.toOutreachEventParameters(),
                    )
                }
            }
            REMINDER_FIRST ->
                sendSharedEmail(brandToken, emailType, emailPayloadService.loadEmailData(brandToken)) {
                    reminderFirstBrazeEventSender.compileAndSendForBrand(
                        brandToken = brandToken,
                        eventParameters = it.toReminderFirstEventParameters(),
                    )
                }
            PRODUCTS_DOWNRANKED ->
                sendSharedEmail(brandToken, emailType, emailPayloadService.loadEmailData(brandToken)) {
                    productsDownrankedBrazeEventSender.compileAndSendForBrand(
                        brandToken = brandToken,
                        eventParameters = it.toProductsDownrankedEventParameters(),
                    )
                }
            RECURRING_REMINDER -> sendRecurringReminder(brandToken)
        }

        // Stamp only once the send is enqueued: stamping a send that never reached Braze would silence the brand for
        // the whole dedupe window. A rare duplicate send (if this write or a retry races replication) is preferable to
        // never sending, and the upfront window re-check dedupes across runs once the stamp has been written.
        return when (outcome) {
            is SendOutcome.Skipped -> JobRun.skip(outcome.reason)
            is SendOutcome.NotEnqueued -> JobRun.retry(
                "$emailType for brand $brandToken was not enqueued (${outcome.result}); " +
                    "leaving the send unstamped so a retry can still send it",
            )
            SendOutcome.Enqueued -> {
                msrpEmailSendTrackingService.stampSend(
                    brandToken = brandToken,
                    emailType = emailType.msrpEmailType,
                    sentAt = clock.currentDateTime(),
                )
                JobRun.done()
            }
        }
    }

    /** Sends a shared enforcement email, reporting whether it was enqueued or why there was nothing to send. */
    private fun sendSharedEmail(
        brandToken: Token<BRAND>,
        emailType: MsrpEnforcementEmailType,
        emailData: MsrpEnforcementBrandEmailData?,
        send: (MsrpEnforcementBrandEmailData) -> BrazeEnqueueResult,
    ): SendOutcome {
        if (emailData == null) {
            return SendOutcome.Skipped("No pending issues for brand $brandToken; skipping $emailType email")
        }
        return send(emailData).toSendOutcome()
    }

    /**
     * Recomputes the brand's currently-downranked product set and sends the recurring reminder. Skips when the cadence
     * has been disabled since the job was published, so disabling [MSRP_RECURRING_REMINDER_ENABLED] also stops jobs
     * already in the queue, or when the brand no longer has any downranked products, so a reminder queued off a stale
     * selection is suppressed at send time rather than emailing a brand that has since resolved everything.
     */
    private fun sendRecurringReminder(brandToken: Token<BRAND>): SendOutcome {
        if (!settings.get(MSRP_RECURRING_REMINDER_ENABLED)) {
            return SendOutcome.Skipped(
                "Recurring reminder is disabled; skipping recurring reminder email for brand $brandToken",
            )
        }
        val affectedProductCount = transactor.callReplicaReadOnly { session ->
            downrankEligibilityFetcher.findDownrankEligibleProductTokensByBrand(
                session = session,
                brandToken = brandToken,
                now = clock.currentDateTime(),
            ).size.toLong()
        }
        if (affectedProductCount == 0L) {
            return SendOutcome.Skipped(
                "No downranked products for brand $brandToken; skipping recurring reminder email",
            )
        }
        return recurringReminderBrazeEventSender.compileAndSendForBrand(
            brandToken = brandToken,
            eventParameters = MsrpEnforcementRecurringReminderEventParameters(
                brandToken = brandToken,
                affectedProductCount = affectedProductCount,
            ),
        ).toSendOutcome()
    }

    private fun wasEmailAlreadySentWithinWindow(
        brandToken: Token<BRAND>,
        emailType: MsrpEnforcementEmailType,
    ): Boolean {
        val sinceExclusive = sendWindowStartExclusive(brandToken, emailType)
        val recentlySent = msrpEmailSendTrackingService.findBrandTokensSentSince(
            brandTokens = setOf(brandToken),
            emailType = emailType.msrpEmailType,
            sinceExclusive = sinceExclusive,
            endExclusive = clock.currentDateTime().plusSeconds(1),
        )
        return brandToken in recentlySent
    }

    /**
     * Start of the window within which a repeat send of [emailType] is suppressed: the recurring reminder uses a
     * day-granularity freshness window, outreach uses the coarser month cap, and the follow-ups use the start of the
     * brand's enforcement round.
     */
    private fun sendWindowStartExclusive(brandToken: Token<BRAND>, emailType: MsrpEnforcementEmailType): DateTime {
        return when (emailType) {
            RECURRING_REMINDER ->
                clock.currentDateTime().minusDays(settings.get(MSRP_RECURRING_REMINDER_FRESHNESS_DAYS).toInt())
            OUTREACH ->
                clock.currentDateTime().minus(Months.months(settings.get(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS).toInt()))
            REMINDER_FIRST, PRODUCTS_DOWNRANKED -> MsrpEnforcementEligibilityResolver.roundStart(
                settings = settings,
                clock = clock,
                openCycleWindowStart = transactor.callReplicaReadOnly { session ->
                    deadlineResolver.issueScopeFor(session, brandToken).openCycleWindowStart
                },
            )
        }
    }
}

/**
 * What came of trying to send one enforcement email. Only [Enqueued] permits the send to be stamped: both
 * [Skipped] and [NotEnqueued] mean no email is on its way, and stamping either would suppress the brand's next send.
 */
private sealed interface SendOutcome {
    data object Enqueued : SendOutcome
    data class Skipped(val reason: String) : SendOutcome
    data class NotEnqueued(val result: BrazeEnqueueResult) : SendOutcome
}

private fun BrazeEnqueueResult.toSendOutcome(): SendOutcome {
    return when (this) {
        BrazeEnqueueResult.ENQUEUED -> SendOutcome.Enqueued
        BrazeEnqueueResult.RECIPIENT_NOT_FOUND,
        BrazeEnqueueResult.EVENT_NOT_REGISTERED,
        -> SendOutcome.NotEnqueued(this)
    }
}
