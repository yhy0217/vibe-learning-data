package com.faire.catalogs.pricing_parity.msrp_appeals
import com.faire.catalogs.persistence.pricing_parity.feedback.queries.MispricingResolutionFeedbackIssueQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpAppealOptionOutcomeResolver
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.pricing_parity.msrp_appeals.jobs.SubmitMsrpAppealJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PRICE_TOKEN_IN_CHUNK_SIZE = 500

/**
 * Applies a submitted MSRP appeal:
 * - Persists the overall appeal decision
 * - Persists the reviewed product option decision outcomes
 * - Sets and persists the non-reviewed product option decision to match the overall decision
 */
@TagProductArea(ProductArea.PRICING_PARITY)
@Singleton
internal class SubmitMsrpAppealJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val msrpMispricingIssueService: MsrpMispricingIssueService,
) : JobHandler<SubmitMsrpAppealJob> {

    override fun handle(job: SubmitMsrpAppealJob): JobRun {
        transactor.callPrimary { session ->
            val dbAppeal = MsrpViolationAppealQueries.findByToken(session, job.appealToken)

            if (dbAppeal.decision != null) return@callPrimary

            val priceTokens = MispricingResolutionFeedbackIssueQueries
                .findPriceTokensByFeedbackTokens(session, setOf(dbAppeal.mispricingResolutionFeedbackToken))
                .getOrDefault(dbAppeal.mispricingResolutionFeedbackToken, listOf())

            val transitionReason = "msrp_appeal_submit_${job.decision.name.lowercase()}"
            for (chunk in priceTokens.chunked(PRICE_TOKEN_IN_CHUNK_SIZE)) {
                val dbPrices = ProductUniverseProductOptionPriceQueries.findByBrandAndTokens(
                    session = session,
                    brandToken = dbAppeal.brandToken,
                    productUniverseProductOptionPriceTokens = chunk,
                )
                for (dbPrice in dbPrices) {
                    if (dbPrice.status != ProductUniverseProductOptionPriceStatus.APPEALED) continue
                    val optionOutcome = job.optionResolutions[dbPrice.token]
                    if (MsrpAppealOptionOutcomeResolver.isBrandAppealUpheld(optionOutcome, job.decision)) {
                        // Rejecting here is from the issue's POV: since the brand's appeal
                        // was accepted, we reject that the pricing issue is valid.
                        msrpMispricingIssueService.reject(dbPrice.token, transitionReason, session)
                    } else {
                        // Since the brand's appeal was rejected, we reopen the issue to pending,
                        // which queues this product to be downranked.
                        msrpMispricingIssueService.reopenToPending(dbPrice.token, transitionReason, session)
                    }
                }
            }

            dbAppeal.setDecision(
                session = session,
                decision = job.decision,
                decidedByUserToken = job.decidedByUserToken,
                adminComment = job.adminComment,
                decidedAt = clock.currentDateTime(),
            )
        }
        return JobRun.done()
    }
}
