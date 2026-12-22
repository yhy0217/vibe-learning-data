package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
@TagProductArea(ProductArea.CART)
internal class CartUpdateRequestShipDatesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(request: CartUpdateRequest): Map<Token<BRAND>, Long> {
        return request.requestedShipDates.mapKeys { it.key.toToken() }
    }
}
