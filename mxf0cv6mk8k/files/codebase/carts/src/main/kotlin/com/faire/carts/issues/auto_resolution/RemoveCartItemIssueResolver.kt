package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.PrepackCartItemIssueResolver
import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RemoveCartItemIssueResolver @Inject constructor() :
    SingleCartItemIssueResolver, PrepackCartItemIssueResolver {
    override fun tryResolve(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        removeCartItem(session, dbCartItemIssue.cartItem)
        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.ITEM_REMOVED,
            metadata = null,
        )
    }

    override fun tryResolvePrepack(
        session: WriteSession,
        dbCartItemIssue: DbCartItemIssue,
        prepackToken: Token<TokenType.PREPACK>,
        dbPrepackCartItems: List<DbCartItem>,
    ): CartItemIssueResolver.CartItemIssueResolutionResult? {
        for (dbPrepackCartItem in dbPrepackCartItems) {
            removeCartItem(session, dbPrepackCartItem)
        }

        return CartItemIssueResolver.CartItemIssueResolutionResult(
            resolutionType = ResolutionType.ITEM_REMOVED,
            metadata = null,
        )
    }

    /**
     * Removes [dbCartItem] from the cart by setting its quantity to 0. Used by the
     * synchronous fix-cart-issues endpoint to bypass [AutoResolutionEngine] (which is async and
     * ticket-backed) and apply removal-class fixes directly inside the request's transaction.
     */
    fun resolve(session: WriteSession, dbCartItem: DbCartItem) {
        removeCartItem(session, dbCartItem)
        session.update(dbCartItem)
    }

    private fun removeCartItem(session: WriteSession, dbCartItem: DbCartItem) {
        if (dbCartItem.quantity == 0L) return
        dbCartItem.updateQuantity(0L)
    }
}
