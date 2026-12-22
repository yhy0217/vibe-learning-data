package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal sealed interface ShipbobSourceOrder {
    data class BrandOrder(val brandToken: Token<BRAND>) : ShipbobSourceOrder

    data object BatchedOrder : ShipbobSourceOrder
}
