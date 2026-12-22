package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType

/**
 * The retailer's current POS on-hand for a single product. Producers omit options whose on-hand is
 * unreported, and emit null rather than an empty instance when the retailer has no active POS link
 * or when none of the product's options have a reported count.
 */
data class RetailerPosOnHand(
    val posType: RetailerPosType,
    val onHandByProductOptionToken: Map<Token<PRODUCT_OPTION>, Long>,
)
