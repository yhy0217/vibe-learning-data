package com.faire.carts.persistence

import com.faire.carts.v2.CartPrepackStructure
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductPrepackFlattenedQueries {
    fun findByTokens(
        session: ReadSession,
        prepackTokens: Collection<Token<PREPACK>>,
    ): Map<Token<PREPACK>, CartPrepackStructure> {
        return prepackTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductPrepackFlattenedTable) { productCollections ->
                    addIn(productCollections.token, chunk)
                }.list()
            }
            .associateBy({ it.token }, { it.cartPrepackStructure })
    }
}
