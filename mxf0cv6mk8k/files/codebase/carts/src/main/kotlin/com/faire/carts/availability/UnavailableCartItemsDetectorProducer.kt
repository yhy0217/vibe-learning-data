package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Detects runtime unavailability for cart items. Operates over normalized [CartItemForAvailabilityCheck]
 * refs so both the producer-graph path and the direct-service path go through exactly one decision site.
 * Every size of an unavailable prepack is flagged with the pack's reason.
 */
@Singleton
internal class UnavailableCartItemsDetectorProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @Batched(CART_ITEMS_BATCH_SIZE) items: List<CartItemForAvailabilityCheck>,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        prepacksByToken: Map<Token<PREPACK>, PrepackForAvailabilityCheck>,
    ): Map<Token<CART_ITEM>, UnavailableReason> {
        return CartItemAvailabilityChecker.detectUnavailableReasons(
            items = items,
            cartProductsByProductToken = cartProductsByProductToken,
            cartProductOptionsByProductOptionToken = cartProductOptionsByProductOptionToken,
            prepacksByToken = prepacksByToken,
        )
    }
}
