package com.faire.carts.v2.cart_summary

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.OrderWithIndividualOrders
import com.faire.orders.toOrderWithIndividualOrders
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProtoOrderResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CART)
@Singleton
class CartSummaryRpcOrderWithIndividualOrdersProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(orderResult: ProtoOrderResult): OrderWithIndividualOrders = orderResult.toOrderWithIndividualOrders()
}
