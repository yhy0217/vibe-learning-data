package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItem
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CartItemPartition(
    val activeTokens: Set<Token<CART_ITEM>>,
    val savedForLaterTokens: Set<Token<CART_ITEM>>,
    val removedTokens: Set<Token<CART_ITEM>>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartItemPartitionProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartItems: List<CartItem>,
        @AutoRemovedCartItems autoRemovedCartItemTokens: Set<Token<CART_ITEM>>,
    ): CartItemPartition {
        val byBucket: Map<Bucket, Set<Token<CART_ITEM>>> = cartItems
            .groupBy(
                keySelector = { item -> classify(item, autoRemovedCartItemTokens) },
                valueTransform = { item -> item.token!!.toToken<CART_ITEM>() },
            )
            .mapValues { (_, tokens) -> tokens.toSet() }

        return CartItemPartition(
            activeTokens = byBucket[Bucket.ACTIVE].orEmpty(),
            savedForLaterTokens = byBucket[Bucket.SAVED_FOR_LATER].orEmpty(),
            removedTokens = byBucket[Bucket.AUTO_REMOVED].orEmpty(),
        )
    }

    private fun classify(item: CartItem, autoRemovedTokens: Set<Token<CART_ITEM>>): Bucket =
        when {
            item.token!!.toToken<CART_ITEM>() in autoRemovedTokens -> Bucket.AUTO_REMOVED
            item.savedForLater == true -> Bucket.SAVED_FOR_LATER
            else -> Bucket.ACTIVE
        }

    private enum class Bucket { ACTIVE, SAVED_FOR_LATER, AUTO_REMOVED }
}
