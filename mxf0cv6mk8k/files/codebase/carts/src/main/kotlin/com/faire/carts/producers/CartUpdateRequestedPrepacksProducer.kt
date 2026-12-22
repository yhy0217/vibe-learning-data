package com.faire.carts.producers

import com.faire.carts.v2.CartProductCollection
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CartUpdateRequestedPrepacks(
    val prepackByToken: Map<Token<PREPACK>, CartProductCollection>,
)

@Singleton
internal class CartUpdateRequestedPrepacksProducer @Inject internal constructor(
    private val cartProductLoader: CartProductLoader,
) : Producer {
    @Produces
    fun produces(cartItemsForUpdate: List<CartItemForUpdate>): CartUpdateRequestedPrepacks {
        val prepackTokens = cartItemsForUpdate.asSequence()
            .mapNotNull { it.productOptionToken }
            .filter { it.isFakeProductOptionToken() }
            .map { it.toToken<PREPACK>() }
            .toList()
        return CartUpdateRequestedPrepacks(
            prepackByToken = cartProductLoader.loadCartPrePacksByProductCollectionTokens(prepackTokens),
        )
    }
}
