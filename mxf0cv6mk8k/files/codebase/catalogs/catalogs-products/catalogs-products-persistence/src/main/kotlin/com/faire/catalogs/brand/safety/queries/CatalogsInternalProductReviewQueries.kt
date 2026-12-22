package com.faire.catalogs.brand.safety.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogInternalProductReviewTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.InternalProductReview.ResolutionAction.PRODUCT_UNPUBLISHED_AND_HIDDEN
import com.faire.proto.data.InternalProductReview.State.DENIED_QUALITY
import com.faire.proto.data.InternalProductReview.State.DENIED_SAFETY

object CatalogsInternalProductReviewQueries {
    fun hasUnpublishedAndHiddenProductReview(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return session.createYawnCriteria(DbCatalogInternalProductReviewTable) { internalProductReviews ->
            addEq(internalProductReviews.productToken, productToken)
            addEq(internalProductReviews.deleted, false)
            addIn(internalProductReviews.state, listOf(DENIED_SAFETY, DENIED_QUALITY))
            addEq(internalProductReviews.resolutionAction, PRODUCT_UNPUBLISHED_AND_HIDDEN)
        }.exists()
    }
}
