package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.api.requireRequest
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.pricing_parity.msrp_review.jobs.MsrpReviewRestartJob
import com.faire.catalogs.pricing_parity.msrp_review.jobs.ReviewItemOpsComment
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession.Companion.BATCH_FETCH_CHUNK_SIZE
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewRestartService @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) {
    fun restartReviews(
        reviewerToken: Token<USER>,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        requestItems: List<MsrpReviewItem>,
    ) {
        val itemOpsComments = requestItems.mapNotNull { item ->
            val tokenStr = item.token ?: return@mapNotNull null
            val comment = item.opsComment?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ReviewItemOpsComment(
                itemToken = tokenStr.toToken<MSRP_REVIEW_ITEM>(),
                comment = comment,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbAudit = MsrpReviewAuditQueries.findByToken(session, auditToken)
            MsrpReviewAuditStateValidator.validateAuditIsActive(session, dbAudit)

            val requestedItemTokens = itemOpsComments.mapToSet { it.itemToken }
            for (chunk in requestedItemTokens.chunked(BATCH_FETCH_CHUNK_SIZE)) {
                val chunkTokens = chunk.toSet()
                val matchingTokens = MsrpReviewItemQueries.filterItemTokensInAudit(session, auditToken, chunkTokens)
                requireRequest(matchingTokens == chunkTokens) {
                    "One or more item tokens in the request do not belong to audit $auditToken"
                }
            }
        }

        jobPublisher.publish(
            MsrpReviewRestartJob(
                auditToken = auditToken,
                reviewerToken = reviewerToken,
                itemOpsComments = itemOpsComments,
            ),
        )
    }
}
