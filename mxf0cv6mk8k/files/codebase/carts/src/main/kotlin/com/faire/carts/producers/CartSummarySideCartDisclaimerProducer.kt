package com.faire.carts.producers

import com.faire.carts.producers.CartSummarySideCartDisclaimerDegradedMetric.Labels
import com.faire.carts.producers.CartSummarySideCartDisclaimerDegradedMetric.Reason
import com.faire.carts.v2.cart_summary.qualifiers.CartSummaryIsSideCart
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.ProtoOrderResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartSummarySideCartDisclaimerProducer @Inject constructor() : Producer {
    @Produces
    fun produce(orderResult: ProtoOrderResult, @CartSummaryIsSideCart isSideCart: Boolean): Disclaimer? {
        if (!isSideCart) return null

        val cartDisclaimers = orderResult.cartDisclaimers ?: return noDisclaimer(Reason.MISSING)
        if (cartDisclaimers.degraded == true) return noDisclaimer(Reason.DEGRADED)

        return cartDisclaimers.candidates.firstOrNull()?.disclaimer
    }

    private fun noDisclaimer(reason: Reason): Disclaimer? {
        CartSummarySideCartDisclaimerDegradedMetric.increment(Labels.REASON withValue reason)
        return null
    }
}
