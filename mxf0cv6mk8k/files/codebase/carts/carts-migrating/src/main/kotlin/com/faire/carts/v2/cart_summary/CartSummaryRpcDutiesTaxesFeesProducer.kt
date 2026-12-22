package com.faire.carts.v2.cart_summary

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CartDutiesTaxesFees
import com.faire.orders.toDomain
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProtoOrderResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.DUTIES)
@Singleton
class CartSummaryRpcDutiesTaxesFeesProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(orderResult: ProtoOrderResult): CartDutiesTaxesFees {
        val dutiesTaxesFees = requireNotNull(orderResult.dutiesTaxesFees) {
            "Order-calculator RPC returned no duties, taxes and fees"
        }
        return dutiesTaxesFees.toDomain()
    }
}
