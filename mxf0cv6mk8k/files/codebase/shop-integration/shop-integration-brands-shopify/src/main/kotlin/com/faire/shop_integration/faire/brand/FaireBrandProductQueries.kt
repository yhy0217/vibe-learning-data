package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object FaireBrandProductQueries :
    EntityWithTokenQueries<DbFaireBrandProduct, PRODUCT>(DbFaireBrandProduct::class.java) {

    fun findPersistedTokens(session: ReadSession, tokens: Set<Token<PRODUCT>>): Set<Token<PRODUCT>> {
        val persistedTokens = mutableSetOf<Token<PRODUCT>>()
        for (tokenChunk in tokens.chunked(50)) {
            persistedTokens += session.createYawnProjectedCriteria(DbFaireBrandProductTable) { faireBrandProducts ->
                addIn(faireBrandProducts.token, tokenChunk)
                project(faireBrandProducts.token)
            }.set()
        }
        return persistedTokens
    }
}
