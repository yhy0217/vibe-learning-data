package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.ClaimMsrpItemsForInitialReviewAction
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.ClaimMsrpItemsForQaReviewAction
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.RestartMsrpReviewsAction
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.SubmitMsrpEscalatedReviewAction
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.SubmitMsrpInitialReviewOfItemsAction
import com.faire.catalogs.pricing_parity.msrp_review.endpoint.SubmitMsrpQaReviewOfItemsAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.toToken
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewRequest
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewResponse
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForQaReviewRequest
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForQaReviewResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.RestartMsrpReviewsRequest
import com.faire.proto.pricing_parity.msrp_review.RestartMsrpReviewsResponse
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpEscalatedReviewRequest
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpEscalatedReviewResponse
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpInitialReviewOfItemsRequest
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpInitialReviewOfItemsResponse
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpQaReviewOfItemsRequest
import com.faire.proto.pricing_parity.msrp_review.SubmitMsrpQaReviewOfItemsResponse
import org.joda.time.DateTime

/** Assigns this reviewer a batch of items via the claim endpoint, returning the assigned item tokens. */
fun AdminUserTester.claimItemsForInitialReview(startOfDay: DateTime): List<Token<MSRP_REVIEW_ITEM>> {
    return claimItemsForInitialReviewResponse(startOfDay)
        .msrpReviewItems
        .map { it.token!!.toToken() }
}

/** Assigns this reviewer a batch of items via the claim endpoint, returning the full claim response. */
fun AdminUserTester.claimItemsForInitialReviewResponse(
    startOfDay: DateTime,
): ClaimMsrpItemsForInitialReviewResponse {
    return action<ClaimMsrpItemsForInitialReviewAction>()
        .claimMsrpItemsForInitialReview(
            ClaimMsrpItemsForInitialReviewRequest(startOfDayMillis = startOfDay.millis),
        )
}

/** Assigns this reviewer a batch of QA items via the claim endpoint. */
fun AdminUserTester.claimItemsForQaReview(startOfDay: DateTime): ClaimMsrpItemsForQaReviewResponse {
    return action<ClaimMsrpItemsForQaReviewAction>()
        .claimMsrpItemsForQaReview(
            ClaimMsrpItemsForQaReviewRequest(startOfDayMillis = startOfDay.millis),
        )
}

/** Submits the given initial-review decisions through the submit endpoint. */
fun AdminUserTester.submitInitialReview(
    vararg reviewItems: MsrpReviewItem,
): SubmitMsrpInitialReviewOfItemsResponse {
    return action<SubmitMsrpInitialReviewOfItemsAction>()
        .submitMsrpInitialReviewOfItems(
            SubmitMsrpInitialReviewOfItemsRequest(msrpReviewItems = reviewItems.toList()),
        )
}

/** Submits the given QA-review decisions through the submit endpoint. */
fun AdminUserTester.submitQaReview(
    vararg reviewItems: MsrpReviewItem,
): SubmitMsrpQaReviewOfItemsResponse {
    return action<SubmitMsrpQaReviewOfItemsAction>()
        .submitMsrpQaReviewOfItems(
            SubmitMsrpQaReviewOfItemsRequest(msrpReviewItems = reviewItems.toList()),
        )
}

/** Restarts all review items in the given audit via the restart-reviews endpoint. */
fun AdminUserTester.restartMsrpReviews(
    auditToken: Token<MSRP_REVIEW_AUDIT>,
    vararg reviewItems: MsrpReviewItem,
): RestartMsrpReviewsResponse {
    return action<RestartMsrpReviewsAction>()
        .restartMsrpReviews(
            token = auditToken,
            request = RestartMsrpReviewsRequest(msrpReviewItems = reviewItems.toList()),
        )
}

/** Submits the given escalated-review edits through the submit-escalated-review endpoint. */
fun AdminUserTester.submitEscalatedReview(
    vararg reviewItems: MsrpReviewItem,
): SubmitMsrpEscalatedReviewResponse {
    return action<SubmitMsrpEscalatedReviewAction>()
        .submitMsrpEscalatedReview(
            SubmitMsrpEscalatedReviewRequest(msrpReviewItems = reviewItems.toList()),
        )
}
