package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.EntityQueriesBase
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object BrandOrderQueries : EntityQueriesBase<DbBrandOrder>(DbBrandOrder::class.java) {
    fun findByToken(session: ReadSession, token: Token<BRAND_ORDER>): DbBrandOrder? {
        return session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.cid.token, token)
        }.uniqueResult()
    }
}
