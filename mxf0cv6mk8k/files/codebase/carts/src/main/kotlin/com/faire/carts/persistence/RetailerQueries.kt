package com.faire.carts.persistence

import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.asReadOnly
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import org.hibernate.sql.JoinType

internal object RetailerQueries :
    EntityWithTokenQueries<DbRetailer, RETAILER>(DbRetailer::class.java) {
    fun getActiveCartToken(session: ReadSession, retailerToken: Token<RETAILER>): Token<CART>? {
        return session.createYawnProjectedCriteria(DbRetailerTable) { retailers ->
            addEq(retailers.token, retailerToken)
            project(retailers.cartToken)
        }.uniqueResult()
    }

    fun loadCartRetailers(
        session: ReadSession,
        retailerTokens: Collection<Token<RETAILER>>,
    ): List<CartRetailer> {
        return retailerTokens
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbRetailerTable) { retailers ->
                    join(retailers.ownerUser, joinType = JoinType.LEFT_OUTER_JOIN)
                    join(retailers.bestLocation, joinType = JoinType.LEFT_OUTER_JOIN)
                    addIn(retailers.token, chunk)
                }.list().asReadOnly(session)
            }
            .map { it.toCartRetailer() }
    }
}
