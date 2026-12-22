@file:TagProductArea(ProductArea.SHIPPING)

package com.faire.carts.v2

import com.faire.carts.allHaveFreeShipping
import com.faire.carts.hasInsiderFreeShipping
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isGuaranteed
import com.faire.money.MoneyChanger
import com.faire.orders.CalculatedOrder
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingMethod
import com.faire.shipments.cost.sum
import com.faire.shipments.cost_prediction.ShippingCostEstimateBoundsHelper
import com.faire.shipments.cost_prediction.convertShippingCostEstimate
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
class CheckoutShippingCostEstimateCalculator @Inject internal constructor(
    private val moneyChanger: MoneyChanger,
) {
    fun calculateWithRestrictedBounds(
        calculatedOrder: CalculatedOrder,
        displayCurrency: CurrencyUnit,
        shippingMethod: ShippingMethod?,
    ): ShippingCostEstimate? {
        // Use raw shipping cost estimate except where order has free shipping which hasn't been
        // awarded by the insider shipping method selection. We filter those out to ensure accuracy
        // in the case the user has chosen the insider shipping method upsell. We still need accurate
        // shipping estimate info to show on the unselected standard shipping option
        val (guaranteedEstimates, nonGuaranteedEstimates) = calculatedOrder.brandOrdersGroups.values
            .asSequence()
            .filter { brandOrderGroup ->
                val someBrandOrdersHaveNonFreeShipping = !brandOrderGroup.allHaveFreeShipping()
                // This will only be the case if the user saw the insider upsell and clicked it and
                // all the brand orders in the group have insider free shipping. If the user was
                // already an insider then shipping method would be null.
                val insiderFreeShippingAndInsiderMethod = shippingMethod.isInsiderShipping() &&
                    brandOrderGroup.hasInsiderFreeShipping()
                brandOrderGroup.rawTotalShippingEstimateExpectedCost() != null &&
                    (someBrandOrdersHaveNonFreeShipping || insiderFreeShippingAndInsiderMethod)
            }
            .flatMap { it.rawShippingEstimates.values }
            .filterNotNull()
            .partition { it.source?.isGuaranteed() == true }

        val estimatedCost = nonGuaranteedEstimates.sum()
            ?.let { estimatedShippingCost ->
                ShippingCostEstimateBoundsHelper.restrictBoundsAndRoundEstimates(
                    moneyChanger.convertShippingCostEstimate(estimatedShippingCost, displayCurrency),
                )
            }

        // Guaranteed shipping estimates should not be restricted or rounded
        val guaranteedCost = guaranteedEstimates.sum()
            ?.let { moneyChanger.convertShippingCostEstimate(it, displayCurrency) }

        return listOfNotNull(guaranteedCost, estimatedCost).sum()
    }
}
