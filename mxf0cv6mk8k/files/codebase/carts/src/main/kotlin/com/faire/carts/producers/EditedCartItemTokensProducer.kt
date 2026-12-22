package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class EditedCartItemTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(validatedGetCartRequest: ValidatedGetCartRequest): Set<Token<CART_ITEM>> {
        val params = validatedGetCartRequest.retrievalParams as? FetchAfterCartUpdateParams ?: return setOf()
        return params.amountAddedByCartItem.keys
    }
}
