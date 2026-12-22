package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue

internal object CartItemIssueResolutionQueries {
    fun findByCartItemTokenAndOriginalIssueReason(
        session: ReadSession,
        cartItemToken: Token<CART_ITEM>,
        originalIssueReason: CartItemIssue.Reason,
    ): DbCartItemIssueResolution? {
        return session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
            addEq(resolution.cartItemToken, cartItemToken)
            addEq(resolution.originalIssueReason, originalIssueReason)
            addEq(resolution.isReadyForCleanUp, false)
        }.uniqueResult()
    }

    fun findByCartItemTokenAndOriginalIssueReasons(
        session: ReadSession,
        cartItemToken: Token<CART_ITEM>,
        originalIssueReasons: Collection<CartItemIssue.Reason>,
    ): List<DbCartItemIssueResolution> {
        return session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
            addEq(resolution.cartItemToken, cartItemToken)
            addIn(resolution.originalIssueReason, originalIssueReasons)
            addEq(resolution.isReadyForCleanUp, false)
        }.list()
    }

    fun findAllByCartItemToken(
        session: ReadSession,
        cartItemToken: Token<CART_ITEM>,
    ): List<DbCartItemIssueResolution> = findAllByCartItemTokens(session, listOf(cartItemToken))[cartItemToken] ?: listOf()

    fun findAllByCartItemTokens(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<DbCartItemIssueResolution>> {
        return session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
            addIn(resolution.cartItemToken, cartItemTokens)
            addEq(resolution.isReadyForCleanUp, false)
        }.list().groupBy { it.cartItemToken }
    }
}
