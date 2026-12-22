package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object CartItemIssueQueries {
    fun getCartItemIssues(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): List<DbCartItemIssue> {
        return cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbCartItemIssueTable) { cartItemsIssue ->
                val cartItems = join(cartItemsIssue.cartItem)
                addEq(cartItemsIssue.cartToken, cartToken)
                addIn(cartItems.token, chunk)
            }.list()
        }
    }

    fun getCartItemIssuesByCartItemTokens(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<DbCartItemIssue>> {
        return cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnCriteria(DbCartItemIssueTable) { cartItemsIssue ->
                val cartItems = join(cartItemsIssue.cartItem)
                addIn(cartItems.token, chunk)
            }.list()
        }.groupBy { it.cartItem.token }
    }

    fun getCartItemIssuesByCartToken(session: ReadSession, cartToken: Token<CART>): List<DbCartItemIssue> {
        return session.createYawnCriteria(DbCartItemIssueTable) { cartItemsIssue ->
            addEq(cartItemsIssue.cartToken, cartToken)
        }.list()
    }
}
