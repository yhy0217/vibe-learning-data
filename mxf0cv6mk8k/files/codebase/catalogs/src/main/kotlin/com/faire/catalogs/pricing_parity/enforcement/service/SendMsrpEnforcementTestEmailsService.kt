package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeEventProperties
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MOCK_EGREGIOUS_PENDING_ISSUES_COUNT = 5L
private const val MOCK_NON_EGREGIOUS_PENDING_ISSUES_COUNT = 3L
private const val MOCK_DUE_OFFSET_DAYS = 7

internal enum class MsrpEnforcementTestEmailType {
    OUTREACH,
    REMINDER_FIRST,
    PRODUCTS_DOWNRANKED,
    RECURRING_REMINDER,
    APPEAL_REJECTED_BEFORE_DOWNRANKING,
    APPEAL_REJECTED_AFTER_DOWNRANKING,
    APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE,
    APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE,
    APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED,
    APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED,
}

internal data class MsrpEnforcementTestEmailResult(
    val description: String,
    val previewPayload: BrazeEventProperties?,
)

/**
 * Fires every MSRP enforcement Braze event for a single brand using mock data so designers can
 * preview the rendered emails. Sends one outreach, one first reminder, one products-downranked
 * email, and one post-deadline recurring reminder, plus both variants of the appeal-rejected email
 * (resolution still upcoming vs. already past the downranking date) and all four variants of the
 * appeal-accepted email (flagged by mistake vs. not, each with restoration expected vs. not so both
 * the pre-deadline "no change" copy and the post-deadline "visibility will be restored" copy render).
 * [MsrpMispricingResolutionOutreachBrazeEventSender] is intentionally excluded.
 *
 * This is wired only behind a staging/prerelease-gated action; it never runs in production.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SendMsrpEnforcementTestEmailsService @Inject constructor(
    private val clock: Clock,
    private val outreachBrazeEventSender: MsrpEnforcementOutreachBrazeEventSender,
    private val reminderFirstBrazeEventSender: MsrpEnforcementReminderFirstBrazeEventSender,
    private val productsDownrankedBrazeEventSender: MsrpEnforcementProductsDownrankedBrazeEventSender,
    private val recurringReminderBrazeEventSender: MsrpEnforcementRecurringReminderBrazeEventSender,
    private val appealRejectedBrazeEventSender: MsrpEnforcementAppealRejectedBrazeEventSender,
    private val appealAcceptedBrazeEventSender: MsrpEnforcementAppealAcceptedBrazeEventSender,
) {
    fun sendTestEmails(
        brandToken: Token<BRAND>,
        source: ProductUniverseProductOptionPriceSource?,
        emailTypes: Set<MsrpEnforcementTestEmailType>,
        previewOnly: Boolean,
        egregiousPendingIssuesCount: Long? = null,
        nonEgregiousPendingIssuesCount: Long? = null,
        upcomingDueOffsetDays: Int? = null,
        pastDueOffsetDays: Int? = null,
    ): List<MsrpEnforcementTestEmailResult> {
        val now = clock.currentDateTime()
        val nowMillis = now.millis
        val upcomingDueAt = now
            .plusDays(upcomingDueOffsetDays ?: MOCK_DUE_OFFSET_DAYS)
            .millis
        val pastDueAt = now
            .minusDays(pastDueOffsetDays ?: MOCK_DUE_OFFSET_DAYS)
            .millis
        val resolvedEgregiousPendingIssuesCount =
            egregiousPendingIssuesCount ?: MOCK_EGREGIOUS_PENDING_ISSUES_COUNT
        val resolvedNonEgregiousPendingIssuesCount =
            nonEgregiousPendingIssuesCount ?: MOCK_NON_EGREGIOUS_PENDING_ISSUES_COUNT
        val selectedEmailTypes = emailTypes.ifEmpty {
            MsrpEnforcementTestEmailType.entries.toSet()
        }
        val results = mutableListOf<MsrpEnforcementTestEmailResult>()

        if (MsrpEnforcementTestEmailType.OUTREACH in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_OUTREACH}",
                sender = outreachBrazeEventSender,
                eventParameters = MsrpEnforcementOutreachEventParameters(
                    brandToken = brandToken,
                    egregiousPendingIssuesCount = resolvedEgregiousPendingIssuesCount,
                    nonEgregiousPendingIssuesCount = resolvedNonEgregiousPendingIssuesCount,
                    resolutionDueAt = upcomingDueAt,
                    source = source ?: ProductUniverseProductOptionPriceSource.AMAZON,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.REMINDER_FIRST in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_REMINDER_FIRST}",
                sender = reminderFirstBrazeEventSender,
                eventParameters = MsrpEnforcementReminderFirstEventParameters(
                    brandToken = brandToken,
                    egregiousPendingIssuesCount = resolvedEgregiousPendingIssuesCount,
                    nonEgregiousPendingIssuesCount = resolvedNonEgregiousPendingIssuesCount,
                    resolutionDueAt = upcomingDueAt,
                    source = source ?: ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.PRODUCTS_DOWNRANKED in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_PRODUCTS_DOWNRANKED}",
                sender = productsDownrankedBrazeEventSender,
                eventParameters = MsrpEnforcementProductsDownrankedEventParameters(
                    brandToken = brandToken,
                    egregiousPendingIssuesCount = resolvedEgregiousPendingIssuesCount,
                    nonEgregiousPendingIssuesCount = resolvedNonEgregiousPendingIssuesCount,
                    resolutionDueAt = pastDueAt,
                    source = source ?: ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.RECURRING_REMINDER in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_RECURRING_REMINDER}",
                sender = recurringReminderBrazeEventSender,
                eventParameters = MsrpEnforcementRecurringReminderEventParameters(
                    brandToken = brandToken,
                    affectedProductCount = resolvedEgregiousPendingIssuesCount,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.APPEAL_REJECTED_BEFORE_DOWNRANKING in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_APPEAL_REJECTED} " +
                    "(resolutionDueAt >= now=$nowMillis, before downranking)",
                sender = appealRejectedBrazeEventSender,
                eventParameters = MsrpEnforcementAppealRejectedEventParameters(
                    brandToken = brandToken,
                    egregiousPendingIssuesCount = resolvedEgregiousPendingIssuesCount,
                    nonEgregiousPendingIssuesCount = resolvedNonEgregiousPendingIssuesCount,
                    resolutionDueAt = upcomingDueAt,
                    source = source ?: ProductUniverseProductOptionPriceSource.AMAZON,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.APPEAL_REJECTED_AFTER_DOWNRANKING in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_APPEAL_REJECTED} " +
                    "(resolutionDueAt < now=$nowMillis, after downranking)",
                sender = appealRejectedBrazeEventSender,
                eventParameters = MsrpEnforcementAppealRejectedEventParameters(
                    brandToken = brandToken,
                    egregiousPendingIssuesCount = resolvedEgregiousPendingIssuesCount,
                    nonEgregiousPendingIssuesCount = resolvedNonEgregiousPendingIssuesCount,
                    resolutionDueAt = pastDueAt,
                    source = source ?: ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED} " +
                    "(wasFlaggedByMistake=false, restorationExpected=false)",
                sender = appealAcceptedBrazeEventSender,
                eventParameters = MsrpEnforcementAppealAcceptedEventParameters(
                    brandToken = brandToken,
                    wasFlaggedByMistake = false,
                    restorationExpected = false,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED} " +
                    "(wasFlaggedByMistake=true, restorationExpected=false)",
                sender = appealAcceptedBrazeEventSender,
                eventParameters = MsrpEnforcementAppealAcceptedEventParameters(
                    brandToken = brandToken,
                    wasFlaggedByMistake = true,
                    restorationExpected = false,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_NOT_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED} " +
                    "(wasFlaggedByMistake=false, restorationExpected=true)",
                sender = appealAcceptedBrazeEventSender,
                eventParameters = MsrpEnforcementAppealAcceptedEventParameters(
                    brandToken = brandToken,
                    wasFlaggedByMistake = false,
                    restorationExpected = true,
                ),
                previewOnly = previewOnly,
            )
        }

        if (MsrpEnforcementTestEmailType.APPEAL_ACCEPTED_FLAGGED_BY_MISTAKE_RESTORATION_EXPECTED in selectedEmailTypes) {
            results += sendOrPreview(
                brandToken = brandToken,
                description = "${BrazeEventName.MSRP_ENFORCEMENT_APPEAL_ACCEPTED} " +
                    "(wasFlaggedByMistake=true, restorationExpected=true)",
                sender = appealAcceptedBrazeEventSender,
                eventParameters = MsrpEnforcementAppealAcceptedEventParameters(
                    brandToken = brandToken,
                    wasFlaggedByMistake = true,
                    restorationExpected = true,
                ),
                previewOnly = previewOnly,
            )
        }

        return results
    }

    private fun <P : BrazeEventParameters> sendOrPreview(
        brandToken: Token<BRAND>,
        description: String,
        sender: BrazeEventSender<P>,
        eventParameters: P,
        previewOnly: Boolean,
    ): MsrpEnforcementTestEmailResult {
        val previewPayload = if (previewOnly) {
            when (val compilationResult = sender.compile(eventParameters)) {
                is BrazeCompilationResult.Success -> compilationResult.properties
                is BrazeCompilationResult.Failure -> error(
                    "Failed to compile $description: ${compilationResult.message}",
                )
                is BrazeCompilationResult.Skip -> error(
                    "Skipped compiling $description: ${compilationResult.message}",
                )
            }
        } else {
            sender.compileAndSendForBrand(
                brandToken = brandToken,
                eventParameters = eventParameters,
            )
            null
        }

        return MsrpEnforcementTestEmailResult(
            description = description,
            previewPayload = previewPayload,
        )
    }
}
