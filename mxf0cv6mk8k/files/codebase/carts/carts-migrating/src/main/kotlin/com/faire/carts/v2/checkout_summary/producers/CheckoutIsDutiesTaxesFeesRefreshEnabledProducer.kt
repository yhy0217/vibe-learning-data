package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.v2.checkout_summary.RequestShippingEstimatePolicy
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.ShippingEstimatePolicy
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val FULL_LOAD_POLICIES = setOf(
    ShippingEstimatePolicy.GUARANTEED_FULL,
    ShippingEstimatePolicy.GUARANTEED_FREE_SHIPPING_ONLY,
    ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
    ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
)

@TagProductArea(ProductArea.DUTIES)
@Singleton
class CheckoutIsDutiesTaxesFeesRefreshEnabledProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        loadStrategy: LoadStrategy?,
        @RequestShippingEstimatePolicy requestShippingEstimatePolicy: ShippingEstimatePolicy?,
    ): Boolean {
        return when {
            loadStrategy != null -> loadStrategy == LoadStrategy.FULL
            requestShippingEstimatePolicy != null -> requestShippingEstimatePolicy in FULL_LOAD_POLICIES
            else -> false
        }
    }
}
