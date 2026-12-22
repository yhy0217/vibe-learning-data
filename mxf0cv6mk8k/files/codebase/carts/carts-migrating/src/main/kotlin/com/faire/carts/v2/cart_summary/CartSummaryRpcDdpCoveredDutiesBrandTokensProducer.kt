package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CartDutiesTaxesFees
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@TagProductArea(ProductArea.DUTIES)
@Singleton
class CartSummaryRpcDdpCoveredDutiesBrandTokensProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(dutiesTaxesFees: CartDutiesTaxesFees): Set<Token<BRAND>> = dutiesTaxesFees.ddpCoveredDutiesBrandTokens
}
