package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeBrandPublishedProductBasedCollectionAccessor @Inject constructor() :
    BrandPublishedProductBasedCollectionAccessor {
    override fun getBrandPublishedProductBasedCollections(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbProductBasedCollection> = listOf()

    override fun <T> acquireProductBasedCollectionLockAndRun(
        brandToken: Token<BRAND>,
        transactionFunction: () -> T,
    ): T = transactionFunction()
}
