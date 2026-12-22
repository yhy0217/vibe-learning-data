package com.faire.prepack

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.persistence.BackendDatabase
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PrePacksOwnerFetcher @Inject constructor(
    private val transactor: Transactor,
    private val backendDatabase: BackendDatabase,
) {
    fun getOwningBrands(
        prepackTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, Token<BRAND>> {
        return transactor.callReplicaReadOnly {
            backendDatabase.productCollectionsQueries.getOwningBrands(prepackTokens.map { it.id })
                .executeAsList()
                .associate { it.token.toToken<PREPACK>() to it.brand_token.toToken() }
        }
    }
}
