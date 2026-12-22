package com.faire.carts.v2.checkout_review

import com.faire.carts.persistence.DbFaireSourceCartRequestedReviewerTable
import com.faire.carts.persistence.DbFaireSourceCartReview
import com.faire.carts.persistence.DbFaireSourceCartReviewTable
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.FAIRE_SOURCE_CART_REVIEW
import com.faire.common.TokenType.USER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

internal object FaireSourceCartReviewQueries {
    fun getActiveFaireSourceReview(
        session: ReadSession,
        cartToken: Token<CART>,
        userToken: Token<USER>? = null,
    ): DbFaireSourceCartReview? {
        return session.createYawnCriteria(DbFaireSourceCartReviewTable) { reviews ->
            addEq(reviews.cartToken, cartToken)
            if (userToken != null) {
                addEq(reviews.userToken, userToken)
            }
            addIsNull(reviews.cancelledAt)
            orderDesc(reviews.createdAt)
            orderDesc(reviews.token)
        }.first()
    }

    fun getFaireSourceRequestedReviewerTokens(
        session: ReadSession,
        reviewToken: Token<FAIRE_SOURCE_CART_REVIEW>,
    ): Set<Token<USER>> {
        return session.createYawnProjectedCriteria(DbFaireSourceCartRequestedReviewerTable) { requestedReviewers ->
            addEq(requestedReviewers.reviewEventToken, reviewToken)
            project(requestedReviewers.requestedFromToken)
        }.set()
    }
}
