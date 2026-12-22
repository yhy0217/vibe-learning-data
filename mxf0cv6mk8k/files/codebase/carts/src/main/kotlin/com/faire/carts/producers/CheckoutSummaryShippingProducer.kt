package com.faire.carts.producers

import com.faire.carts.v2.CheckoutShippingCostEstimateCalculator
import com.faire.carts.v2.GuaranteedShippingCostBreakdownCalculator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.orders.CalculatedOrder
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.GuaranteedShippingCostBreakdown
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutShippingAndBanner.LightweightShippingDisclaimerType.DISCLAIMER_WITH_CTA
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingMethod
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CheckoutSummaryShippingProducer @Inject constructor(
    private val shippingCostEstimateCalculator: CheckoutShippingCostEstimateCalculator,
    private val guaranteedShippingCostBreakdownCalculator: GuaranteedShippingCostBreakdownCalculator,
) : Producer {
    @Produces
    fun produce(
        shippingAndBanner: ProtoCheckoutShippingAndBanner,
        calculatedOrder: CalculatedOrder,
        @CurrentUser displayCurrency: CurrencyUnit,
        shippingMethod: ShippingMethod?,
    ): CheckoutSummaryShipping {
        val shippingCostEstimate = if (shippingAndBanner.lightweightShippingDisclaimerType == DISCLAIMER_WITH_CTA) {
            shippingCostEstimateCalculator.calculateWithRestrictedBounds(
                calculatedOrder = calculatedOrder,
                displayCurrency = displayCurrency,
                shippingMethod = shippingMethod,
            )
        } else {
            null
        }

        return CheckoutSummaryShipping(
            shippingMethods = shippingAndBanner.shippingMethods,
            shippingCostEstimate = shippingCostEstimate,
            guaranteedShippingCostBreakdown = guaranteedShippingCostBreakdownCalculator.calculate(calculatedOrder),
        )
    }
}

internal class CheckoutSummaryShipping(
    val shippingMethods: List<ShippingMethod>,
    val shippingCostEstimate: ShippingCostEstimate?,
    val guaranteedShippingCostBreakdown: GuaranteedShippingCostBreakdown,
)
