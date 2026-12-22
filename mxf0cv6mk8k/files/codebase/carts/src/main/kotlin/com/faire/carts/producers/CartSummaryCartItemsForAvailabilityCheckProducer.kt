package com.faire.carts.producers

import com.faire.carts.availability.CartItemForAvailabilityCheck
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.cartItemToken
import com.faire.core.protos.productOptionToken
import com.faire.core.protos.productToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummaryCartItemsForAvailabilityCheckProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    ): List<CartItemForAvailabilityCheck> {
        return cartItemsWithoutProductFields
            .filter(CartSummaryActiveCartItems::isActiveCartSummaryItem)
            .map { cartItem ->
                CartItemForAvailabilityCheck(
                    cartItemToken = cartItem.cartItemToken,
                    productToken = cartItem.productToken,
                    productOptionToken = cartItem.productOptionToken,
                    prepackToken = cartItem.cartItem!!.productCollectionToken?.toToken(),
                )
            }
    }
}
