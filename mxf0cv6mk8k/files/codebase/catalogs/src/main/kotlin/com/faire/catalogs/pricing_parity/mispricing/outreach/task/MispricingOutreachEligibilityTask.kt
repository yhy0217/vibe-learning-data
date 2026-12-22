package com.faire.catalogs.pricing_parity.mispricing.outreach.task
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MispricingOutreachEligibilityQuery
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MispricingOutreachVariant
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachBrazeEventSender
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachEventParameters
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.UnderpricedMispricingOutreachEligibilityQuery
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Daily job that runs the mispricing-resolution outreach motions in sequence, each independent and each sending
 * `msrp_mispricing_resolution_outreach` as a distinct [MispricingOutreachVariant]:
 * 1. [MispricingOutreachVariant.OVERPRICED] — brands from [MispricingOutreachEligibilityQuery].
 * 2. [MispricingOutreachVariant.UNDERPRICED] — brands from [UnderpricedMispricingOutreachEligibilityQuery], loaded
 *    only after the overpriced pass finishes.
 * 3. [MispricingOutreachVariant.UNDERPRICED_REMINDER] — brands from
 *    [UnderpricedMispricingOutreachEligibilityQuery.loadReminderRows] that still have pending underpriced issues at
 *    least a week after their send. Its send is deliberately left untouched so it stays the anchor for both the
 *    reminder offset and the repeat-outreach cap.
 *
 * Per-brand failures are logged and skipped so one bad row does not silence the rest of the cohort.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingOutreachEligibilityTask @Inject constructor(
    private val eligibilityQuery: MispricingOutreachEligibilityQuery,
    private val underpricedEligibilityQuery: UnderpricedMispricingOutreachEligibilityQuery,
    private val msrpMispricingResolutionOutreachBrazeEventSender: MsrpMispricingResolutionOutreachBrazeEventSender,
    private val msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
    private val clock: Clock,
) : Task {

    override fun doWork() {
        for (row in eligibilityQuery.loadRows()) {
            sendForBrand(row.brandToken, row.pendingIssueCount, MispricingOutreachVariant.OVERPRICED)
        }
        for (row in underpricedEligibilityQuery.loadRows()) {
            sendForBrand(row.brandToken, row.pendingIssueCount, MispricingOutreachVariant.UNDERPRICED)
        }
        for (row in underpricedEligibilityQuery.loadReminderRows()) {
            sendForBrand(row.brandToken, row.pendingIssueCount, MispricingOutreachVariant.UNDERPRICED_REMINDER)
        }
    }

    private fun sendForBrand(
        brandToken: Token<BRAND>,
        pendingIssueCount: Long,
        variant: MispricingOutreachVariant,
    ) {
        try {
            val enqueueResult = msrpMispricingResolutionOutreachBrazeEventSender.compileAndSendForBrand(
                brandToken = brandToken,
                eventParameters = MsrpMispricingResolutionOutreachEventParameters(
                    brandToken = brandToken,
                    pendingIssueCount = pendingIssueCount,
                    issueType = variant.issueType,
                    reminder = variant.reminder,
                ),
            )
            // Stamping a send that never reached Braze would leave the brand permanently un-contactable on this
            // motion, since the stamp is what makes it ineligible next run.
            if (enqueueResult != BrazeEnqueueResult.ENQUEUED) {
                logger.error(
                    "MSRP mispricing resolution outreach was not enqueued for brand; leaving the send unstamped",
                    logDetails(brandToken, pendingIssueCount, variant),
                )
                return
            }
            msrpEmailSendTrackingService.stampSend(
                brandToken = brandToken,
                emailType = variant.msrpEmailType,
                sentAt = clock.currentDateTime(),
            )
            logger.info(
                "Sent MSRP mispricing resolution outreach for brand",
                logDetails(brandToken, pendingIssueCount, variant),
            )
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to send MSRP mispricing resolution outreach for brand",
                logDetails(brandToken, pendingIssueCount, variant),
            )
        }
    }

    private fun logDetails(
        brandToken: Token<BRAND>,
        pendingIssueCount: Long,
        variant: MispricingOutreachVariant,
    ): Map<String, Any> = CustomLogDetails.metadata(
        "brandToken" to brandToken,
        "pendingIssueCount" to pendingIssueCount,
        "issueType" to variant.issueType,
        "reminder" to variant.reminder,
    )
}
