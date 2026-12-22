package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpAppealDecisionEmailOutcomeResolver.Outcome
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealDecisionEmailSender @Inject constructor(
    private val transactor: Transactor,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val emailPayloadService: MsrpEnforcementEmailPayloadService,
    private val appealAcceptedBrazeEventSender: MsrpEnforcementAppealAcceptedBrazeEventSender,
    private val appealRejectedBrazeEventSender: MsrpEnforcementAppealRejectedBrazeEventSender,
    private val clock: Clock,
) {

    /**
     * Emails the brand its appeal decisions and stamps them as emailed. Returns the reason an email did not reach
     * Braze, or null when there was nothing to send or every attempted send was enqueued.
     *
     * The stamp is one-shot — a stamped appeal is never revisited — so it is only written once the sends are enqueued.
     * Stamping a send that failed would leave the brand permanently unaware of the outcome of its appeal.
     */
    fun sendForBrand(brandToken: Token<BRAND>, decidedAfter: DateTime): BrazeEnqueueResult? {
        val batch = transactor.callReplicaReadOnly { session ->
            loadEmailBatch(session, brandToken, decidedAfter)
        } ?: return null

        val attemptedSends = listOfNotNull(
            if (batch.sendRejectionEmail) sendRejectedEmailIfPendingIssuesExist(brandToken) else null,
            if (batch.sendAcceptanceEmail) {
                appealAcceptedBrazeEventSender.compileAndSendForBrand(
                    brandToken = brandToken,
                    eventParameters = MsrpEnforcementAppealAcceptedEventParameters(
                        brandToken = brandToken,
                        wasFlaggedByMistake = batch.flaggedByMistake,
                        restorationExpected = batch.restorationExpected,
                    ),
                )
            } else {
                null
            },
        )
        val failure = attemptedSends.firstOrNull { it != BrazeEnqueueResult.ENQUEUED }
        if (failure != null) {
            return failure
        }

        val emailedAt = clock.currentDateTime()
        transactor.callPrimary { session ->
            stampDecidedWithoutEmailSentByBrand(
                session = session,
                brandToken = brandToken,
                decidedAfter = decidedAfter,
                emailedAt = emailedAt,
            )
        }
        return null
    }

    private fun loadEmailBatch(
        session: ReadSession,
        brandToken: Token<BRAND>,
        decidedAfter: DateTime,
    ): AppealDecisionEmailBatch? {
        val appeals = MsrpViolationAppealQueries.findDecidedWithoutEmailSentByBrand(
            session = session,
            brandToken = brandToken,
            decidedAfter = decidedAfter,
        )
        if (appeals.isEmpty()) {
            return null
        }

        val feedbackTokens = appeals.mapToSet { it.mispricingResolutionFeedbackToken }
        val priceTokensByFeedbackToken = MispricingResolutionFeedbackIssueQueries.findPriceTokensByFeedbackTokens(
            session = session,
            feedbackTokens = feedbackTokens,
        )
        val rowsByToken = ProductUniverseProductOptionPriceQueries.findByBrandAndTokens(
            session = session,
            brandToken = brandToken,
            productUniverseProductOptionPriceTokens = priceTokensByFeedbackToken.values.flatten().distinct(),
        ).associateBy { it.token }

        val outcome = MsrpAppealDecisionEmailOutcomeResolver.resolve(rowsByToken.values.map { it.status })
        val sendAcceptanceEmail = outcome == Outcome.APPROVAL
        val feedbackReasonsByToken = if (sendAcceptanceEmail) {
            MispricingResolutionFeedbackQueries.findReasonsByTokens(
                session = session,
                tokens = feedbackTokens,
            )
        } else {
            mapOf()
        }
        val flaggedByMistake = sendAcceptanceEmail && appeals.any { appeal ->
            MsrpAppealAcceptedMistakeResolver.wasFlaggedByMistake(
                feedbackReasonsByToken[appeal.mispricingResolutionFeedbackToken],
            )
        }

        val issueDeadlines = deadlineResolver.issueDeadlinesFor(session, brandToken)
        val restorationExpected = sendAcceptanceEmail && MsrpAppealDecisionEmailResolver.restorationExpected(
            appeals = appeals.map { appeal ->
                MsrpAppealDecisionEmailResolver.DecidedAppeal(
                    decision = checkNotNull(appeal.decision) { "Decided appeal ${appeal.token} is missing a decision" },
                    submittedAt = appeal.createdAt,
                    priceRows = priceTokensByFeedbackToken[appeal.mispricingResolutionFeedbackToken].orEmpty()
                        .mapNotNull { rowsByToken[it] }
                        .map { row ->
                            MsrpAppealDecisionEmailResolver.AppealPriceRow(
                                isEgregious = row.isEgregious == true,
                                deadline = issueDeadlines.deadlineOf(row.readyForActionsAt),
                            )
                        },
                )
            },
        )

        return AppealDecisionEmailBatch(
            sendRejectionEmail = outcome == Outcome.REJECTION,
            sendAcceptanceEmail = sendAcceptanceEmail,
            flaggedByMistake = flaggedByMistake,
            restorationExpected = restorationExpected,
        )
    }

    private fun stampDecidedWithoutEmailSentByBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        decidedAfter: DateTime,
        emailedAt: DateTime,
    ) {
        val dbAppeals = MsrpViolationAppealQueries.findDecidedWithoutEmailSentByBrand(
            session = session,
            brandToken = brandToken,
            decidedAfter = decidedAfter,
        )
        for (dbAppeal in dbAppeals) {
            dbAppeal.stampDecisionEmailSentAt(session, emailedAt)
        }
    }

    /** Sends the rejection email, or returns null when the brand has no pending issues left to email about. */
    private fun sendRejectedEmailIfPendingIssuesExist(brandToken: Token<BRAND>): BrazeEnqueueResult? {
        val emailData = emailPayloadService.loadEmailData(brandToken)
        if (emailData == null) {
            logger.warn(
                "Skipping MSRP appeal rejected email because brand has no pending issues",
                mapOf("brandToken" to brandToken),
            )
            return null
        }
        return appealRejectedBrazeEventSender.compileAndSendForBrand(
            brandToken = brandToken,
            eventParameters = emailData.toAppealRejectedEventParameters(),
        )
    }

    private data class AppealDecisionEmailBatch(
        val sendRejectionEmail: Boolean,
        val sendAcceptanceEmail: Boolean,
        val flaggedByMistake: Boolean,
        val restorationExpected: Boolean,
    )
}
