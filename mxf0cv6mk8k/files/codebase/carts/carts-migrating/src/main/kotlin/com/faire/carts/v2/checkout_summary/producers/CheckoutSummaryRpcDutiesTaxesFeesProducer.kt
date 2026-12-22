package com.faire.carts.v2.checkout_summary.producers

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
class CheckoutSummaryRpcDutiesTaxesFeesProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(rpcResult: CheckoutSummaryRpcResult): CartDutiesTaxesFees = rpcResult.dutiesTaxesFees
}
