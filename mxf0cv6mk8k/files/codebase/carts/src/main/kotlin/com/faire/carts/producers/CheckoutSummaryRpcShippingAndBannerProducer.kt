package com.faire.carts.producers

import com.faire.carts.v2.checkout_summary.producers.CheckoutSummaryRpcResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@TagProductArea(ProductArea.CHECKOUT)
@Singleton
internal class CheckoutSummaryRpcShippingAndBannerProducer @Inject constructor() : Producer {
    @Produces
    fun produce(rpcResult: CheckoutSummaryRpcResult): ProtoCheckoutShippingAndBanner =
        rpcResult.checkoutShippingAndBanner
}
