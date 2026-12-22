package com.faire.catalogs.brand.safety.service

import com.faire.catalogs.brand.safety.queries.CatalogsInternalProductReviewQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import jakarta.inject.Inject

internal class CatalogsInternalProductReviewFetcher @Inject constructor(
    private val transactor: Transactor,
) : InternalProductReviewFetcher {
    override fun hasUnpublishedAndHiddenProductReview(productToken: Token<PRODUCT>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            CatalogsInternalProductReviewQueries.hasUnpublishedAndHiddenProductReview(session, productToken)
        }
    }
}
