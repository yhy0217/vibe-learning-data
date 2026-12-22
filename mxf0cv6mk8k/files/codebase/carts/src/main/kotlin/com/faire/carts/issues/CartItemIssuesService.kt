package com.faire.carts.issues

import com.faire.carts.validators.CartItemForValidation
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItemIssue

internal interface CartItemIssuesService {
    /**
     *  Generate and save cart item issues for all cartItems provided.
     */
    fun forceRefreshIssuesForCartItems(
        session: WriteSession,
        cartItems: Collection<CartItemForCartItemIssuesService>,
        counts: CartItemIssueRecalculationCounts? = null,
    ): MaybeRefreshIssuesResult

    /**
     * Deletes the pending issues of the given cart items without recalculating them.
     */
    fun deletePendingIssuesForCartItems(session: WriteSession, cartItemTokens: Collection<Token<CART_ITEM>>)

    /**
     * Generate and save cart item issues for all cartItems provided. The function is intended to be called during order
     * submission. Returns all newly created cartItemIssues.
     */
    fun forceRefreshIssuesForOrder(
        /**
         * Collection of CartItemsForValidation must contain all cartItems for every brand included to guarantee no
         * partial prepacks, i.e. if you include 1 cartItem from a brandCart, you need to include all of them.
         * Inclusion of partial prepacks (some items of the prepack are missing and some present) can cause validators to
         * fail and generate incorrect issues even if the items are part of valid prepacks.
         */
        cartItems: Collection<CartItemForValidation>,
    ): Set<CartItemIssue>

    /**
     * This function behaves exactly the same as [forceRefreshIssuesForCartItems] with the exception that the issues
     * are calculated ahead of time and passed into this method.
     */
    fun persistCalculatedIssuesForItems(
        session: WriteSession,
        cartItemsToIssues: Map<CartItemForValidation, Set<CartItemIssue>>,
    )
}

internal sealed interface MaybeRefreshIssuesResult {
    // TODO(jeff) - We return this if the versions match, might want a better name
    object HasNewerIssues : MaybeRefreshIssuesResult
    data class IssuesCreated(val numberOfIssuesCreated: Int) : MaybeRefreshIssuesResult
}

internal data class CartItemForCartItemIssuesService(
    val token: Token<CART_ITEM>,
    val cartItemVersion: Long,
    val cartToken: Token<CART>,
)
