package com.faire.carts

import com.faire.proto.data.FaireMoney
import com.faire.proto.data.OrderSummaryLineItem

data class BuildLineItemsResult(
    val brandLineItems: List<OrderSummaryLineItem>,
    val generalLineItems: List<OrderSummaryLineItem>,
    val totalLineItem: OrderSummaryLineItem,
    val total: FaireMoney,
)
