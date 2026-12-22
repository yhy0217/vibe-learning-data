package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.v2.checkout_summary.RequestShippingEstimatePolicy
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL
import com.faire.proto.data.ShippingEstimatePolicy.EASYPOST_GUARANTEED_PRELOAD
import com.faire.shipments.cost_prediction.ShippingEstimatePolicyExtensions.FULL_SHIPPING_POLICIES
import com.faire.shipments.cost_prediction.ShippingEstimatePolicyExtensions.PRELOAD_SHIPPING_POLICIES
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CHECKOUT)
@Singleton
class CheckoutShippingEstimatePolicyProducer @Inject internal constructor() : Producer {

    @Produces
    fun produce(
        @RequestShippingEstimatePolicy requestShippingEstimatePolicy: ShippingEstimatePolicy?,
        loadStrategy: LoadStrategy?,
    ): ShippingEstimatePolicy {
        if (requestShippingEstimatePolicy != null) {
            return when {
                requestShippingEstimatePolicy in PRELOAD_SHIPPING_POLICIES -> EASYPOST_GUARANTEED_PRELOAD
                requestShippingEstimatePolicy in FULL_SHIPPING_POLICIES -> EASYPOST_GUARANTEED_FULL
                else -> requestShippingEstimatePolicy
            }
        }

        // No client hints → no refinement contract, default to the synchronous FULL policy.
        return when (loadStrategy) {
            LoadStrategy.PRELOAD -> EASYPOST_GUARANTEED_PRELOAD
            LoadStrategy.FULL -> EASYPOST_GUARANTEED_FULL
            null, LoadStrategy.LOAD_STRATEGY_UNKNOWN -> EASYPOST_GUARANTEED_FULL
        }
    }
}
