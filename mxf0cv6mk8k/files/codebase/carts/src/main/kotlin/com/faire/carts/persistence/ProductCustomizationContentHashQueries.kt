package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductCustomizationContentHashQueries {
    fun findByProductCustomizationTokens(
        session: ReadSession,
        productCustomizationTokens: Collection<Token<PRODUCT_CUSTOMIZATION>>,
    ): List<DbProductCustomizationContentHash> {
        return productCustomizationTokens.distinct().chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbProductCustomizationContentHashTable) { contentHashes ->
                addIn(contentHashes.productCustomizationToken, chunk)
            }.list()
        }
    }

    fun findContentHashesByProductCustomizationToken(
        session: ReadSession,
        productCustomizationTokens: Collection<Token<PRODUCT_CUSTOMIZATION>>,
    ): Map<Token<PRODUCT_CUSTOMIZATION>, String> {
        return findByProductCustomizationTokens(session, productCustomizationTokens)
            .associate { it.productCustomizationToken to it.contentHash }
    }
}
