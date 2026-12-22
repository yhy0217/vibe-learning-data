package com.faire.carts.v2

import com.faire.carts.proto.CreateFaireSourceCartReviewRequest
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException
import com.faire.carts.v2.checkout_review.BrandCartReviewRequestValidationException.Type.MISSING_REQUESTED_REVIEWERS
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.toToken

internal sealed interface CartReviewRequest {
    data class FaireSource private constructor(
        val reviewerAccountUserTokens: Collection<Token<ACCOUNT_USER>>,
    ) : CartReviewRequest {
        companion object {
            fun create(request: CreateFaireSourceCartReviewRequest): FaireSource {
                if (request.reviewerAccountUserTokens.isEmpty()) {
                    throw BrandCartReviewRequestValidationException(MISSING_REQUESTED_REVIEWERS)
                }
                return FaireSource(
                    reviewerAccountUserTokens = request.reviewerAccountUserTokens.map { it.toToken() },
                )
            }
        }
    }
}
