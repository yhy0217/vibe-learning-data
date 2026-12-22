package com.faire.carts.producers

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.producers.AutoResolveCartItemIssuesProducer.AutoResolvedCartItemsWithoutProductFields
import com.faire.carts.producers.qualifiers.AutoRemovedCartItems
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.core.protos.cartItemToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AutoRemovedCartItemTokenProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @AutoRemovedCartItems autoRemovedCartItems: List<CartItemWithoutProductFields>,
        autoResolvedCartItemWithoutProductFields: AutoResolvedCartItemsWithoutProductFields,
        unavailableCartItemReasons: Map<Token<CART_ITEM>, UnavailableReason>,
    ): Set<Token<CART_ITEM>> {
        val synchronouslyRemovedCartItemTokens = autoResolvedCartItemWithoutProductFields.cartItemsWithoutProductFields
            .asSequence()
            .filter { it.cartItem?.quantity == 0L }
            .mapToSet { it.cartItemToken }

        return autoRemovedCartItems.mapToSet { it.cartItemToken } +
            synchronouslyRemovedCartItemTokens +
            unavailableCartItemReasons.keys
    }
}
