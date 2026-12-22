package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession

interface BrandPublishedProductBasedCollectionAccessor {
    fun getBrandPublishedProductBasedCollections(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbProductBasedCollection>

    fun <T> acquireProductBasedCollectionLockAndRun(
        brandToken: Token<BRAND>,
        transactionFunction: () -> T,
    ): T
}
