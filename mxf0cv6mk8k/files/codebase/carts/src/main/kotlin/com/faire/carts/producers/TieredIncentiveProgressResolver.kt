package com.faire.carts.producers

import com.faire.core.money.minus
import com.faire.orders.brand_orders.brand_discount_validators.FirstOrderIncentiveDiscountTypes.TIERED_FOI_DISCOUNTS
import com.faire.proto.carts.InternalCartSummaryResponse
import com.faire.proto.data.FaireMoney
import kotlin.math.max

internal data class TieredIncentiveProgress(
    val remainingBrandCount: Int,
    val maxAmount: FaireMoney,
    val additionalAmount: FaireMoney,
)

internal object TieredIncentiveProgressResolver {
    fun resolve(cartSummary: InternalCartSummaryResponse): TieredIncentiveProgress? {
        val firstOrderIncentive = cartSummary.firstOrderIncentiveData ?: return null
        if (firstOrderIncentive.discountType !in TIERED_FOI_DISCOUNTS) {
            return null
        }
        val baseCap = firstOrderIncentive.baseCap ?: return null
        val gatedCap = firstOrderIncentive.gatedCap ?: return null
        val minEligibleBrandCount = firstOrderIncentive.minEligibleBrandCount ?: return null
        val additionalAmount = gatedCap - baseCap
        if ((additionalAmount.amountCents ?: 0L) <= 0L) {
            return null
        }

        val eligibleBrandCount = cartSummary.brandTokensReadyToCheckout
            .count { it !in firstOrderIncentive.excludedBrandTokens }

        return TieredIncentiveProgress(
            remainingBrandCount = max(minEligibleBrandCount - eligibleBrandCount, 0),
            maxAmount = gatedCap,
            additionalAmount = additionalAmount,
        )
    }
}
