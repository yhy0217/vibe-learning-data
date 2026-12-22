package com.faire.catalogs.brand.safety.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal interface InternalProductReviewFetcher {
    fun hasUnpublishedAndHiddenProductReview(productToken: Token<PRODUCT>): Boolean
}
