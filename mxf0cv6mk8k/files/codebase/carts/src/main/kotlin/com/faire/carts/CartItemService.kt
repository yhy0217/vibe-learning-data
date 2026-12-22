package com.faire.carts

import com.faire.api.ApiException
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemService @Inject constructor(
    private val transactor: Transactor,
    private val groupedCartItemSelectionCalculator: GroupedCartItemSelectionCalculator,
) {
    fun updateCartItemQuantity(
        session: WriteSession,
        cartToken: Token<CART>,
        itemQuantities: Map<String, Long>,
    ) {
        val quantityByCartItemToken = itemQuantities.mapKeys { it.key.toToken<CART_ITEM>() }
        val dbCartItems = getCartItemsInCartOrThrow(session, cartToken, quantityByCartItemToken.keys)

        for ((cartItemToken, quantity) in quantityByCartItemToken) {
            dbCartItems.getValue(cartItemToken).updateQuantity(quantity)
        }
    }

    fun updateCartItemSelection(
        cartToken: Token<CART>,
        selectedByCartItemToken: Map<Token<CART_ITEM>, Boolean>,
    ) {
        transactor.callPrimary { session ->
            val dbCartItems = getCartItemsInCartOrThrow(session, cartToken, selectedByCartItemToken.keys)
            val siblingsByToken = findGroupSiblingsByToken(session, cartToken, dbCartItems.values)

            for ((cartItemToken, selected) in selectedByCartItemToken) {
                val dbCartItem = dbCartItems.getValue(cartItemToken)
                dbCartItem.selected = selected

                for (sibling in siblingsByToken[cartItemToken].orEmpty()) {
                    sibling.selected = selected
                }
            }
        }
    }

    /**
     * For every updated cart item that is part of a prepack or open-sizing group, finds the other cart items in
     * that same group so their `selected` state can be kept consistent.
     */
    private fun findGroupSiblingsByToken(
        session: WriteSession,
        cartToken: Token<CART>,
        requestedCartItems: Collection<DbCartItem>,
    ): Map<Token<CART_ITEM>, List<DbCartItem>> {
        val prepackTokens = requestedCartItems.mapNotNullToSet { it.productCollectionToken }
        val productTokens = requestedCartItems
            .filter { it.productCollectionToken == null }
            .mapToSet { it.productToken }
        val candidateRows = (
            if (prepackTokens.isEmpty()) {
                listOf()
            } else {
                CartItemQueries.getItemsByProductCollectionToken(session, cartToken, prepackTokens)
            }
            ) + CartItemQueries.getItemsByProductToken(session, cartToken, productTokens)
        val groups = groupedCartItemSelectionCalculator.groupsOf(
            session = session,
            // Quantity = 0 rows are excluded because they aren't a reliable sibling to copy from.
            candidateRows = candidateRows.filter { it.quantity > 0 },
        )

        return requestedCartItems.associate { it.token to groups.of(session, it) }
    }

    /**
     * Scoped to [cartToken] so a token belonging to another retailer's cart reads as not found rather than
     * being updated.
     */
    private fun getCartItemsInCartOrThrow(
        session: WriteSession,
        cartToken: Token<CART>,
        cartItemTokens: Set<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, DbCartItem> {
        val dbCartItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.cartToken, cartToken)
            addIn(cartItems.token, cartItemTokens)
        }
            .list()
            .associateBy { it.token }

        val notFoundTokens = cartItemTokens.minus(dbCartItems.keys)
        if (notFoundTokens.isNotEmpty()) {
            throw ApiException.notFound(message = "Missing cart items with tokens ${notFoundTokens.map { it.id }}")
        }

        return dbCartItems
    }
}
