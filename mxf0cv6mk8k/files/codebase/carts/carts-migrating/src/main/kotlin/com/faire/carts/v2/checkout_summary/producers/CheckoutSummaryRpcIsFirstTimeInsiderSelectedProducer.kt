package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.ProtoInsiderCheckoutData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@TagProductArea(ProductArea.INSIDER)
@Singleton
class CheckoutSummaryRpcIsFirstTimeInsiderSelectedProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(insiderCheckoutData: ProtoInsiderCheckoutData): Boolean =
        insiderCheckoutData.isFirstTimeInsiderSelected == true
}
