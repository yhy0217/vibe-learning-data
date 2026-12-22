package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpAuditAdvancementJob
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.DE_ESCALATE_WITH_COMMENT
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.DE_ESCALATE_WITH_REVIEW
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOpsEditType.EDIT_REVIEW
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewSubmissionValidator.hasAnyOpsReviewField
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
import com.faire.persistence.WriteSession
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOpsEditService @Inject internal constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val escalationManager: MsrpReviewEscalationManager,
) {
    fun submitReviewEdits(
        reviewerToken: Token<USER>,
        submittedReviewItems: List<MsrpReviewItem>,
    ) {
        if (submittedReviewItems.isEmpty()) return

        MsrpReviewSubmissionValidator.validateReviewItemsAreUnique(submittedReviewItems)
        MsrpReviewSubmissionValidator.validateReviewOpsEditBatchCompleted(submittedReviewItems)
        val reviewItemTokens = submittedReviewItems.map { it.token!!.toValidatedToken<MSRP_REVIEW_ITEM>() }

        transactor.callPrimary { session ->
            val now = clock.currentDateTime()
            val dbReviewItemsByToken = MsrpReviewItemQueries.findByTokensForUpdate(session, reviewItemTokens)
                .associateBy { it.token }
            MsrpReviewSubmissionValidator.validateReviewEditItemsAreSubmittable(
                session = session,
                reviewItemTokens = reviewItemTokens,
                dbReviewItemsByToken = dbReviewItemsByToken,
            )
            val (itemsWithReviewDecisions, tokensWithReviewDecisions) = submittedReviewItems.asSequence()
                .zip(reviewItemTokens.asSequence())
                .filter { (item, _) -> hasAnyOpsReviewField(item) }
                .toList()
                .unzip()
            val amazonSourceContext = lazy {
                MsrpReviewItemAmazonSourceResolver.fetchContext(session, tokensWithReviewDecisions)
            }
            MsrpReviewSubmissionValidator.validateAmazonSourcedItemRequirements(
                reviewItems = itemsWithReviewDecisions,
                reviewItemTokens = tokensWithReviewDecisions,
                requireBrandMatchOutcome = settings.get(REQUIRE_AMAZON_BRAND_MATCH_OUTCOME_260914),
                requireSellerName = settings.get(REQUIRE_AMAZON_SELLER_NAME_260916),
                exemptEscalatedItems = false,
                amazonSourceContext = amazonSourceContext,
            )

            // All items share one audit (enforced above), so it is resolved once.
            val dbAudit = dbReviewItemsByToken.values.first().audit
            MsrpReviewAuditStateValidator.validateAuditIsActive(session, dbAudit)

            val reviewsToDeEscalate = mutableListOf<DbMsrpReviewItem>()
            for (submittedItem in submittedReviewItems) {
                val token = submittedItem.token!!.toValidatedToken<MSRP_REVIEW_ITEM>()
                val dbItem = dbReviewItemsByToken.getValue(token)
                val shouldDeEscalate = applyEditToReview(
                    session = session,
                    submittedItem = submittedItem,
                    dbItem = dbItem,
                    auditState = dbAudit.state,
                    reviewerToken = reviewerToken,
                )
                if (shouldDeEscalate) {
                    reviewsToDeEscalate += dbItem
                }
            }

            escalationManager.deEscalateReviewsAsOpsUser(
                session = session,
                reviews = reviewsToDeEscalate,
                deEscalatedAt = now,
                deEscalatedByUserToken = reviewerToken,
                updatedByOpsUserToken = reviewerToken,
            )

            jobPublisher.publish(MsrpAuditAdvancementJob(dbAudit.token))
        }
    }

    /**
     * Applies a single ops user's edit to [dbItem], persists it, and returns true when the item must
     * still be de-escalated by the caller. The kind of edit (de-escalate with a fresh review
     * decision, de-escalate with only a comment, or overwrite an existing decision) is derived from
     * the submitted item and the item's current escalation state.
     *
     * For a comment-only de-escalation the item is re-entered into the review flow based on
     * [auditState]: an audit still in initial review sends the item back to the start, while a
     * secondary/QA audit returns the item to pending QA so another QA reviewer must verify it before
     * the audit can complete.
     */
    private fun applyEditToReview(
        session: WriteSession,
        submittedItem: MsrpReviewItem,
        dbItem: DbMsrpReviewItem,
        auditState: MsrpReviewAuditState,
        reviewerToken: Token<USER>,
    ): Boolean {
        val editType = MsrpReviewOpsEditTypeResolver.resolve(submittedItem, dbItem.isCurrentlyEscalated())
        when (editType) {
            // The ops user records a review decision directly. For an escalated item this resolves
            // it, so it is queued for de-escalation; for an unescalated item it simply overwrites
            // the existing decision.
            DE_ESCALATE_WITH_REVIEW, EDIT_REVIEW -> {
                dbItem.editReviewAsOpsUser(
                    updatedByOpsUserToken = reviewerToken,
                    noMatchReason = MsrpReviewNoMatchReason.from(submittedItem.noMatchReason),
                    noPriceReason = MsrpReviewNoPriceReason.from(submittedItem.noPriceReason),
                    observedPriceMinor = submittedItem.observedPrice?.amountCents,
                    observedPriceCurrency = submittedItem.observedPrice?.currency?.toCurrencyUnit(),
                    observedCaseSize = submittedItem.observedCaseSize,
                    comment = submittedItem.opsComment,
                    brandMatchOutcome = submittedItem.brandMatchOutcome,
                    sellerName = submittedItem.sellerName,
                )
            }
            // The ops user only leaves a comment instructing the initial or QA reviewer how to
            // complete the review again, so the item is sent back into the review flow.
            DE_ESCALATE_WITH_COMMENT -> {
                if (auditState == MsrpReviewAuditState.IN_INITIAL_REVIEW) {
                    dbItem.resetInitialReviewAsOpsUser(reviewerToken, comment = submittedItem.opsComment!!)
                } else {
                    dbItem.resetQaReviewAsOpsUser(reviewerToken, comment = submittedItem.opsComment!!)
                }
            }
        }
        session.update(dbItem)
        return editType.isDeEscalation
    }
}
