package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_REVIEW_BATCH_SIZE
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914
import com.faire.catalogs.settings.MsrpReviewSettings.REQUIRE_AMAZON_SELLER_NAME_260916
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.toCurrencyUnit
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/** Assigns MSRP items to initial reviewers and records the decisions they submit. */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpInitialReviewService @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val settings: Settings,
    private val claimResponseFetcher: MsrpInitialReviewClaimResponseFetcher,
    private val batchComposer: MsrpReviewBatchComposer,
    private val escalationManager: MsrpReviewEscalationManager,
    private val qaHoldRouter: MsrpReviewQaHoldRouter,
    private val jobPublisher: JobPublisher,
) {
    /**
     * Returns the reviewer's currently-held batch topped up with more items from the same audit, or a
     * fresh batch from the oldest unpaused audit.
     */
    fun assignItemsForInitialReview(
        reviewerToken: Token<USER>,
        startOfTodayForReviewer: DateTime,
    ): ClaimMsrpItemsForInitialReviewResponse {
        return transactor.callPrimary { session ->
            val now = clock.currentDateTime()
            val batchSize = settings.get(MSRP_REVIEW_BATCH_SIZE)

            val dbItems = batchComposer.composeBatchForInitialReview(
                session = session,
                reviewerToken = reviewerToken,
                batchSize = batchSize,
                now = now,
            )
            if (dbItems.isEmpty()) return@callPrimary ClaimMsrpItemsForInitialReviewResponse()

            for (dbItem in dbItems) {
                dbItem.initialReviewerToken = reviewerToken
                dbItem.initialReviewAssignedAt = now
                session.update(dbItem)
            }

            claimResponseFetcher.fetchClaimResponse(
                session = session,
                dbItems = dbItems,
                reviewerToken = reviewerToken,
                startOfTodayForReviewer = startOfTodayForReviewer,
                batchSize = batchSize,
            )
        }
    }

    /**
     * Records the reviewer's decision for each submitted item.
     *
     * The request is all-or-nothing: if any item fails validation the whole request is rejected with a
     * 400 and no decisions are recorded. An item submitted as escalated is flagged for escalation and
     * keeps the reviewer's comment instead of recording a review decision.
     */
    fun submitInitialReviewOfItems(
        reviewerToken: Token<USER>,
        submittedReviewItems: List<MsrpReviewItem>,
    ) {
        if (submittedReviewItems.isEmpty()) return

        MsrpReviewSubmissionValidator.validateInitialReviewBatchCompleted(submittedReviewItems)
        MsrpReviewSubmissionValidator.validateReviewItemsAreUnique(submittedReviewItems)
        val reviewItemTokens = submittedReviewItems.map { it.token!!.toValidatedToken<MSRP_REVIEW_ITEM>() }

        transactor.callPrimary { session ->
            val now = clock.currentDateTime()
            val dbReviewItemsByToken = MsrpReviewItemQueries.findByTokensForUpdate(session, reviewItemTokens)
                .associateBy { it.token }
            MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable(
                session = session,
                reviewItemTokens = reviewItemTokens,
                dbReviewItemsByToken = dbReviewItemsByToken,
                reviewerToken = reviewerToken,
            )
            val amazonSourceContext = lazy { MsrpReviewItemAmazonSourceResolver.fetchContext(session, reviewItemTokens) }
            MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                reviewItems = submittedReviewItems,
                reviewItemTokens = reviewItemTokens,
                requireBrandMatchOutcome = settings.get(REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914),
                requireSellerName = settings.get(REQUIRE_AMAZON_SELLER_NAME_260916),
                exemptEscalatedItems = true,
                amazonSourceContext = amazonSourceContext,
            )

            val reviewsToEscalate = mutableListOf<DbMsrpReviewItem>()
            for (submittedReviewItem in submittedReviewItems) {
                val token = submittedReviewItem.token!!.toValidatedToken<MSRP_REVIEW_ITEM>()
                val dbReviewItem = dbReviewItemsByToken.getValue(token)

                dbReviewItem.completeInitialReview(
                    completedAt = now,
                    reviewerToken = reviewerToken,
                    noMatchReason = MsrpReviewNoMatchReason.from(submittedReviewItem.noMatchReason),
                    noPriceReason = MsrpReviewNoPriceReason.from(submittedReviewItem.noPriceReason),
                    observedPriceMinor = submittedReviewItem.observedPrice?.amountCents,
                    observedPriceCurrency = submittedReviewItem.observedPrice?.currency?.toCurrencyUnit(),
                    observedCaseSize = submittedReviewItem.observedCaseSize,
                    comment = submittedReviewItem.initialReviewComment,
                    brandMatchOutcome = submittedReviewItem.brandMatchOutcome,
                    sellerName = submittedReviewItem.sellerName,
                )
                session.update(dbReviewItem)

                if (submittedReviewItem.isEscalated == true) {
                    reviewsToEscalate += dbReviewItem
                }
            }

            escalationManager.escalateReviewsAsOpsUser(
                session = session,
                reviews = reviewsToEscalate,
                escalatedAt = now,
            )

            qaHoldRouter.routeSubmittedItems(
                session = session,
                dbReviewItems = dbReviewItemsByToken.values,
                amazonSourceContext = amazonSourceContext,
            )

            val auditToken = dbReviewItemsByToken.values.first().auditToken
            jobPublisher.publish(MsrpAuditAdvancementJob(auditToken = auditToken))
        }
    }
}
